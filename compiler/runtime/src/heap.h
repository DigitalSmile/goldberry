#ifndef GOLDBERRY_HEAP_H
#define GOLDBERRY_HEAP_H

#include "gb_runtime.h"

#include <stdbool.h>

// The reference slots immediately follow this header. Scalar bytes follow the slots.
struct gb_object {
    gb_object *next;
    gb_object *pending;
    size_t references;
    size_t size;
    bool marked;
    int32_t emergency_status;
};

struct gb_heap {
    gb_object *objects;
    gb_object *state;
    gb_object emergency;
    size_t used;
    size_t limit;
};

#endif
