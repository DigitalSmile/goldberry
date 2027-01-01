#ifndef GOLDBERRY_HEAP_H
#define GOLDBERRY_HEAP_H

#include "gb_throwable.h"

#include <stdatomic.h>
#include <stdbool.h>

enum { GB_PLAIN, GB_THROWABLE, GB_LEGACY_EXCEPTION, GB_STACK_ELEMENT, GB_ARRAY };

// The reference slots immediately follow this header. Scalar bytes follow the slots.
struct gb_object {
    gb_object *next;
    gb_object *pending;
    size_t references;
    size_t size;
    bool marked;
    uint8_t shape;
    union {
        int32_t emergency_status;
        int32_t component;
    };
};

_Static_assert(sizeof(gb_object) == 40 && _Alignof(gb_object) == 8, "64-bit object header");
_Static_assert(offsetof(gb_object, shape) == 33 && offsetof(gb_object, component) == 36, "object tag offsets");

struct gb_heap {
    // Self-contained kernels use this prefix for diagnostics without importing heap services.
    uint64_t abi;
    void (*report)(gb_heap *, const gb_frame *, int32_t, const char *, const gb_trace *);
    gb_object *objects;
    gb_object *state;
    gb_object *last;
    gb_object *messages;
    gb_object emergency;
    size_t used;
    size_t limit;
    struct gb_library *libraries;
    struct gb_scope *scopes;
    size_t lookups;
    char lookup_error[512];
};

_Static_assert(offsetof(gb_heap, abi) == 0 && offsetof(gb_heap, report) == 8, "scalar reporter ABI");

struct gb_application {
    gb_heap heap;
    atomic_flag busy;
    bool started;
};

extern _Thread_local gb_heap *gb_current_heap;
void gb_close_scopes(gb_heap *heap);
void gb_close_libraries(gb_heap *heap);

#endif
