#include "gb_runtime.h"
#include "check.h"

#include <uv.h>

static _Thread_local int caller;
static _Thread_local int visits;

static int32_t class_state(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_v1_state(heap, NULL, SIZE_MAX, 0));
    CHECK(!gb_rt_v1_state(heap, NULL, 0, SIZE_MAX));
    gb_object *child = gb_rt_v1_alloc(heap, NULL, 1, sizeof(int32_t));
    const gb_frame roots = {NULL, &child, 1};
    CHECK(child && gb_rt_v1_alloc(heap, &roots, 0, 112));

    // Creating state under pressure must preserve the caller's child and discard the buffer.
    gb_object *state = gb_rt_v1_state(heap, &roots, 1, sizeof(int64_t));
    CHECK(state && !*gb_rt_v1_slot(state, 0) && !*(int64_t *)gb_rt_v1_data(state));
    *(int64_t *)gb_rt_v1_data(state) = 42;
    *gb_rt_v1_slot(state, 0) = child;
    *gb_rt_v1_slot(child, 0) = state;
    CHECK(!gb_rt_v1_state(heap, NULL, 0, 16));
    CHECK(!gb_rt_v1_state(heap, NULL, 1, SIZE_MAX));
    CHECK(gb_rt_v1_collect(heap, NULL) == 0);
    CHECK(!gb_rt_v1_alloc(heap, NULL, 0, 120));
    CHECK(gb_rt_v1_state(heap, NULL, 1, sizeof(int64_t)) == state);
    CHECK(*(int64_t *)gb_rt_v1_data(state) == 42 && *gb_rt_v1_slot(state, 0) == child);
    CHECK(*gb_rt_v1_slot(child, 0) == state);
    // Leave the rooted cycle for other workers and application teardown.
    return 0;
}

static int32_t increment(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!caller && ++visits == 1);
    gb_object *state = gb_rt_v1_state(heap, NULL, 1, sizeof(int64_t));
    CHECK(state && *gb_rt_v1_slot(state, 0));
    CHECK(*gb_rt_v1_slot(*gb_rt_v1_slot(state, 0), 0) == state);
    int64_t *value = gb_rt_v1_data(state);
    *value += 1;
    return (int32_t)*value;
}

typedef struct {
    gb_application *application;
    int32_t status;
} request;

static void submit(void *data) {
    request *call = data;
    call->status = gb_rt_v1_call(call->application, increment, NULL);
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
    CHECK(gb_rt_v1_call(application, increment, NULL) == UV_EBUSY);
    CHECK(other_host(application) == UV_EBUSY);
    return increment(heap, NULL);
}

static int32_t share_state(gb_application *application, void *argument) {
    (void)argument;
    CHECK(caller);
    CHECK(gb_rt_v1_application(share_state, NULL, 0) == UV_EBUSY);
    CHECK(gb_rt_v1_call(application, NULL, NULL) == UV_EINVAL);
    CHECK(gb_rt_v1_call(application, class_state, NULL) == 0);
    CHECK(gb_rt_v1_call(application, overlap, application) == 43);
    CHECK(other_host(application) == 44);
    CHECK(gb_rt_v1_call(application, increment, NULL) == 45);
    return 0;
}

static int32_t exceptions(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_v1_exception(heap, NULL, GB_SUCCESS));
    CHECK(!gb_rt_v1_exception(heap, NULL, GB_NO_CLASS_DEF_FOUND + 1));
    for (int32_t status = GB_DIVIDE_BY_ZERO; status <= GB_NO_CLASS_DEF_FOUND; status++) {
        gb_object *error = gb_rt_v1_exception(heap, NULL, status);
        CHECK(error && !gb_rt_v1_slot(error, 0) && *(int32_t *)gb_rt_v1_data(error) == status);
        CHECK(gb_rt_v1_collect(heap, NULL) == 1);
    }

    gb_object *live[3] = {NULL};
    const gb_frame roots = {NULL, live, 3};
    live[0] = gb_rt_v1_exception(heap, &roots, GB_ARRAY_BOUNDS);
    live[1] = gb_rt_v1_exception(heap, &roots, GB_ARRAY_BOUNDS);
    CHECK(live[0] && live[1] && live[0] != live[1]);
    // Only two ordinary throwables fit. The third must report exhaustion.
    live[2] = gb_rt_v1_exception(heap, &roots, GB_NULL_REFERENCE);
    CHECK(live[2] && *(int32_t *)gb_rt_v1_data(live[2]) == GB_ALLOCATION_FAILED);
    CHECK(gb_rt_v1_exception(heap, &roots, GB_ALLOCATION_FAILED) == live[2]);
    CHECK(gb_rt_v1_collect(heap, &roots) == 0);
    CHECK(*(int32_t *)gb_rt_v1_data(live[0]) == GB_ARRAY_BOUNDS);
    live[1] = NULL;
    CHECK(gb_rt_v1_collect(heap, &roots) == 1);
    CHECK(gb_rt_v1_exception(heap, &roots, GB_NULL_REFERENCE) != live[2]);
    CHECK(gb_rt_v1_collect(heap, NULL) == 2);
    return 0;
}

