#include "gb_throwable.h"
#include "check.h"

#include <fenv.h>

static int matches(gb_heap *heap, int32_t op, int32_t x) {
    gb_rt_collect(heap, NULL);
    int32_t result = 0;
    return gb_managed_v1(heap, NULL, op, x, &result) == GB_SUCCESS
            && result == 1 && !gb_rt_last(heap);
}

static int32_t remember(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(matches(heap, 0, 1));
    return 0;
}

static int32_t verify(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(matches(heap, 1, 0));
    CHECK(matches(heap, 2, 0));
    CHECK(matches(heap, 2, 1));
    CHECK(matches(heap, 3, 1));
    CHECK(matches(heap, 4, 2));
    CHECK(matches(heap, 4, 0));

    // Java rounds 16777217 down to the even float. The caller would round up.
    int previous = fegetround();
    CHECK(previous >= 0 && fesetround(FE_UPWARD) == 0);
    CHECK(matches(heap, 5, 16777217));
    CHECK(fegetround() == FE_UPWARD);
    int32_t result = 123456;
    CHECK(gb_managed_v1(heap, NULL, 6, 16777217, &result) == GB_DIVIDE_BY_ZERO);
    CHECK(fegetround() == FE_UPWARD);
    CHECK(fesetround(previous) == 0);
    CHECK(result == 123456 && gb_rt_last(heap));
    return 0;
}

static int32_t session(gb_application *application, void *argument) {
    (void)argument;
    CHECK(gb_rt_call(application, remember, NULL) == 0);
    return gb_rt_call(application, verify, NULL);
}

int main(void) {
    CHECK(gb_rt_application(session, NULL, 16 * 1024) == 0);
    return 0;
}
