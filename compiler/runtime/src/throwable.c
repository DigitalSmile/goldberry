#include "gb_throwable.h"
#include "heap.h"

#include <string.h>

_Static_assert(sizeof(gb_trace) == 40 && _Alignof(gb_trace) == 8, "64-bit trace frame");
_Static_assert(offsetof(gb_trace, caller) == 0 && offsetof(gb_trace, class_name) == 8
               && offsetof(gb_trace, method) == 16 && offsetof(gb_trace, file) == 24
               && offsetof(gb_trace, line) == 32, "trace frame offsets");

enum { CAUSE = 0, SUPPRESSED = 1 };

typedef struct {
    int32_t kind;
    int32_t depth;
    const char *class_name;
    const char *message;
    int32_t count;
    bool cause_initialized;
    bool suppression_disabled;
    bool trace_disabled;
    gb_trace stack[];
} throwable;

_Static_assert(sizeof(throwable) == 32 && _Alignof(throwable) == 8, "64-bit throwable fields");
_Static_assert(offsetof(throwable, kind) == 0 && offsetof(throwable, stack) == 32, "throwable offsets");

// The reserved OutOfMemoryError and legacy exceptions carry only a status word.
static throwable *details(gb_object *object) {
    return object && object->throwable ? gb_rt_v1_data(object) : NULL;
}

gb_object *gb_rt_v1_throwable(gb_heap *heap, const gb_frame *roots, int32_t kind, const char *class_name,
                              const gb_trace *trace, size_t extra_refs, size_t extra_bytes) {
    if (kind < GB_DIVIDE_BY_ZERO || !class_name || extra_refs > SIZE_MAX - GB_THROWABLE_REFS) return NULL;
    int32_t depth = 0;
    const gb_trace *slow = trace;
    for (const gb_trace *frame = trace; frame; frame = frame->caller) {
        if (depth == INT32_MAX || !frame->class_name || !frame->method) return NULL;
        if (++depth % 2 == 0) slow = slow->caller;
        if (frame->caller == slow) return NULL;
    }
    size_t header = sizeof(throwable) + (size_t)depth * sizeof(gb_trace);
    if (extra_bytes > SIZE_MAX - header) return NULL;
    gb_object *object = gb_rt_v1_alloc(heap, roots, GB_THROWABLE_REFS + extra_refs, header + extra_bytes);
    if (!object) return NULL;
    object->throwable = true;
    throwable *error = details(object);
    error->kind = kind;
    error->depth = depth;
    error->class_name = class_name;
    for (int32_t i = 0; i < depth; ++i, trace = trace->caller) {
        error->stack[i] = *trace;
        error->stack[i].caller = NULL;
    }
    return object;
}

gb_object *gb_rt_v1_failure(gb_heap *heap, const gb_frame *roots, int32_t kind, const char *class_name,
                           const gb_trace *trace) {
    gb_object *error = gb_rt_v1_throwable(heap, roots, kind, class_name, trace, 0, 0);
    if (kind == GB_DIVIDE_BY_ZERO) gb_rt_v1_set_message(error, "/ by zero");
    return error ? error : &heap->emergency;
}

void *gb_rt_v1_fields(gb_object *object) {
    throwable *error = details(object);
    return error ? error->stack + error->depth : NULL;
}

int32_t gb_rt_v1_kind(gb_object *object) {
    if (!object) return 0;
    if (!object->size) return object->emergency_status;
    throwable *error = details(object);
    return error ? error->kind : 0;
}

const char *gb_rt_v1_class_name(gb_object *object) {
    throwable *error = details(object);
    if (error) return error->class_name;
    if (!object || (object->size && object->size != sizeof(gb_object) + sizeof(int32_t))) return NULL;
    switch (*(int32_t *)gb_rt_v1_data(object)) {
        case GB_DIVIDE_BY_ZERO: return "java.lang.ArithmeticException";
        case GB_ARRAY_BOUNDS: return "java.lang.ArrayIndexOutOfBoundsException";
        case GB_NEGATIVE_LENGTH: return "java.lang.NegativeArraySizeException";
        case GB_ALLOCATION_FAILED: return "java.lang.OutOfMemoryError";
        case GB_NULL_REFERENCE: return "java.lang.NullPointerException";
        case GB_INITIALIZER_ERROR: return "java.lang.ExceptionInInitializerError";
        case GB_NO_CLASS_DEF_FOUND: return "java.lang.NoClassDefFoundError";
        default: return NULL;
    }
}