static int32_t exhausted(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_v1_state(heap, NULL, 0, 0));
    gb_object *error = gb_rt_v1_exception(heap, NULL, GB_ALLOCATION_FAILED);
    const gb_frame roots = {NULL, &error, 1};
    CHECK(error && gb_rt_v1_collect(heap, &roots) == 0);
    CHECK(*(int32_t *)gb_rt_v1_data(error) == GB_ALLOCATION_FAILED);
    return 0;
}

static int32_t deep_chain(gb_heap *heap, void *argument) {
    (void)argument;
    gb_object *head = NULL;
    const gb_frame roots = {NULL, &head, 1};
    for (int i = 0; i < 16384; ++i) {
        gb_object *next = gb_rt_v1_alloc(heap, &roots, 1, 0);
        CHECK(next);
        *gb_rt_v1_slot(next, 0) = head;
        head = next;
    }
    CHECK(gb_rt_v1_collect(heap, &roots) == 0);
    *gb_rt_v1_slot(head, 0) = NULL;
    CHECK(gb_rt_v1_collect(heap, &roots) == 16383);
    return 0;
}

static int32_t exercise(gb_heap *heap, void *argument) {
    CHECK(!caller);
    CHECK(gb_rt_v1_run(deep_chain, NULL, 0) < 0);
    CHECK(!gb_rt_v1_alloc(heap, NULL, SIZE_MAX, 0));
    CHECK(!gb_rt_v1_alloc(heap, NULL, 0, SIZE_MAX));

    gb_object *a = gb_rt_v1_alloc(heap, NULL, 1, sizeof(int64_t));
    CHECK(a && !*gb_rt_v1_slot(a, 0) && !gb_rt_v1_slot(a, 1));
    const gb_frame parent = {NULL, &a, 1};
    gb_object *b = gb_rt_v1_alloc(heap, &parent, 1, sizeof(int64_t));
    CHECK(b && *(int64_t *)gb_rt_v1_data(b) == 0);
    *(int64_t *)gb_rt_v1_data(b) = 42;
    *gb_rt_v1_slot(a, 0) = b;
    *gb_rt_v1_slot(b, 0) = a;
    gb_object *buffer = gb_rt_v1_alloc(heap, &parent, 0, 600);
    const gb_frame child = {&parent, &buffer, 1};
    CHECK(buffer && !gb_rt_v1_alloc(heap, &child, 0, 600));
    CHECK(gb_rt_v1_collect(heap, &child) == 0);
    CHECK(*gb_rt_v1_slot(a, 0) == b && *(int64_t *)gb_rt_v1_data(b) == 42);
    buffer = NULL;
    CHECK(gb_rt_v1_alloc(heap, &child, 0, 600));
    CHECK(gb_rt_v1_collect(heap, &parent) == 1);
    a = NULL;
    CHECK(gb_rt_v1_collect(heap, &parent) == 2);
    CHECK(gb_rt_v1_collect(heap, NULL) == 0);
    *(int *)argument = 42;
    return 2;
}

int main(void) {
    caller = 1;
    CHECK(gb_rt_v1_application(NULL, NULL, 0) == UV_EINVAL);
    CHECK(gb_rt_v1_call(NULL, class_state, NULL) == UV_EINVAL);
    CHECK(gb_rt_v1_run(NULL, NULL, 0) < 0);
    CHECK(gb_rt_v1_run(deep_chain, NULL, 1024 * 1024) == 0);
    CHECK(gb_rt_v1_run(exceptions, NULL, 128) == 0);
    CHECK(gb_rt_v1_run(exhausted, NULL, 0) == 0);
    for (int i = 0; i < 3; ++i) {
        CHECK(gb_rt_v1_application(share_state, NULL, 256) == 0);
        CHECK(gb_rt_v1_run(class_state, NULL, 256) == 0);
        int result = 0;
        CHECK(gb_rt_v1_run(exercise, &result, 1024) == 2);
        CHECK(result == 42);
    }
    return 0;
}
