#include "heap.h"

#include <stdbool.h>
#include <rpmalloc.h>

_Static_assert(sizeof(void *) == 8 && sizeof(size_t) == 8 && sizeof(int32_t) == 4, "64-bit kernel ABI");
_Static_assert(_Alignof(void *) == 8 && _Alignof(size_t) == 8 && _Alignof(int32_t) == 4, "kernel alignment");
_Static_assert(sizeof(gb_frame) == 24 && _Alignof(gb_frame) == 8, "64-bit root frame");
_Static_assert(offsetof(gb_frame, caller) == 0 && offsetof(gb_frame, slots) == 8
               && offsetof(gb_frame, count) == 16, "root frame offsets");

// The reference slots immediately follow this header. Scalar bytes follow the slots.
struct gb_object {
    gb_object *next;
    gb_object *pending;
    size_t references;
    size_t size;
    bool marked;
};

static gb_object **slots(gb_object *object) {
    return (gb_object **)(object + 1);
}

gb_object **gb_rt_v1_slot(gb_object *object, size_t index) {
    return object && index < object->references ? slots(object) + index : NULL;
}

void *gb_rt_v1_data(gb_object *object) {
    return object ? slots(object) + object->references : NULL;
}

static void mark(gb_object **pending, gb_object *object) {
    if (!object || object->marked) return;
    object->marked = true;
    object->pending = *pending;
    *pending = object;
}

size_t gb_rt_v1_collect(gb_heap *heap, const gb_frame *roots) {
    // The work list uses the objects themselves so collection never needs to allocate.
    gb_object *pending = NULL;
    for (const gb_frame *frame = roots; frame; frame = frame->caller) {
        for (size_t i = 0; i < frame->count; ++i) mark(&pending, frame->slots[i]);
    }
    while (pending) {
        gb_object *object = pending;
        pending = object->pending;
        for (size_t i = 0; i < object->references; ++i) mark(&pending, slots(object)[i]);
    }

    size_t freed = 0;
    gb_object **link = &heap->objects;
    while (*link) {
        gb_object *object = *link;
        if (object->marked) {
            object->marked = false;
            link = &object->next;
        } else {
            *link = object->next;
            heap->used -= object->size;
            rpfree(object);
            ++freed;
        }
    }
    return freed;
}

gb_object *gb_rt_v1_alloc(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes) {
    if (bytes > PTRDIFF_MAX - sizeof(gb_object)
            || references > (PTRDIFF_MAX - sizeof(gb_object) - bytes) / sizeof(gb_object *)) return NULL;
    size_t size = sizeof(gb_object) + references * sizeof(gb_object *) + bytes;
    if (size > heap->limit) return NULL;
    if (size > heap->limit - heap->used) {
        gb_rt_v1_collect(heap, roots);
        if (size > heap->limit - heap->used) return NULL;
    }
    gb_object *object = rpcalloc(1, size);
    if (!object) return NULL;
    object->references = references;
    object->size = size;
    object->next = heap->objects;
    heap->objects = object;
    heap->used += size;
    return object;
}
