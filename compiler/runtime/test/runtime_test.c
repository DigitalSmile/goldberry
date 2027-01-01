#include "gb_throwable.h"
#include "check.h"

#include <uv.h>

static _Thread_local int caller;
static _Thread_local int visits;

static int32_t class_state(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_state(heap, NULL, SIZE_MAX, 0));
    CHECK(!gb_rt_state(heap, NULL, 0, SIZE_MAX));
    gb_object *child = gb_rt_alloc(heap, NULL, 1, sizeof(int32_t));
    const gb_frame roots = {NULL, &child, 1};
    CHECK(child && gb_rt_alloc(heap, &roots, 0, 112));

    // Creating state under pressure must preserve the caller's child and discard the buffer.
    gb_object *state = gb_rt_state(heap, &roots, 1, sizeof(int64_t));
    CHECK(state && !*gb_rt_slot(state, 0) && !*(int64_t *)gb_rt_data(state));
    *(int64_t *)gb_rt_data(state) = 42;
    *gb_rt_slot(state, 0) = child;
    *gb_rt_slot(child, 0) = state;
    CHECK(!gb_rt_state(heap, NULL, 0, 16));
    CHECK(!gb_rt_state(heap, NULL, 1, SIZE_MAX));
    CHECK(gb_rt_collect(heap, NULL) == 0);
    CHECK(!gb_rt_alloc(heap, NULL, 0, 120));
    CHECK(gb_rt_state(heap, NULL, 1, sizeof(int64_t)) == state);
    CHECK(*(int64_t *)gb_rt_data(state) == 42 && *gb_rt_slot(state, 0) == child);
    CHECK(*gb_rt_slot(child, 0) == state);
    // Leave the rooted cycle for other workers and application teardown.
    return 0;
}

static int32_t increment(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!caller && ++visits == 1);
    gb_object *state = gb_rt_state(heap, NULL, 1, sizeof(int64_t));
    CHECK(state && *gb_rt_slot(state, 0));
    CHECK(*gb_rt_slot(*gb_rt_slot(state, 0), 0) == state);
    int64_t *value = gb_rt_data(state);
    *value += 1;
    return (int32_t)*value;
}

typedef struct {
    gb_application *application;
    int32_t status;
} request;

static void submit(void *data) {
    request *call = data;
    call->status = gb_rt_call(call->application, increment, NULL);
}

static int32_t other_host(gb_application *application) {
    request call = {.application = application};
    uv_thread_t thread;
    CHECK(uv_thread_create(&thread, submit, &call) == 0);
    CHECK(uv_thread_join(&thread) == 0);
    return call.status;
}

static int32_t overlap(gb_heap *heap, void *argument) {
    gb_application *application = argument;
    CHECK(gb_rt_call(application, increment, NULL) == UV_EBUSY);
    CHECK(other_host(application) == UV_EBUSY);
    return increment(heap, NULL);
}

static int32_t share_state(gb_application *application, void *argument) {
    (void)argument;
    CHECK(caller);
    CHECK(gb_rt_application(share_state, NULL, 0) == UV_EBUSY);
    CHECK(gb_rt_call(application, NULL, NULL) == UV_EINVAL);
    CHECK(gb_rt_call(application, class_state, NULL) == 0);
    CHECK(gb_rt_call(application, overlap, application) == 43);
    CHECK(other_host(application) == 44);
    CHECK(gb_rt_call(application, increment, NULL) == 45);
    return 0;
}

