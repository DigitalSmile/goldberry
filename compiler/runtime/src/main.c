#include "gb_throwable.h"

#include <errno.h>
#include <inttypes.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

enum { HEAP_BYTES = 16 * 1024 * 1024 };

typedef struct {
    int32_t x, y, result;
} arguments;

static void indent(size_t depth) {
    for (size_t i = 0; i < depth; ++i) fputc('\t', stderr);
}

static void print_message(const char *message) {
    if (!message) return;
    fputs(": ", stderr);
    const char *zero;
    while ((zero = strstr(message, "\xc0\x80"))) {
        fwrite(message, 1, (size_t)(zero - message), stderr);
        fputc(0, stderr);
        message = zero + 2;
    }
    fputs(message, stderr);
}

static void print_stack(gb_object *error, size_t depth) {
    for (int32_t i = 0; i < gb_rt_depth(error); ++i) {
        indent(depth + 1);
        const char *file = gb_rt_file(error, i);
        int32_t line = gb_rt_line(error, i);
        fprintf(stderr, "at %s.%s(%s", gb_rt_class_at(error, i), gb_rt_method(error, i),
                file ? file : "Unknown Source");
        if (file && line >= 0) fprintf(stderr, ":%" PRId32, line);
        fputs(")\n", stderr);
    }
}

// A throwable graph can contain cycles and arbitrarily long cause chains.
static void uncaught(gb_object *error) {
    typedef struct {
        gb_object *object;
        size_t parent, depth;
        int32_t next;
    } report;
    report *seen = NULL;
    size_t count = 0, capacity = 0, parent = SIZE_MAX, depth = 0;
    const char *prefix = "Exception in thread \"main\" ";
    while (error || parent != SIZE_MAX) {
        if (error) {
            size_t i = 0;
            while (i < count && seen[i].object != error) ++i;
            indent(depth);
            fputs(prefix, stderr);
            if (i < count) fputs("[CIRCULAR REFERENCE: ", stderr);
            fputs(gb_rt_class_name(error), stderr);
            print_message(gb_rt_message(error));
            fputs(i < count ? "]\n" : "\n", stderr);
            if (i == count) {
                print_stack(error, depth);
                if (count == capacity) {
                    capacity = capacity ? capacity * 2 : 8;
                    report *more = realloc(seen, capacity * sizeof(report));
                    if (!more) {
                        fputs("Cannot print remaining exceptions\n", stderr);
                        break;
                    }
                    seen = more;
                }
                seen[count] = (report){error, parent, depth, 0};
                parent = count++;
            }
        }
        if (parent == SIZE_MAX) break;
        report *current = &seen[parent];
        if (current->next < gb_rt_suppressed_count(current->object)) {
            error = gb_rt_suppressed(current->object, current->next++);
            depth = current->depth + 1;
            prefix = "Suppressed: ";
        } else {
            error = gb_rt_cause(current->object);
            depth = current->depth;
            parent = current->parent;
            prefix = "Caused by: ";
        }
    }
    free(seen);
}

static int32_t run(gb_heap *heap, void *data) {
    arguments *args = data;
    int32_t status = gb_managed_v1(heap, NULL, args->x, args->y, &args->result);
    if (status > GB_SUCCESS) {
        gb_object *error = gb_rt_last(heap);
        if (error) uncaught(error);
    }
    return status;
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
    uint32_t abi = gb_rt_abi_version();
    if (abi != GB_RT_ABI_VERSION) {
        fprintf(stderr, "Expected runtime ABI %u, found %" PRIu32 "\n", GB_RT_ABI_VERSION, abi);
        return 1;
    }
    int32_t status = gb_rt_run(run, &args, HEAP_BYTES);
    if (status != GB_SUCCESS) {
        fprintf(stderr, "Kernel failed with status %" PRId32 "\n", status);
        return status > 0 ? status : 1;
    }
    return printf("%" PRId32 "\n", args.result) < 0 ? 1 : 0;
}
