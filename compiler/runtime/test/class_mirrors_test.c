#include "gb_throwable.h"
#include "check.h"

static int matches(gb_heap *heap, int32_t op, int32_t x) {
    gb_rt_collect(heap, NULL);
    int32_t result = 0;
    return gb_managed_v1(heap, NULL, op, x, &result) == GB_SUCCESS
            && result == 1 && !gb_rt_last(heap);
}

static int32_t remember(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(matches(heap, 0, 0));
    return 0;
}

static int32_t query(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(matches(heap, 1, 0));
    CHECK(matches(heap, 2, 0));
    for (int x = 0; x < 3; ++x) CHECK(matches(heap, 3, x));
    CHECK(matches(heap, 4, 0));
    CHECK(matches(heap, 5, 0));
    CHECK(matches(heap, 5, 1));
    return 0;
}

static int32_t session(gb_application *application, void *argument) {
    (void)argument;
    CHECK(gb_rt_call(application, remember, NULL) == 0);
    return gb_rt_call(application, query, NULL);
}

int main(void) {
    CHECK(gb_rt_application(session, NULL, 16 * 1024) == 0);
    CHECK(gb_rt_application(session, NULL, 16 * 1024) == 0);
    return 0;
}
