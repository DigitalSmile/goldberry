#ifndef GOLDBERRY_RUNTIME_H
#define GOLDBERRY_RUNTIME_H

#include <stddef.h>
#include <stdint.h>

typedef struct gb_heap gb_heap;
typedef struct gb_object gb_object;
typedef struct gb_application gb_application;

// Compare this header with the linked provider before starting an application.
#define GB_RT_ABI_VERSION 1u
uint32_t gb_rt_abi_version(void);

// Mandatory first call for generated code that imports runtime services.
// Clears the previous failure on success. A missing or incompatible heap returns a negative status.
int32_t gb_rt_require_abi_1(gb_heap *heap);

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
int32_t gb_rt_application(gb_main main, void *argument, size_t heap_bytes);
// Runs entry synchronously on a new worker. Overlapping and nested calls fail immediately.
int32_t gb_rt_call(gb_application *application, gb_entry entry, void *argument);
// One call in a fresh application. Callbacks return nonnegative statuses. Host errors are negative.
int32_t gb_rt_run(gb_entry entry, void *argument, size_t heap_bytes);

// Only the active worker may access the heap. Allocation may collect and returns NULL on exhaustion.
gb_object *gb_rt_alloc(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes);
// One rooted state object per application. The first successful call fixes its shape.
// May collect. Returns NULL on exhaustion or a different reference count or byte length.
gb_object *gb_rt_state(gb_heap *heap, const gb_frame *roots, size_t references, size_t bytes);
// May collect. Read the resulting int32_t status through gb_rt_data before dispatch.
// Exhaustion yields the application's reserved allocation failure. Invalid statuses return NULL.
gb_object *gb_rt_exception(gb_heap *heap, const gb_frame *roots, int32_t status);
// Returns the number of objects reclaimed. Traces application roots, frame slots and object slots.
size_t gb_rt_collect(gb_heap *heap, const gb_frame *roots);
// An out-of-bounds index has no slot. Pointers into an object cannot keep it alive.
gb_object **gb_rt_slot(gb_object *object, size_t index);
// The caller may use exactly the requested number of scalar bytes while the object is live.
void *gb_rt_data(gb_object *object);

enum gb_array_component {
    GB_ARRAY_INT = -1,
    GB_ARRAY_BYTE = -2,
    GB_ARRAY_BOOLEAN = -3,
    GB_ARRAY_SHORT = -4,
    GB_ARRAY_CHAR = -5,
    GB_ARRAY_THROWABLE = 1,
    GB_ARRAY_STACK_ELEMENT = 2,
    GB_ARRAY_OBJECT = 3
};

// Components >= 4 identify program-specific throwable subtypes. The predicate cannot collect.
typedef int32_t (*gb_accepts)(int32_t component, int32_t throwable_kind);

// The first scalar word is the immutable length. Each element occupies one signed
// int32_t word or one traced slot. Allocation and shallow clone may collect.
gb_object *gb_rt_alloc_array(gb_heap *heap, const gb_frame *roots, int32_t length, int32_t component);
// Boolean, short and char require this symbol so older providers fail at link time.
gb_object *gb_rt_alloc_narrow_array(gb_heap *heap, const gb_frame *roots, int32_t length, int32_t component);
int32_t gb_rt_array_type(gb_object *object);
gb_object *gb_rt_array_clone(gb_heap *heap, const gb_frame *roots, gb_object *array);

// Only managed object headers or NULL are valid references. Neither operation collects.
// GB_APPLICATION_EXCEPTION means ArrayStoreException. A checked copy keeps its successful prefix.
int32_t gb_rt_array_store(gb_object *array, int32_t index, gb_object *value, gb_accepts accepts);
int32_t gb_rt_arraycopy(gb_object *src, int32_t src_pos, gb_object *dst, int32_t dst_pos,
                        int32_t length, gb_accepts accepts);

#endif
