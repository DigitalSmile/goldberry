#include "gb_throwable.h"
#include "../src/heap.h"
#include "check.h"

#include <string.h>

static gb_object *construct(gb_heap *heap) {
    gb_trace outer = {NULL, "sample.Main", "run", NULL, -1};
    gb_trace inner = {&outer, "sample.Parser", "parse", "Parser.java", 19};
    gb_object *error = gb_rt_v1_throwable(heap, NULL, 12, "sample.ParseFailure", &inner, 1, sizeof(int64_t));
    inner.line = 20;
    outer.method = "changed";
    return error;
}

static int32_t exercise(gb_heap *heap, void *argument) {
    (void)argument;
    gb_trace cyclic = {&cyclic, "Bad", "cycle", NULL, -1};
    CHECK(!gb_rt_v1_throwable(heap, NULL, 12, "Bad", &cyclic, 0, 0));
    CHECK(!gb_rt_v1_throwable(heap, NULL, 12, "Bad", NULL, SIZE_MAX, 0));
    CHECK(!gb_rt_v1_throwable(heap, NULL, 12, "Bad", NULL, 0, SIZE_MAX));
    gb_object *error = construct(heap);
    CHECK(gb_rt_v1_kind(error) == 12 && !gb_rt_v1_kind(NULL));
    CHECK(error && *(int32_t *)gb_rt_v1_data(error) == 12);
    CHECK(strcmp(gb_rt_v1_class_name(error), "sample.ParseFailure") == 0);
    CHECK(!*(int64_t *)gb_rt_v1_fields(error));
    *(int64_t *)gb_rt_v1_fields(error) = INT64_MAX;
    CHECK(gb_rt_v1_depth(error) == 2);
    CHECK(strcmp(gb_rt_v1_class_at(error, 0), "sample.Parser") == 0);
    CHECK(strcmp(gb_rt_v1_method(error, 0), "parse") == 0);
    CHECK(strcmp(gb_rt_v1_file(error, 0), "Parser.java") == 0);
    CHECK(gb_rt_v1_line(error, 0) == 19);
    CHECK(strcmp(gb_rt_v1_method(error, 1), "run") == 0);
    CHECK(!gb_rt_v1_file(error, 1) && gb_rt_v1_line(error, 1) == -1);
    CHECK(!gb_rt_v1_class_at(error, -1) && !gb_rt_v1_method(error, 2));
    gb_rt_v1_set_message(error, "error \xc0\x80 \xe2\x82\xac \xf0\x9f\x8c\x8d");
    CHECK(gb_rt_v1_text_length(gb_rt_v1_message(error)) == 12);
    CHECK(gb_rt_v1_text_length(NULL) == -1 && gb_rt_v1_text_length("") == 0);
    CHECK(gb_rt_v1_text_equals("abc", "abc") && !gb_rt_v1_text_equals("abc", "abcd"));
    CHECK(!gb_rt_v1_text_equals("abc", NULL));

    gb_rt_v1_pending(heap, error);
    gb_object *cause = gb_rt_v1_failure(heap, NULL, GB_ARRAY_BOUNDS, "java.lang.ArrayIndexOutOfBoundsException", NULL);
    CHECK(gb_rt_v1_init_cause(error, error) == GB_ILLEGAL_ARGUMENT);
    CHECK(gb_rt_v1_init_cause(error, cause) == GB_SUCCESS);
    CHECK(gb_rt_v1_init_cause(error, NULL) == GB_ILLEGAL_STATE);
    gb_rt_v1_set_cause(cause, NULL);
    CHECK(gb_rt_v1_init_cause(cause, error) == GB_ILLEGAL_STATE);
    gb_object *extra = gb_rt_v1_alloc(heap, NULL, 1, 0);
    CHECK(extra);
    CHECK(!gb_rt_v1_kind(extra));
    *gb_rt_v1_slot(error, GB_THROWABLE_REFS) = extra;
    *gb_rt_v1_slot(extra, 0) = error;
    CHECK(gb_rt_v1_collect(heap, NULL) == 0);
    CHECK(gb_rt_v1_last(heap) == error && gb_rt_v1_cause(error) == cause);
    CHECK(gb_rt_v1_suppress(heap, NULL, error, error) == GB_ILLEGAL_ARGUMENT);
    CHECK(gb_rt_v1_suppress(heap, NULL, error, NULL) == GB_NULL_REFERENCE);
    gb_object *other = gb_rt_v1_exception(heap, NULL, GB_NULL_REFERENCE);
    CHECK(other && !gb_rt_v1_message(other) && !gb_rt_v1_fields(other));
    CHECK(strcmp(gb_rt_v1_class_name(other), "java.lang.NullPointerException") == 0);
    gb_rt_v1_pending(heap, NULL);
    CHECK(gb_rt_v1_alloc(heap, NULL, 0, 128));
    size_t limit = heap->limit;
    heap->limit = heap->used;
    // The suppressed list's first allocation must keep both arguments alive.
    CHECK(gb_rt_v1_suppress(heap, NULL, error, other) == GB_SUCCESS);
    CHECK(gb_rt_v1_suppress(heap, NULL, error, cause) == GB_SUCCESS);
    heap->limit = heap->used;
    CHECK(gb_rt_v1_suppress(heap, NULL, error, other) == GB_ALLOCATION_FAILED);
    CHECK(gb_rt_v1_suppressed_count(error) == 2);
    CHECK(gb_rt_v1_suppressed(error, 0) == other && gb_rt_v1_suppressed(error, 1) == cause);
    CHECK(!gb_rt_v1_suppressed(error, -1) && !gb_rt_v1_suppressed(error, 2));
    heap->limit = limit;
    gb_rt_v1_pending(heap, error);
    gb_object *suppressed = gb_rt_v1_suppressed_array(heap, NULL, error);
    CHECK(suppressed && *(int32_t *)gb_rt_v1_data(suppressed) == 2);
    CHECK(*gb_rt_v1_slot(suppressed, 0) == other);
    *gb_rt_v1_slot(suppressed, 0) = NULL;
    CHECK(gb_rt_v1_suppressed(error, 0) == other);

    // Let the second element allocation collect the unreferenced buffer.
    gb_rt_v1_collect(heap, NULL);
    CHECK(gb_rt_v1_alloc(heap, NULL, 0, 256));
    heap->limit = heap->used + 160;
    gb_rt_v1_pending(heap, NULL);
    gb_object *stack = gb_rt_v1_stack_array(heap, NULL, error);
    CHECK(stack && *(int32_t *)gb_rt_v1_data(stack) == 2);
    gb_trace *element = gb_rt_v1_data(*gb_rt_v1_slot(stack, 0));
    CHECK(!element->caller && element->line == 19 && strcmp(element->method, "parse") == 0);
    element->line = 50;
    CHECK(gb_rt_v1_line(error, 0) == 19 && *(int64_t *)gb_rt_v1_fields(error) == INT64_MAX);
    CHECK(*gb_rt_v1_slot(error, GB_THROWABLE_REFS) == extra);
    gb_rt_v1_pending(heap, error);
    CHECK(gb_rt_v1_collect(heap, NULL) == 3);
    gb_rt_v1_pending(heap, NULL);
    CHECK(gb_rt_v1_collect(heap, NULL) == 5 && !heap->used);
    return 0;
}