static int32_t exceptions(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_exception(heap, NULL, GB_SUCCESS));
    CHECK(!gb_rt_exception(heap, NULL, GB_NO_CLASS_DEF_FOUND + 1));
    for (int32_t status = GB_DIVIDE_BY_ZERO; status <= GB_NO_CLASS_DEF_FOUND; status++) {
        gb_object *error = gb_rt_exception(heap, NULL, status);
        CHECK(error && !gb_rt_slot(error, 0) && *(int32_t *)gb_rt_data(error) == status);
        CHECK(gb_rt_collect(heap, NULL) == 1);
    }

    gb_object *live[3] = {NULL};
    const gb_frame roots = {NULL, live, 3};
    live[0] = gb_rt_exception(heap, &roots, GB_ARRAY_BOUNDS);
    live[1] = gb_rt_exception(heap, &roots, GB_ARRAY_BOUNDS);
    CHECK(live[0] && live[1] && live[0] != live[1]);
    // Only two ordinary throwables fit. The third must report exhaustion.
    live[2] = gb_rt_exception(heap, &roots, GB_NULL_REFERENCE);
    CHECK(live[2] && *(int32_t *)gb_rt_data(live[2]) == GB_ALLOCATION_FAILED);
    CHECK(gb_rt_exception(heap, &roots, GB_ALLOCATION_FAILED) == live[2]);
    CHECK(gb_rt_collect(heap, &roots) == 0);
    CHECK(*(int32_t *)gb_rt_data(live[0]) == GB_ARRAY_BOUNDS);
    live[1] = NULL;
    CHECK(gb_rt_collect(heap, &roots) == 1);
    CHECK(gb_rt_exception(heap, &roots, GB_NULL_REFERENCE) != live[2]);
    CHECK(gb_rt_collect(heap, NULL) == 2);
    return 0;
}

static int32_t exhausted(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_state(heap, NULL, 0, 0));
    gb_object *error = gb_rt_exception(heap, NULL, GB_ALLOCATION_FAILED);
    const gb_frame roots = {NULL, &error, 1};
    CHECK(error && gb_rt_collect(heap, &roots) == 0);
    CHECK(*(int32_t *)gb_rt_data(error) == GB_ALLOCATION_FAILED);
    return 0;
}

static int32_t accepts_null_pointer(int32_t component, int32_t kind) {
    return component == 4 && kind == GB_NULL_REFERENCE;
}

