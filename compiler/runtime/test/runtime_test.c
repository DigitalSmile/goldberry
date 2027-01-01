#include "gb_runtime.h"

#include <stdio.h>

_Static_assert(sizeof(void *) == 8 && sizeof(gb_frame) == 24, "64-bit root frame");
_Static_assert(offsetof(gb_frame, caller) == 0 && offsetof(gb_frame, slots) == 8
               && offsetof(gb_frame, count) == 16, "root frame offsets");

#define CHECK(condition) do { if (!(condition)) { \
    fprintf(stderr, "failed at line %d: %s\n", __LINE__, #condition); return 1; \
} } while (0)

static _Thread_local int caller;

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
    CHECK(gb_rt_v1_run(NULL, NULL, 0) < 0);
    CHECK(gb_rt_v1_run(deep_chain, NULL, 1024 * 1024) == 0);
    for (int i = 0; i < 3; ++i) {
        int result = 0;
        CHECK(gb_rt_v1_run(exercise, &result, 1024) == 2);
        CHECK(result == 42);
    }
    return 0;
}
