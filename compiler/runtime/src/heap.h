#ifndef GOLDBERRY_HEAP_H
#define GOLDBERRY_HEAP_H

#include "gb_runtime.h"

struct gb_heap {
    gb_object *objects;
    size_t used;
    size_t limit;
};

#endif
