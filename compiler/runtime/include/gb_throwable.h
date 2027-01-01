#ifndef GOLDBERRY_THROWABLE_H
#define GOLDBERRY_THROWABLE_H

#include "gb_runtime.h"

// Frames run from the current method to its callers. All strings are immutable,
// NUL-terminated UTF-8 literals owned by the program for its entire lifetime.
typedef struct gb_trace {
    const struct gb_trace *caller;
    const char *class_name;
    const char *method;
    const char *file;
    int32_t line;
} gb_trace;

enum { GB_THROWABLE_REFS = 2 };

// Copies the frame chain. The first int32_t in gb_rt_v1_data is the dispatch kind.
// Extra slots start at GB_THROWABLE_REFS. Extra scalar fields start at gb_rt_v1_fields.
// May collect. Returns NULL on exhaustion, including explicit OutOfMemoryError construction.
gb_object *gb_rt_v1_throwable(gb_heap *heap, const gb_frame *roots, int32_t kind, const char *class_name,
                              const gb_trace *trace, size_t extra_refs, size_t extra_bytes);
// Implicit failure. Returns the reserved OutOfMemoryError if the snapshot cannot be allocated.
gb_object *gb_rt_v1_failure(gb_heap *heap, const gb_frame *roots, int32_t kind, const char *class_name,
                           const gb_trace *trace);
void *gb_rt_v1_fields(gb_object *object);
// Concrete type of a generated throwable, or zero for null and non-throwable objects.
int32_t gb_rt_v1_kind(gb_object *object);
const char *gb_rt_v1_class_name(gb_object *object);
void gb_rt_v1_set_message(gb_object *object, const char *message);
const char *gb_rt_v1_message(gb_object *object);
void gb_rt_v1_set_cause(gb_object *object, gb_object *cause);
// Semantics of the protected four-argument Java Throwable constructor.
void gb_rt_v1_init_throwable(gb_object *object, const char *message, gb_object *cause,
                             int32_t enable_suppression, int32_t writable_trace);
// Throwable(Throwable) derives its message from the cause. May collect and protects both arguments.
int32_t gb_rt_v1_from_cause(gb_heap *heap, const gb_frame *roots, gb_object *object, gb_object *cause);
int32_t gb_rt_v1_init_cause(gb_object *object, gb_object *cause);
gb_object *gb_rt_v1_cause(gb_object *object);

// Returns the Java status. May collect and protects both arguments during growth.
int32_t gb_rt_v1_suppress(gb_heap *heap, const gb_frame *roots, gb_object *object, gb_object *other);
int32_t gb_rt_v1_suppressed_count(gb_object *object);
gb_object *gb_rt_v1_suppressed(gb_object *object, int32_t index);

int32_t gb_rt_v1_depth(gb_object *object);
const char *gb_rt_v1_class_at(gb_object *object, int32_t index);
const char *gb_rt_v1_method(gb_object *object, int32_t index);
const char *gb_rt_v1_file(gb_object *object, int32_t index);
int32_t gb_rt_v1_line(gb_object *object, int32_t index);

// Fresh arrays with a scalar int32_t length and one traced slot per element.
// Stack elements contain a gb_trace with no caller. May collect. NULL means exhaustion.
gb_object *gb_rt_v1_stack_array(gb_heap *heap, const gb_frame *roots, gb_object *object);
gb_object *gb_rt_v1_suppressed_array(gb_heap *heap, const gb_frame *roots, gb_object *object);

// The last uncaught throwable stays rooted until the next entry clears it with NULL.
void gb_rt_v1_pending(gb_heap *heap, gb_object *object);
gb_object *gb_rt_v1_last(gb_heap *heap);

// Java string lengths count UTF-16 code units. Embedded NUL uses modified UTF-8 C0 80.
int32_t gb_rt_v1_text_length(const char *text);
int32_t gb_rt_v1_text_equals(const char *left, const char *right);

#endif
