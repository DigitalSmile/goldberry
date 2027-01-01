#include "check.h"

#include <stdint.h>

extern int32_t kernel(int32_t x, int32_t y, int32_t *result);

int main(void) {
    const int32_t expected[] = {71, 3, 50123};
    for (int32_t op = 0; op < 3; ++op) {
        int32_t result = 0;
        CHECK(kernel(op, 0, &result) == 0 && result == expected[op]);
    }
    return 0;
}