static int32_t arrays(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_alloc_array(heap, NULL, -1, GB_ARRAY_INT));
    CHECK(!gb_rt_alloc_array(heap, NULL, INT32_MAX, GB_ARRAY_BYTE));
    CHECK(!gb_rt_alloc_array(heap, NULL, 1, 0));
    CHECK(!gb_rt_alloc_array(heap, NULL, 1, GB_ARRAY_BOOLEAN));
    CHECK(!gb_rt_alloc_narrow_array(heap, NULL, 1, GB_ARRAY_BYTE));
    CHECK(!gb_rt_alloc_narrow_array(heap, NULL, 1, GB_ARRAY_CHAR - 1));
    CHECK(!gb_rt_alloc_narrow_array(heap, NULL, -1, GB_ARRAY_SHORT));
    for (int32_t kind = GB_ARRAY_CHAR; kind <= GB_ARRAY_BOOLEAN; ++kind) {
        gb_object *array = gb_rt_alloc_narrow_array(heap, NULL, 2, kind);
        CHECK(array && gb_rt_array_type(array) == kind);
        int32_t *data = gb_rt_data(array);
        CHECK(data[0] == 2 && data[1] == 0 && data[2] == 0);
        data[2] = 1;
        gb_object *clone = gb_rt_array_clone(heap, NULL, array);
        CHECK(clone && gb_rt_array_type(clone) == kind && ((int32_t *)gb_rt_data(clone))[2] == 1);
        gb_rt_collect(heap, NULL);
    }
    gb_object *ints = gb_rt_alloc_array(heap, NULL, 3, GB_ARRAY_INT);
    gb_object *bytes = gb_rt_alloc_array(heap, NULL, 0, GB_ARRAY_BYTE);
    CHECK(ints && bytes);
    int32_t *words = gb_rt_data(ints);
    words[1] = 7;
    words[2] = 8;
    CHECK(gb_rt_arraycopy(ints, 0, ints, 1, 2, NULL) == GB_SUCCESS);
    CHECK(words[0] == 3 && words[1] == 7 && words[2] == 7 && words[3] == 8);
    CHECK(gb_rt_arraycopy(ints, 1, ints, 0, INT32_MAX, NULL) == GB_ARRAY_BOUNDS);
    CHECK(gb_rt_arraycopy(ints, 0, bytes, 0, 0, NULL) == GB_APPLICATION_EXCEPTION);
    CHECK(gb_rt_arraycopy(bytes, 0, bytes, 0, 0, NULL) == GB_SUCCESS);

    gb_trace trace = {NULL, "Sample", "run", NULL, 7};
    gb_object *error = gb_rt_failure(heap, NULL, GB_ARRAY_BOUNDS, "Bounds", &trace);
    gb_object *other = gb_rt_exception(heap, NULL, GB_NULL_REFERENCE);
    CHECK(error && other && !gb_rt_array_type(error) && !gb_rt_array_clone(heap, NULL, error));
    CHECK(gb_rt_arraycopy(error, -1, NULL, 0, 0, NULL) == GB_NULL_REFERENCE);
    CHECK(gb_rt_arraycopy(error, -1, error, 0, 0, NULL) == GB_APPLICATION_EXCEPTION);
    CHECK(gb_rt_suppress(heap, NULL, error, other) == GB_SUCCESS);
    gb_object *suppressed = gb_rt_suppressed_array(heap, NULL, error);
    gb_object *stack = gb_rt_stack_array(heap, NULL, error);
    CHECK(gb_rt_array_type(suppressed) == GB_ARRAY_THROWABLE);
    CHECK(gb_rt_array_type(stack) == GB_ARRAY_STACK_ELEMENT);
    gb_object *objects = gb_rt_alloc_array(heap, NULL, 2, GB_ARRAY_OBJECT);
    gb_object *checked = gb_rt_alloc_array(heap, NULL, 2, 4);
    CHECK(objects && checked);
    CHECK(gb_rt_arraycopy(suppressed, 0, objects, 0, 1, NULL) == GB_SUCCESS);
    CHECK(gb_rt_arraycopy(stack, 0, objects, 1, 1, NULL) == GB_SUCCESS);
    CHECK(gb_rt_arraycopy(objects, 0, checked, 0, 2, accepts_null_pointer) == GB_APPLICATION_EXCEPTION);
    CHECK(*gb_rt_slot(checked, 0) == other && !*gb_rt_slot(checked, 1));
    CHECK(gb_rt_array_store(checked, -1, error, accepts_null_pointer) == GB_ARRAY_BOUNDS);
    CHECK(gb_rt_array_store(checked, 0, error, accepts_null_pointer) == GB_APPLICATION_EXCEPTION);
    CHECK(*gb_rt_slot(checked, 0) == other);
    CHECK(gb_rt_arraycopy(objects, 0, stack, 0, 1, NULL) == GB_APPLICATION_EXCEPTION);
    CHECK(gb_rt_arraycopy(objects, 1, stack, 0, 1, NULL) == GB_SUCCESS);
    return 0;
}

static int32_t clone_under_pressure(gb_heap *heap, void *argument) {
    (void)argument;
    gb_object *child = gb_rt_exception(heap, NULL, GB_NULL_REFERENCE);
    gb_object *source = gb_rt_alloc_array(heap, NULL, 1, GB_ARRAY_THROWABLE);
    CHECK(child && source && gb_rt_array_store(source, 0, child, NULL) == GB_SUCCESS);
    // Only reclaiming the scratch object leaves room for the clone alongside its source and child.
    CHECK(gb_rt_alloc(heap, NULL, 0, 0));
    gb_object *copy = gb_rt_array_clone(heap, NULL, source);
    CHECK(copy && source != copy && *gb_rt_slot(copy, 0) == child);
    CHECK(gb_rt_array_store(source, 0, NULL, NULL) == GB_SUCCESS);
    const gb_frame roots = {NULL, &copy, 1};
    CHECK(gb_rt_collect(heap, &roots) == 1);
    CHECK(gb_rt_kind(*gb_rt_slot(copy, 0)) == GB_NULL_REFERENCE);
    CHECK(gb_rt_collect(heap, NULL) == 2);
    return 0;
}

