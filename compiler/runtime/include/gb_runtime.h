#ifndef GOLDBERRY_RUNTIME_H
#define GOLDBERRY_RUNTIME_H

#include <stddef.h>
#include <stdint.h>

typedef struct gb_heap gb_heap;
typedef struct gb_object gb_object;

// Every slot contains NULL or a live object from this heap. Keep the chain valid through each call.
typedef struct gb_frame {
    const struct gb_frame *caller;
    gb_object **slots;
    size_t count;
} gb_frame;

typedef int32_t (*gb_entry)(gb_heap *heap, void *argument);

// Synchronous, exclusive use of rpmalloc. Entry returns a nonnegative status. Host errors are negative.
int32_t gb_rt_v1_run(gb_entry entry, void *argument, size_t heap_bytes);

// All objects belong to this worker. Allocation may collect and returns NULL on exhaustion.
gb_object *gb_rt_v1_alloc(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes);
// Returns the number of objects reclaimed. Only root and object slots are traced.
size_t gb_rt_v1_collect(gb_heap *heap, const gb_frame *roots);
// An out-of-bounds index has no slot. Pointers into an object cannot keep it alive.
gb_object **gb_rt_v1_slot(gb_object *object, size_t index);
// The caller may use exactly the requested number of scalar bytes while the object is live.
void *gb_rt_v1_data(gb_object *object);

#endif
