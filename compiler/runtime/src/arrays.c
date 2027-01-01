#include "heap.h"

#include <string.h>

static gb_object *allocate(gb_heap *heap, const gb_frame *roots, int32_t length, int32_t component) {
    if (length < 0) return NULL;
    size_t slots = component > 0 ? (size_t)length : 0;
    size_t words = component < 0 ? (size_t)length + 1 : 1;
    gb_object *array = gb_rt_alloc(heap, roots, slots, words * sizeof(int32_t));
    if (!array) return NULL;
    array->shape = GB_ARRAY;
    array->component = component;
    *(int32_t *)gb_rt_data(array) = length;
    return array;
}

gb_object *gb_rt_alloc_array(gb_heap *heap, const gb_frame *roots, int32_t length, int32_t component) {
    if (component < GB_ARRAY_BYTE || !component) return NULL;
    return allocate(heap, roots, length, component);
}

gb_object *gb_rt_alloc_narrow_array(gb_heap *heap, const gb_frame *roots, int32_t length, int32_t component) {
    if (component < GB_ARRAY_CHAR || component > GB_ARRAY_BOOLEAN) return NULL;
    return allocate(heap, roots, length, component);
}

int32_t gb_rt_array_type(gb_object *object) {
    return object && object->shape == GB_ARRAY ? object->component : 0;
}

gb_object *gb_rt_array_clone(gb_heap *heap, const gb_frame *roots, gb_object *array) {
    int32_t component = gb_rt_array_type(array);
    if (!component) return NULL;
    const gb_frame frame = {roots, &array, 1};
    int32_t length = *(int32_t *)gb_rt_data(array);
    gb_object *clone = allocate(heap, &frame, length, component);
    // Copy the traced slots and scalar payload, leaving the new collector header intact.
    if (clone) memcpy(clone + 1, array + 1, array->size - sizeof(*array));
    return clone;
}

static bool assignable(int32_t component, gb_object *value, gb_accepts accepts) {
    if (!value || component == GB_ARRAY_OBJECT) return true;
    if (component == GB_ARRAY_STACK_ELEMENT) return value->shape == GB_STACK_ELEMENT;
    int32_t kind = gb_rt_kind(value);
    return kind && (component == GB_ARRAY_THROWABLE || (accepts && accepts(component, kind)));
}

int32_t gb_rt_array_store(gb_object *array, int32_t index, gb_object *value, gb_accepts accepts) {
    if (!array) return GB_NULL_REFERENCE;
    int32_t component = gb_rt_array_type(array);
    if (component <= 0) return GB_APPLICATION_EXCEPTION;
    gb_object **slot = gb_rt_slot(array, (size_t)index);
    if (!slot) return GB_ARRAY_BOUNDS;
    if (!assignable(component, value, accepts)) return GB_APPLICATION_EXCEPTION;
    *slot = value;
    return GB_SUCCESS;
}

int32_t gb_rt_arraycopy(gb_object *src, int32_t src_pos, gb_object *dst, int32_t dst_pos,
                        int32_t length, gb_accepts accepts) {
    if (!src || !dst) return GB_NULL_REFERENCE;
    int32_t from = gb_rt_array_type(src);
    int32_t to = gb_rt_array_type(dst);
    if (!from || !to || (from != to && (from < 0 || to < 0))) return GB_APPLICATION_EXCEPTION;
    int32_t *source = gb_rt_data(src);
    int32_t *target = gb_rt_data(dst);
    if (src_pos < 0 || dst_pos < 0 || length < 0 || length > *source - src_pos || length > *target - dst_pos)
        return GB_ARRAY_BOUNDS;
    if (!length) return GB_SUCCESS;
    if (from < 0) {
        memmove(target + 1 + dst_pos, source + 1 + src_pos, (size_t)length * sizeof(int32_t));
        return GB_SUCCESS;
    }
    gb_object **values = gb_rt_slot(src, (size_t)src_pos);
    gb_object **slots = gb_rt_slot(dst, (size_t)dst_pos);
    if (from == to || to == GB_ARRAY_OBJECT) {
        memmove(slots, values, (size_t)length * sizeof(*slots));
        return GB_SUCCESS;
    }
    // Different component types imply distinct arrays, so the visible prefix always grows forward.
    for (int32_t i = 0; i < length; ++i) {
        if (!assignable(to, values[i], accepts)) return GB_APPLICATION_EXCEPTION;
        slots[i] = values[i];
    }
    return GB_SUCCESS;
}
