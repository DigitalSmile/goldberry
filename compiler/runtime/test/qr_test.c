#include <inttypes.h>
#include <stdio.h>

extern int32_t kernel(int32_t x, int32_t y, int32_t *result);

// Multiply directly in the QR field without using either lookup table.
static int schoolbook(int a, int b) {
    int product = 0;
    while (b) {
        if (b & 1) product ^= a;
        b >>= 1;
        a <<= 1;
        if (a & 0x100) a ^= 0x11d;
    }
    return product;
}

static int check(int x, int y, int status, int expected) {
    int32_t result = -1;
    int32_t actual = kernel(x, y, &result);
    if (actual == status && result == expected) return 0;
    fprintf(stderr, "kernel(%d, %d) returned %" PRId32 " and wrote %" PRId32
            ", expected %d and %d\n", x, y, actual, result, status, expected);
    return 1;
}

int main(void) {
    for (int x = 0; x < 256; ++x) {
        for (int y = 0; y < 256; ++y) {
            if (check(x, y, 0, schoolbook(x, y))) return 1;
        }
    }
    return check(0, 256, 0, 0) || check(-1, 0, 0, 0)
        || check(1, 256, 3, -1) || check(-1, 1, 3, -1);
}
