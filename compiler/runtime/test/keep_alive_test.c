#include "gb_runtime.h"
#include "check.h"

static int32_t keep_alive(gb_heap *heap, void *argument) {
    (void)argument;
    for (int n = 1; n <= 2; ++n) {
        // The 160-byte budget fits the parent, garbage and first array. Only the helper must collect.
        gb_object *root = gb_rt_v1_alloc(heap, NULL, 0, sizeof(int32_t));
        const gb_frame parent = {NULL, &root, 1};
        CHECK(root && gb_rt_v1_alloc(heap, &parent, 0, sizeof(int32_t)));
        int32_t result = -1;
        CHECK(gb_managed_v1(heap, &parent, n, 7, &result) == GB_SUCCESS);
        CHECK(result == (n == 1 ? 14 : 7));
        CHECK(gb_rt_v1_collect(heap, NULL) == 3); // Parent and both arrays survived the helper.
    }

    int32_t result = 123;
    CHECK(gb_managed_v1(heap, NULL, -1, 7, &result) == GB_NEGATIVE_LENGTH && result == 123);
    CHECK(gb_managed_v1(heap, NULL, INT32_MAX, 7, &result) == GB_ALLOCATION_FAILED && result == 123);
    CHECK(gb_rt_v1_collect(heap, NULL) == 0);
    CHECK(gb_managed_v1(heap, NULL, 0, 7, &result) == GB_ARRAY_BOUNDS && result == 123);
    CHECK(gb_rt_v1_collect(heap, NULL) == 1);
    // One 84-byte array fits. The second allocation must fail without reclaiming the first.
    CHECK(gb_managed_v1(heap, NULL, 10, 7, &result) == GB_ALLOCATION_FAILED && result == 123);
    CHECK(gb_rt_v1_collect(heap, NULL) == 1);
    return 0;
}

int main(void) {
    CHECK(gb_rt_v1_run(keep_alive, NULL, 160) == 0);
    return 0;
}
