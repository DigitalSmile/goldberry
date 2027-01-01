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
    CHECK(matches(heap, 0, -128));
    return 0;
}

static int32_t verify(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(matches(heap, 1, -128));
    CHECK(matches(heap, 2, -128));
    const int32_t values[] = {0x17fff, 0x1807f, INT32_MAX, INT32_MIN};
    for (size_t i = 0; i < sizeof(values) / sizeof(values[0]); ++i) {
        CHECK(matches(heap, 0, values[i]));
        CHECK(matches(heap, 1, values[i]));
        CHECK(matches(heap, 2, values[i]));
    }
    CHECK(matches(heap, 3, 0));
    CHECK(matches(heap, 3, 1));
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
