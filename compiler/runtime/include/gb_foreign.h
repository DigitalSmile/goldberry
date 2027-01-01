#ifndef GOLDBERRY_FOREIGN_H
#define GOLDBERRY_FOREIGN_H

#include "gb_runtime.h"

// Before the first worker, register a trusted native library path for a literal
// name. Both strings are copied. Unmapped names go directly to the platform loader.
// Returns GB_SUCCESS or a negative host error for invalid, duplicate or late mappings.
int32_t gb_rt_library(gb_application *application, const char *name, const char *path);

// Only the active worker may use these services. Names are nonempty NUL-terminated
// strings. Opening a library or resolving a symbol may block, but never collects.
// Open now, without resolving a symbol. NULL scope means application lifetime.
// Both success (zero) and loader failure (negative) are cached for that lifetime.
int32_t gb_rt_open_library(gb_heap *heap, void *scope, const char *name);

// Lookup opens the library on demand. NULL means unavailable.
// Use an address only with its exact native signature and within the owner's lifetime.
// Application lookups share one cache across workers until application shutdown.
void *gb_rt_lookup(gb_heap *heap, const char *library, const char *symbol);

// Confined scope tokens are opaque. Close on the creating worker after the final
// call. Close invalidates all borrowed addresses and returns a negative host error
// for foreign or expired tokens. Worker exit also closes any remaining scopes.
void *gb_rt_open_scope(gb_heap *heap);
void *gb_rt_scope_lookup(gb_heap *heap, void *scope, const char *library, const char *symbol);
int32_t gb_rt_close_scope(gb_heap *heap, void *scope);

// Borrowed diagnostic until the next library open, lookup or worker exit. NULL after success.
const char *gb_rt_lookup_error(gb_heap *heap);
// Counts distinct attempted library/symbol pairs per lifetime, including misses,
// summed across the application cache and all confined scopes.
size_t gb_rt_lookup_count(gb_heap *heap);

#endif