static int32_t composed_messages(gb_heap *heap, void *argument) {
    (void)argument;
    gb_object *wrapper = gb_rt_v1_throwable(heap, NULL, 12, "Outer", NULL, 0, 0);
    CHECK(wrapper && gb_rt_v1_from_cause(heap, NULL, wrapper, NULL) == GB_SUCCESS);
    CHECK(!gb_rt_v1_message(wrapper) && !gb_rt_v1_cause(wrapper));
    CHECK(gb_rt_v1_init_cause(wrapper, NULL) == GB_ILLEGAL_STATE);
    gb_object *cause = gb_rt_v1_throwable(heap, NULL, 13, "Inner", NULL, 0, 0);
    wrapper = gb_rt_v1_throwable(heap, NULL, 12, "Outer", NULL, 0, 0);
    CHECK(cause && wrapper && gb_rt_v1_from_cause(heap, NULL, wrapper, cause) == GB_SUCCESS);
    CHECK(!strcmp(gb_rt_v1_message(wrapper), "Inner") && gb_rt_v1_cause(wrapper) == cause);
    CHECK(gb_rt_v1_collect(heap, NULL) == 3);

    cause = gb_rt_v1_throwable(heap, NULL, 13, "Inner", NULL, 0, 0);
    wrapper = gb_rt_v1_throwable(heap, NULL, 12, "Outer", NULL, 0, 0);
    CHECK(cause && wrapper);
    gb_rt_v1_set_message(cause, "failure");
    size_t limit = heap->limit;
    heap->limit = heap->used;
    CHECK(gb_rt_v1_from_cause(heap, NULL, wrapper, cause) == GB_ALLOCATION_FAILED);
    CHECK(!gb_rt_v1_message(wrapper) && !gb_rt_v1_cause(wrapper));
    heap->limit = limit;
    CHECK(gb_rt_v1_alloc(heap, NULL, 0, 128));
    heap->limit = heap->used;
    CHECK(gb_rt_v1_from_cause(heap, NULL, wrapper, cause) == GB_SUCCESS);
    CHECK(gb_rt_v1_cause(wrapper) == cause);
    const char *saved = gb_rt_v1_message(wrapper);
    CHECK(gb_rt_v1_collect(heap, NULL) == 2);
    CHECK(!strcmp(saved, "Inner: failure"));

    size_t retained = heap->used;
    for (int i = 0; i < 8; ++i) {
        cause = gb_rt_v1_throwable(heap, NULL, 13, "Inner", NULL, 0, 0);
        wrapper = gb_rt_v1_throwable(heap, NULL, 12, "Outer", NULL, 0, 0);
        CHECK(cause && wrapper);
        gb_rt_v1_set_message(cause, "failure");
        CHECK(gb_rt_v1_from_cause(heap, NULL, wrapper, cause) == GB_SUCCESS);
        CHECK(gb_rt_v1_message(wrapper) == saved);
        CHECK(gb_rt_v1_collect(heap, NULL) == 2 && heap->used == retained);
    }
    return GB_SUCCESS;
}

