#include "gb_runtime.h"

#include <errno.h>
#include <inttypes.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>

extern int32_t kernel(int32_t x, int32_t y, int32_t *result);

typedef struct {
    int32_t x, y, result;
} arguments;

static int32_t run(gb_heap *heap, void *data) {
    (void)heap;
    arguments *args = data;
    return kernel(args->x, args->y, &args->result);
}

static bool parse(const char *text, int32_t *result) {
    char *end;
    errno = 0;
    intmax_t value = strtoimax(text, &end, 10);
    if (errno || end == text || *end || value < INT32_MIN || value > INT32_MAX) return false;
    *result = (int32_t)value;
    return true;
}

int main(int argc, char **argv) {
    arguments args = {0};
    if (argc != 3 || !parse(argv[1], &args.x) || !parse(argv[2], &args.y)) {
        fputs("Expected two signed 32-bit integers\n", stderr);
        return 1;
    }
    int32_t status = gb_rt_v1_run(run, &args, 0);
    if (status != 0) {
        fprintf(stderr, "Kernel failed with status %" PRId32 "\n", status);
        return status == 2 ? 2 : 1;
    }
    return printf("%" PRId32 "\n", args.result) < 0 ? 1 : 0;
}
