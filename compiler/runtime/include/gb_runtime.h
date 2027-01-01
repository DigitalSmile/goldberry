#ifndef GOLDBERRY_RUNTIME_H
#define GOLDBERRY_RUNTIME_H

#include <stddef.h>
#include <stdint.h>

typedef struct gb_heap gb_heap;
typedef struct gb_object gb_object;
typedef struct gb_application gb_application;

// Every slot contains NULL or a live object from this heap. Keep the chain valid through each call.
typedef struct gb_frame {
    const struct gb_frame *caller;
    gb_object **slots;
    size_t count;
} gb_frame;

typedef int32_t (*gb_entry)(gb_heap *heap, void *argument);
typedef int32_t (*gb_main)(gb_application *application, void *argument);

enum gb_kernel_status {
    GB_SUCCESS = 0,
    GB_DIVIDE_BY_ZERO = 2,
    GB_ARRAY_BOUNDS = 3,
    GB_NEGATIVE_LENGTH = 4,
    GB_ALLOCATION_FAILED = 5,
    GB_NULL_REFERENCE = 6,
    GB_INITIALIZER_ERROR = 7,
    GB_NO_CLASS_DEF_FOUND = 8,
    GB_ILLEGAL_ARGUMENT = 9,
    GB_ILLEGAL_STATE = 10,
    GB_CLASS_CAST = 11,
    GB_APPLICATION_EXCEPTION = 12
};

// Defined by every compiled object. Only success writes to the caller's result slot.
int32_t gb_managed_v1(gb_heap *heap, const gb_frame *parent, int32_t x, int32_t y, int32_t *result);

// Runs main on the caller thread with exclusive use of rpmalloc. The application is valid
// only during main. Join all host threads using it before returning.
int32_t gb_rt_v1_application(gb_main main, void *argument, size_t heap_bytes);
// Runs entry synchronously on a new worker. Overlapping and nested calls fail immediately.
int32_t gb_rt_v1_call(gb_application *application, gb_entry entry, void *argument);
// One call in a fresh application. Callbacks return nonnegative statuses. Host errors are negative.
int32_t gb_rt_v1_run(gb_entry entry, void *argument, size_t heap_bytes);

// Only the active worker may access the heap. Allocation may collect and returns NULL on exhaustion.
gb_object *gb_rt_v1_alloc(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes);
// One rooted state object per application. The first successful call fixes its shape.
// May collect. Returns NULL on exhaustion or a different reference count or byte length.
gb_object *gb_rt_v1_state(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes);
// May collect. Read the resulting int32_t status through gb_rt_v1_data before dispatch.
// Exhaustion yields the application's reserved allocation failure. Invalid statuses return NULL.
gb_object *gb_rt_v1_exception(gb_heap *heap, const gb_frame *roots, int32_t status);
// Returns the number of objects reclaimed. Traces application roots, frame slots and object slots.
size_t gb_rt_v1_collect(gb_heap *heap, const gb_frame *roots);
// An out-of-bounds index has no slot. Pointers into an object cannot keep it alive.
gb_object **gb_rt_v1_slot(gb_object *object, size_t index);
// The caller may use exactly the requested number of scalar bytes while the object is live.
void *gb_rt_v1_data(gb_object *object);

#endif
