#include "gb_foreign.h"
#include "../src/heap.h"
#include "check.h"

#include <errno.h>
#include <inttypes.h>
#include <stdlib.h>
#include <string.h>

typedef struct {
    const char *goldberry, *png;
    int32_t expected[3];
    bool confined;
    size_t calls;
} inputs;

static int32_t verify(gb_heap *heap, void *argument) {
    inputs *args = argument;
    for (int32_t op = 0; op < 3; ++op) {
        gb_rt_collect(heap, NULL);
        int32_t expected = args->expected[op], result = ~expected;
        int32_t status = gb_managed_v1(heap, NULL, op, 0, &result);
        ++args->calls;
        size_t count = gb_rt_lookup_count(heap);
        size_t wanted = args->confined ? 5 * args->calls : 5;
        const char *error = gb_rt_lookup_error(heap);
        if (status || result != expected || count != wanted || gb_rt_last(heap) || error || heap->scopes) {
            fprintf(stderr, "Call %zu op %" PRId32 ": status %" PRId32 ", result %" PRId32
                    " (expected %" PRId32 "), %zu lookups (expected %zu), open scope %d, %s\n",
                    args->calls, op, status, result, expected, count, wanted, heap->scopes != NULL,
                    error ? error : "no lookup error");
            return 1;
        }
    }
    return 0;
}

static int32_t session(gb_application *application, void *argument) {
    inputs *args = argument;
    args->calls = 0;
    CHECK(gb_rt_library(application, "goldberry", args->goldberry) == 0);
    CHECK(gb_rt_library(application, "png", args->png) == 0);
    CHECK(gb_rt_call(application, verify, args) == 0);
    return gb_rt_call(application, verify, args);
}

static int32_t missing(gb_heap *heap, void *argument) {
    (void)argument;
    gb_rt_collect(heap, NULL);
    int32_t result = 123456;
    int32_t status = gb_managed_v1(heap, NULL, 0, 0, &result);
    const char *error = gb_rt_lookup_error(heap);
    CHECK(status > 0 && result == 123456 && gb_rt_last(heap) && !heap->scopes);
    CHECK(error && strstr(error, "goldberry_"));
    printf("Missing required symbol returned %" PRId32 ": %s\n", status, error);
    return 0;
}

static int32_t wrong_library(gb_application *application, void *argument) {
    inputs *args = argument;
    CHECK(gb_rt_library(application, "goldberry", args->png) == 0);
    CHECK(gb_rt_library(application, "png", args->png) == 0);
    return gb_rt_call(application, missing, NULL);
}

int main(int argc, char **argv) {
    if (argc != 6 && !(argc == 7 && !strcmp(argv[6], "confined"))) {
        fprintf(stderr, "Usage: %s goldberry-path png-path abi layout-count png-version [confined]\n", argv[0]);
        return 1;
    }
    inputs args = {.goldberry = argv[1], .png = argv[2], .confined = argc == 7};
    for (int i = 0; i < 3; ++i) {
        char *end;
        errno = 0;
        intmax_t value = strtoimax(argv[i + 3], &end, 10);
        CHECK(!errno && end != argv[i + 3] && !*end && value >= INT32_MIN && value <= INT32_MAX);
        args.expected[i] = (int32_t)value;
    }
    CHECK(gb_rt_abi_version() == GB_RT_ABI_VERSION);
    CHECK(gb_rt_application(session, &args, 16 * 1024) == 0);
    CHECK(gb_rt_application(session, &args, 16 * 1024) == 0);
    CHECK(gb_rt_application(wrong_library, &args, 16 * 1024) == 0);
    return 0;
}