static int32_t exhausted(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(!gb_rt_v1_throwable(heap, NULL, GB_ALLOCATION_FAILED, "java.lang.OutOfMemoryError", NULL, 0, 0));
    gb_object *error = gb_rt_v1_failure(heap, NULL, GB_NULL_REFERENCE, "java.lang.NullPointerException", NULL);
    CHECK(error && *(int32_t *)gb_rt_v1_data(error) == GB_ALLOCATION_FAILED);
    CHECK(!strcmp(gb_rt_v1_class_name(error), "java.lang.OutOfMemoryError"));
    gb_rt_v1_set_message(error, "ignored");
    gb_rt_v1_set_cause(error, NULL);
    CHECK(!gb_rt_v1_message(error) && !gb_rt_v1_cause(error));
    CHECK(!gb_rt_v1_fields(error) && !gb_rt_v1_depth(error) && !gb_rt_v1_suppressed_count(error));
    CHECK(!gb_rt_v1_suppressed_array(heap, NULL, error) && !gb_rt_v1_stack_array(heap, NULL, error));
    gb_rt_v1_pending(heap, error);
    CHECK(!gb_rt_v1_collect(heap, NULL) && gb_rt_v1_last(heap) == error);
    return 0;
}

int main(void) {
    CHECK(gb_rt_v1_run(exercise, NULL, 4096) == GB_SUCCESS);
    CHECK(gb_rt_v1_run(composed_messages, NULL, 4096) == GB_SUCCESS);
    CHECK(gb_rt_v1_run(exhausted, NULL, 0) == GB_SUCCESS);
    return 0;
}