static int32_t deep_chain(gb_heap *heap, void *argument) {
    (void)argument;
    gb_object *head = NULL;
    const gb_frame roots = {NULL, &head, 1};
    for (int i = 0; i < 16384; ++i) {
        gb_object *next = gb_rt_alloc(heap, &roots, 1, 0);
        CHECK(next);
        *gb_rt_slot(next, 0) = head;
        head = next;
    }
    CHECK(gb_rt_collect(heap, &roots) == 0);
    *gb_rt_slot(head, 0) = NULL;
    CHECK(gb_rt_collect(heap, &roots) == 16383);
    return 0;
}

static int32_t exercise(gb_heap *heap, void *argument) {
    CHECK(!caller);
    CHECK(gb_rt_run(deep_chain, NULL, 0) < 0);
    CHECK(!gb_rt_alloc(heap, NULL, SIZE_MAX, 0));
    CHECK(!gb_rt_alloc(heap, NULL, 0, SIZE_MAX));

    gb_object *a = gb_rt_alloc(heap, NULL, 1, sizeof(int64_t));
    CHECK(a && !*gb_rt_slot(a, 0) && !gb_rt_slot(a, 1));
    const gb_frame parent = {NULL, &a, 1};
    gb_object *b = gb_rt_alloc(heap, &parent, 1, sizeof(int64_t));
    CHECK(b && *(int64_t *)gb_rt_data(b) == 0);
    *(int64_t *)gb_rt_data(b) = 42;
    *gb_rt_slot(a, 0) = b;
    *gb_rt_slot(b, 0) = a;
    gb_object *buffer = gb_rt_alloc(heap, &parent, 0, 600);
    const gb_frame child = {&parent, &buffer, 1};
    CHECK(buffer && !gb_rt_alloc(heap, &child, 0, 600));
    CHECK(gb_rt_collect(heap, &child) == 0);
    CHECK(*gb_rt_slot(a, 0) == b && *(int64_t *)gb_rt_data(b) == 42);
    buffer = NULL;
    CHECK(gb_rt_alloc(heap, &child, 0, 600));
    CHECK(gb_rt_collect(heap, &parent) == 1);
    a = NULL;
    CHECK(gb_rt_collect(heap, &parent) == 2);
    CHECK(gb_rt_collect(heap, NULL) == 0);
    *(int *)argument = 42;
    return 2;
}

int main(void) {
    CHECK(gb_rt_abi_version() == GB_RT_ABI_VERSION);
    CHECK(gb_rt_require_abi_1(NULL) < 0);
    caller = 1;
    CHECK(gb_rt_application(NULL, NULL, 0) == UV_EINVAL);
    CHECK(gb_rt_call(NULL, class_state, NULL) == UV_EINVAL);
    CHECK(gb_rt_run(NULL, NULL, 0) < 0);
    CHECK(gb_rt_run(deep_chain, NULL, 1024 * 1024) == 0);
    CHECK(gb_rt_run(exceptions, NULL, 128) == 0);
    CHECK(gb_rt_run(exhausted, NULL, 0) == 0);
    CHECK(gb_rt_run(arrays, NULL, 4096) == 0);
    CHECK(gb_rt_run(clone_under_pressure, NULL, 160) == 0);
    for (int i = 0; i < 3; ++i) {
        CHECK(gb_rt_application(share_state, NULL, 256) == 0);
        CHECK(gb_rt_run(class_state, NULL, 256) == 0);
        int result = 0;
        CHECK(gb_rt_run(exercise, &result, 1024) == 2);
        CHECK(result == 42);
    }
    return 0;
}
