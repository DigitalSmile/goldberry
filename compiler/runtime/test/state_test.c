#include "../src/heap.h"
#include "gb_throwable.h"
#include "check.h"

#include <inttypes.h>

enum { UNWRITTEN = 123456 };

static _Thread_local int visits;

static bool matches(gb_heap *heap, int32_t op, int32_t x, int32_t status, int32_t expected) {
    int32_t result = UNWRITTEN;
    int32_t actual = gb_managed_v1(heap, NULL, op, x, &result);
    if ((actual != GB_SUCCESS) != (gb_rt_v1_last(heap) != NULL)) return false;
    gb_rt_v1_pending(heap, NULL);
    gb_rt_v1_collect(heap, NULL);
    if (actual == status && result == expected) return true;
    fprintf(stderr, "run(%" PRId32 ", %" PRId32 ") returned status %" PRId32 " and result %" PRId32 "\n",
            op, x, actual, result);
    return false;
}

static int32_t initialize(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(++visits == 1);
    CHECK(heap->used == 0);
    CHECK(matches(heap, 0, 3, GB_SUCCESS, 103));
    CHECK(matches(heap, 17, INT32_MIN, GB_SUCCESS, 1));
    CHECK(matches(heap, 5, 0, GB_SUCCESS, 7));
    CHECK(matches(heap, 6, 0, GB_INITIALIZER_ERROR, UNWRITTEN));
    return 0;
}

static int32_t exercise(gb_heap *heap, void *retained) {
    CHECK(++visits == 1);
    CHECK(matches(heap, 0, 4, GB_SUCCESS, 207));
    CHECK(matches(heap, 1, 0, GB_SUCCESS, 42));
    CHECK(matches(heap, 1, 2, GB_SUCCESS, 21));
    CHECK(matches(heap, 11, 0, GB_SUCCESS, 0));
    CHECK(matches(heap, 2, 0, GB_SUCCESS, 77));
    CHECK(matches(heap, 11, 0, GB_SUCCESS, 1));
    CHECK(matches(heap, 3, -1, GB_SUCCESS, 44));
    CHECK(matches(heap, 3, 0, GB_SUCCESS, 33));
    CHECK(matches(heap, 3, 2, GB_SUCCESS, 22));
    CHECK(matches(heap, 4, 0, GB_SUCCESS, 66));
    CHECK(matches(heap, 5, 0, GB_SUCCESS, 8));
    CHECK(matches(heap, 6, 0, GB_NO_CLASS_DEF_FOUND, UNWRITTEN));
    CHECK(matches(heap, 7, 0, GB_DIVIDE_BY_ZERO, UNWRITTEN));
    CHECK(matches(heap, 8, 100000, GB_SUCCESS, 55));
    CHECK(matches(heap, 9, 0, GB_SUCCESS, 91));
    CHECK(matches(heap, 10, 0, GB_NULL_REFERENCE, UNWRITTEN));
    CHECK(matches(heap, 12, -1, GB_SUCCESS, 32));
    CHECK(matches(heap, 12, 1, GB_SUCCESS, 32));
    CHECK(matches(heap, 13, 0, GB_SUCCESS, 127));
    CHECK(matches(heap, 13, 2, GB_SUCCESS, 21));
    CHECK(matches(heap, 14, 0, GB_SUCCESS, 42));
    CHECK(matches(heap, 15, 0, GB_SUCCESS, 2));
    CHECK(matches(heap, 15, 1, GB_SUCCESS, 1));
    CHECK(matches(heap, 16, 0, GB_NO_CLASS_DEF_FOUND, UNWRITTEN));
    CHECK(matches(heap, 16, 0, GB_NO_CLASS_DEF_FOUND, UNWRITTEN));

    size_t budget = heap->limit;
    heap->limit = heap->used;
    CHECK(matches(heap, 14, 0, GB_ALLOCATION_FAILED, UNWRITTEN));
    CHECK(matches(heap, 8, 1, GB_SUCCESS, 55));
    heap->limit = budget;

    // Each rethrow allocates three arrays. The heap can hold only one at a time.
    size_t live = heap->used;
    CHECK(live > 0);
    for (int i = 0; i < 100; ++i) {
        CHECK(matches(heap, 2, 0, GB_SUCCESS, 77));
        CHECK(heap->used == live);
    }
    CHECK(matches(heap, 11, 0, GB_SUCCESS, 101));
    CHECK(matches(heap, 17, 21, GB_SUCCESS, 42));
    CHECK(heap->used == live);
    *(size_t *)retained = live;
    return 0;
}

static int32_t session(gb_application *application, void *retained) {
    CHECK(gb_rt_v1_call(application, initialize, NULL) == 0);
    return gb_rt_v1_call(application, exercise, retained);
}

int main(void) {
    size_t first = 0, second = 0;
    CHECK(gb_rt_v1_application(session, &first, 16 * 1024) == 0);
    CHECK(gb_rt_v1_application(session, &second, 16 * 1024) == 0);
    CHECK(first == second);
    printf("Each application retained %zu bytes after 100 rethrows\n", first);
    return 0;
}
