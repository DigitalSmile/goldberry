#include "gb_throwable.h"
#include "check.h"

#include <string.h>

static int matches(gb_heap *heap, int32_t op, int32_t x, int32_t expected) {
    gb_rt_v1_collect(heap, NULL);
    int32_t result = 123456;
    return gb_managed_v1(heap, NULL, op, x, &result) == GB_SUCCESS
            && result == expected && !gb_rt_v1_last(heap);
}

static int32_t copies(gb_heap *heap, void *argument) {
    (void)argument;
    CHECK(matches(heap, 0, 0, 1123));
    CHECK(matches(heap, 1, 0, 1));
    for (int op = 2; op <= 4; ++op) {
        CHECK(matches(heap, op, -1, -78));
        CHECK(matches(heap, op, 3, -78));
        CHECK(matches(heap, op, INT32_MAX, -78));
    }
    CHECK(matches(heap, 4, 2, 12));
    CHECK(matches(heap, 5, 0, 78));
    CHECK(matches(heap, 5, INT32_MAX, -78));
    CHECK(matches(heap, 6, 0, 1));
    CHECK(matches(heap, 6, 1, 1));
    for (int x = 0; x < 3; ++x) CHECK(matches(heap, 7, x, 1));
    // The 5 KiB scratch must be collected for two 6 KiB arrays. Two 8 KiB arrays cannot fit.
    CHECK(matches(heap, 8, 1536, 42));
    CHECK(matches(heap, 8, 2048, -5));
    CHECK(matches(heap, 9, 2, 1));
    CHECK(matches(heap, 9, 4, 2));
    CHECK(matches(heap, 10, 0, 1));
    CHECK(matches(heap, 11, 0, 1));
    CHECK(matches(heap, 12, 0, 42));
    CHECK(matches(heap, 13, 0, 1));
    CHECK(matches(heap, 13, 1, 2));
    int32_t result = 123456;
    CHECK(gb_managed_v1(heap, NULL, 12, 1, &result) == GB_APPLICATION_EXCEPTION);
    const char *name = gb_rt_v1_class_name(gb_rt_v1_last(heap));
    CHECK(result == 123456 && name && !strcmp(name, "java.lang.ArrayStoreException"));
    return 0;
}

int main(void) {
    CHECK(gb_rt_v1_run(copies, NULL, 16 * 1024) == 0);
    return 0;
}
