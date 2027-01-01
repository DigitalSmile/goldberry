#include "heap.h"

#include <rpmalloc.h>

_Static_assert(sizeof(void *) == 8 && sizeof(size_t) == 8 && sizeof(int32_t) == 4, "64-bit kernel ABI");
_Static_assert(_Alignof(void *) == 8 && _Alignof(size_t) == 8 && _Alignof(int32_t) == 4, "kernel alignment");
_Static_assert(sizeof(gb_frame) == 24 && _Alignof(gb_frame) == 8, "64-bit root frame");
_Static_assert(offsetof(gb_frame, caller) == 0 && offsetof(gb_frame, slots) == 8
               && offsetof(gb_frame, count) == 16, "root frame offsets");

uint32_t gb_rt_abi_version(void) {
    return GB_RT_ABI_VERSION;
}

int32_t gb_rt_require_abi_1(gb_heap *heap) {
    _Static_assert(GB_RT_ABI_VERSION == 1, "Rename the managed entry guard when changing the runtime ABI");
    if (!heap || heap->abi != GB_RT_ABI_VERSION) return -1;
    heap->last = NULL;
    return GB_SUCCESS;
}

static gb_object **slots(gb_object *object) {
    return (gb_object **)(object + 1);
}

gb_object **gb_rt_slot(gb_object *object, size_t index) {
    return object && index < object->references ? slots(object) + index : NULL;
}

void *gb_rt_data(gb_object *object) {
    if (!object) return NULL;
    if (!object->size) return &object->emergency_status;
    return slots(object) + object->references;
}

static void mark(gb_object **pending, gb_object *object) {
    if (!object || object->marked) return;
    object->marked = true;
    object->pending = *pending;
    *pending = object;
}

size_t gb_rt_collect(gb_heap *heap, const gb_frame *roots) {
    // The work list uses the objects themselves so collection never needs to allocate.
    gb_object *pending = NULL;
    mark(&pending, heap->state);
    mark(&pending, heap->last);
    mark(&pending, heap->messages);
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

gb_object *gb_rt_alloc(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes) {
    if (bytes > PTRDIFF_MAX - sizeof(gb_object)
            || references > (PTRDIFF_MAX - sizeof(gb_object) - bytes) / sizeof(gb_object *)) return NULL;
    size_t size = sizeof(gb_object) + references * sizeof(gb_object *) + bytes;
    if (size > heap->limit) return NULL;
    if (size > heap->limit - heap->used) {
        gb_rt_collect(heap, roots);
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

gb_object *gb_rt_state(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes) {
    gb_object *state = heap->state;
    if (!state) {
        heap->state = gb_rt_alloc(heap, roots, references, bytes);
        return heap->state;
    }
    size_t payload = state->size - sizeof(gb_object) - state->references * sizeof(gb_object *);
    return state->references == references && payload == bytes ? state : NULL;
}

gb_object *gb_rt_exception(gb_heap *heap, const gb_frame *roots, int32_t status) {
    if (status < GB_DIVIDE_BY_ZERO || status > GB_NO_CLASS_DEF_FOUND) return NULL;
    gb_object *exception = gb_rt_alloc(heap, roots, 0, sizeof(status));
    if (!exception) return &heap->emergency;
    exception->shape = GB_LEGACY_EXCEPTION;
    *(int32_t *)gb_rt_data(exception) = status;
    return exception;
}