void gb_rt_v1_set_message(gb_object *object, const char *message) {
    throwable *error = details(object);
    if (error) error->message = message;
}

const char *gb_rt_v1_message(gb_object *object) {
    throwable *error = details(object);
    return error ? error->message : NULL;
}

void gb_rt_v1_set_cause(gb_object *object, gb_object *cause) {
    throwable *error = details(object);
    if (!error) return;
    *gb_rt_v1_slot(object, CAUSE) = cause;
    error->cause_initialized = true;
}

void gb_rt_v1_init_throwable(gb_object *object, const char *message, gb_object *cause,
                             int32_t enable_suppression, int32_t writable_trace) {
    throwable *error = details(object);
    if (!error) return;
    gb_rt_v1_set_message(object, message);
    gb_rt_v1_set_cause(object, cause);
    error->suppression_disabled = !enable_suppression;
    error->trace_disabled = !writable_trace;
}

// shortcut: keep equal composed messages together for the application lifetime, retire this pool with managed strings.
static const char *compose(gb_heap *heap, const gb_frame *roots, const char *name, const char *message) {
    size_t prefix = strlen(name);
    for (gb_object *item = heap->messages; item; item = *gb_rt_v1_slot(item, 0)) {
        const char *text = gb_rt_v1_data(item);
        if (!strncmp(text, name, prefix) && !strncmp(text + prefix, ": ", 2)
                && !strcmp(text + prefix + 2, message)) return text;
    }
    size_t length = strlen(message);
    if (prefix > PTRDIFF_MAX - 3 || length > PTRDIFF_MAX - 3 - prefix) return NULL;
    gb_object *item = gb_rt_v1_alloc(heap, roots, 1, prefix + 2 + length + 1);
    if (!item) return NULL;
    char *text = gb_rt_v1_data(item);
    memcpy(text, name, prefix);
    memcpy(text + prefix, ": ", 2);
    memcpy(text + prefix + 2, message, length + 1);
    *gb_rt_v1_slot(item, 0) = heap->messages;
    heap->messages = item;
    return text;
}

int32_t gb_rt_v1_from_cause(gb_heap *heap, const gb_frame *roots, gb_object *object, gb_object *cause) {
    if (!details(object)) return GB_ALLOCATION_FAILED;
    const char *text = gb_rt_v1_class_name(cause);
    const char *message = gb_rt_v1_message(cause);
    if (message) {
        gb_object *live[] = {object, cause};
        const gb_frame frame = {roots, live, 2};
        text = compose(heap, &frame, text, message);
        if (!text) return GB_ALLOCATION_FAILED;
    }
    gb_rt_v1_set_message(object, text);
    gb_rt_v1_set_cause(object, cause);
    return GB_SUCCESS;
}

int32_t gb_rt_v1_init_cause(gb_object *object, gb_object *cause) {
    if (!object) return GB_NULL_REFERENCE;
    throwable *error = details(object);
    if (!error || error->cause_initialized) return GB_ILLEGAL_STATE;
    if (cause == object) return GB_ILLEGAL_ARGUMENT;
    gb_rt_v1_set_cause(object, cause);
    return GB_SUCCESS;
}

gb_object *gb_rt_v1_cause(gb_object *object) {
    return details(object) ? *gb_rt_v1_slot(object, CAUSE) : NULL;
}

int32_t gb_rt_v1_suppress(gb_heap *heap, const gb_frame *roots, gb_object *object, gb_object *other) {
    if (!object || !other) return GB_NULL_REFERENCE;
    if (object == other) return GB_ILLEGAL_ARGUMENT;
    throwable *error = details(object);
    if (!error || error->suppression_disabled) return GB_SUCCESS;
    if (error->count == INT32_MAX) return GB_ALLOCATION_FAILED;
    gb_object **list = gb_rt_v1_slot(object, SUPPRESSED);
    size_t count = (size_t)error->count;
    if (!*list || count == (*list)->references) {
        gb_object *live[] = {object, other};
        const gb_frame frame = {roots, live, 2};
        gb_object *larger = gb_rt_v1_alloc(heap, &frame, count ? count * 2 : 1, 0);
        if (!larger) return GB_ALLOCATION_FAILED;
        if (count) memcpy(gb_rt_v1_slot(larger, 0), gb_rt_v1_slot(*list, 0), count * sizeof(gb_object *));
        *list = larger;
    }
    *gb_rt_v1_slot(*list, count) = other;
    ++error->count;
    return GB_SUCCESS;
}

int32_t gb_rt_v1_suppressed_count(gb_object *object) {
    throwable *error = details(object);
    return error ? error->count : 0;
}

gb_object *gb_rt_v1_suppressed(gb_object *object, int32_t index) {
    if (index < 0 || index >= gb_rt_v1_suppressed_count(object)) return NULL;
    return *gb_rt_v1_slot(*gb_rt_v1_slot(object, SUPPRESSED), (size_t)index);
}

int32_t gb_rt_v1_depth(gb_object *object) {
    throwable *error = details(object);
    return error && !error->trace_disabled ? error->depth : 0;
}

static const gb_trace *at(gb_object *object, int32_t index) {
    throwable *error = details(object);
    return error && index >= 0 && index < error->depth ? &error->stack[index] : NULL;
}

const char *gb_rt_v1_class_at(gb_object *object, int32_t index) {
    const gb_trace *frame = at(object, index);
    return frame ? frame->class_name : NULL;
}

const char *gb_rt_v1_method(gb_object *object, int32_t index) {
    const gb_trace *frame = at(object, index);
    return frame ? frame->method : NULL;
}

const char *gb_rt_v1_file(gb_object *object, int32_t index) {
    const gb_trace *frame = at(object, index);
    return frame ? frame->file : NULL;
}

int32_t gb_rt_v1_line(gb_object *object, int32_t index) {
    const gb_trace *frame = at(object, index);
    return frame ? frame->line : -1;
}

gb_object *gb_rt_v1_stack_array(gb_heap *heap, const gb_frame *roots, gb_object *object) {
    int32_t depth = gb_rt_v1_depth(object);
    gb_object *live[] = {object, NULL};
    const gb_frame frame = {roots, live, 2};
    live[1] = gb_rt_v1_alloc(heap, &frame, (size_t)depth, sizeof(depth));
    if (!live[1]) return NULL;
    *(int32_t *)gb_rt_v1_data(live[1]) = depth;
    for (int32_t i = 0; i < depth; ++i) {
        gb_object *element = gb_rt_v1_alloc(heap, &frame, 0, sizeof(gb_trace));
        if (!element) return NULL;
        *(gb_trace *)gb_rt_v1_data(element) = *at(object, i);
        *gb_rt_v1_slot(live[1], (size_t)i) = element;
    }
    return live[1];
}

gb_object *gb_rt_v1_suppressed_array(gb_heap *heap, const gb_frame *roots, gb_object *object) {
    int32_t count = gb_rt_v1_suppressed_count(object);
    const gb_frame frame = {roots, &object, 1};
    gb_object *array = gb_rt_v1_alloc(heap, &frame, (size_t)count, sizeof(count));
    if (!array) return NULL;
    *(int32_t *)gb_rt_v1_data(array) = count;
    if (count) memcpy(gb_rt_v1_slot(array, 0), gb_rt_v1_slot(*gb_rt_v1_slot(object, SUPPRESSED), 0),
                      (size_t)count * sizeof(gb_object *));
    return array;
}

void gb_rt_v1_pending(gb_heap *heap, gb_object *object) {
    heap->last = object;
}

gb_object *gb_rt_v1_last(gb_heap *heap) {
    return heap->last;
}

int32_t gb_rt_v1_text_length(const char *text) {
    if (!text) return -1;
    size_t units = 0;
    for (const unsigned char *p = (const unsigned char *)text; *p; ++p) {
        if ((*p & 0xc0) != 0x80) units += *p >= 0xf0 ? 2 : 1;
    }
    return units <= INT32_MAX ? (int32_t)units : -1;
}

int32_t gb_rt_v1_text_equals(const char *left, const char *right) {
    return left && right && strcmp(left, right) == 0;
}
