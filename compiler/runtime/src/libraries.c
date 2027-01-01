#include "gb_foreign.h"
#include "heap.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <uv.h>

typedef struct symbol {
    struct symbol *next;
    void *address;
    char name[];
} symbol;

typedef struct gb_library {
    struct gb_library *next;
    uv_lib_t handle;
    enum { LIB_PENDING, LIB_OPEN, LIB_FAILED } state;
    symbol *symbols;
    const char *path;
    char name[];
} library;

typedef struct gb_scope {
    struct gb_scope *next;
    void *token;
    library *libraries;
} scope;

static bool active(gb_heap *heap) {
    return heap && heap == gb_current_heap && heap->abi == GB_RT_ABI_VERSION;
}

static library *find(library *list, const char *name) {
    for (; list; list = list->next) if (!strcmp(list->name, name)) return list;
    return NULL;
}

static library *add(library **list, const char *name, const char *path) {
    size_t n = strlen(name) + 1, p = path ? strlen(path) + 1 : 0;
    if (n > SIZE_MAX - sizeof(library) || p > SIZE_MAX - sizeof(library) - n) return NULL;
    library *lib = calloc(1, sizeof(*lib) + n + p);
    if (!lib) return NULL;
    memcpy(lib->name, name, n);
    lib->path = path ? memcpy(lib->name + n, path, p) : lib->name;
    lib->next = *list;
    *list = lib;
    return lib;
}

int32_t gb_rt_library(gb_application *application, const char *name, const char *path) {
    if (!application || !name || !*name || !path || !*path) return UV_EINVAL;
    if (atomic_flag_test_and_set(&application->busy)) return UV_EBUSY;
    library **list = &application->heap.libraries;
    int32_t status = GB_SUCCESS;
    if (application->started) status = UV_EBUSY;
    else if (find(*list, name)) status = UV_EEXIST;
    else if (!add(list, name, path)) status = UV_ENOMEM;
    atomic_flag_clear(&application->busy);
    return status;
}

static library *load(gb_heap *heap, library **list, const char *name) {
    if (!name || !*name) {
        snprintf(heap->lookup_error, sizeof(heap->lookup_error), "Missing library name");
        return NULL;
    }
    library *lib = find(*list, name);
    if (!lib) {
        library *mapping = list == &heap->libraries ? NULL : find(heap->libraries, name);
        lib = add(list, name, mapping ? mapping->path : NULL);
        if (!lib) {
            snprintf(heap->lookup_error, sizeof(heap->lookup_error), "Out of memory opening %s", name);
            return NULL;
        }
    }
    if (lib->state == LIB_PENDING)
        lib->state = uv_dlopen(lib->path, &lib->handle) == 0 ? LIB_OPEN : LIB_FAILED;
    return lib;
}

static void *lookup(gb_heap *heap, library **list, const char *name, const char *target) {
    if (!target || !*target) {
        snprintf(heap->lookup_error, sizeof(heap->lookup_error), "Missing symbol name");
        return NULL;
    }
    library *lib = load(heap, list, name);
    if (!lib) return NULL;
    symbol *entry = lib->symbols;
    while (entry && strcmp(entry->name, target)) entry = entry->next;
    if (!entry) {
        size_t bytes = strlen(target) + 1;
        if (bytes > SIZE_MAX - sizeof(*entry)) goto exhausted;
        entry = calloc(1, sizeof(*entry) + bytes);
        if (!entry) goto exhausted;
        memcpy(entry->name, target, bytes);
        if (lib->state == LIB_OPEN && uv_dlsym(&lib->handle, target, &entry->address)) entry->address = NULL;
        entry->next = lib->symbols;
        lib->symbols = entry;
        ++heap->lookups;
    }
    if (entry->address) heap->lookup_error[0] = '\0';
    else snprintf(heap->lookup_error, sizeof(heap->lookup_error), "%s in %s (%s): %s",
                  target, name, lib->path, lib->state == LIB_OPEN ? "symbol not found" : uv_dlerror(&lib->handle));
    return entry->address;

exhausted:
    snprintf(heap->lookup_error, sizeof(heap->lookup_error), "Out of memory resolving %s in %s", target, name);
    return NULL;
}

void *gb_rt_lookup(gb_heap *heap, const char *name, const char *target) {
    return active(heap) ? lookup(heap, &heap->libraries, name, target) : NULL;
}

const char *gb_rt_lookup_error(gb_heap *heap) {
    return active(heap) && heap->lookup_error[0] ? heap->lookup_error : NULL;
}

size_t gb_rt_lookup_count(gb_heap *heap) {
    return active(heap) ? heap->lookups : 0;
}

void *gb_rt_open_scope(gb_heap *heap) {
    // One active worker. Never recycle a token, even across application lifetimes.
    static uintptr_t serial;
    if (!active(heap) || serial == UINTPTR_MAX) return NULL;
    scope *owner = calloc(1, sizeof(*owner));
    if (!owner) return NULL;
    owner->token = (void *)++serial;
    owner->next = heap->scopes;
    heap->scopes = owner;
    return owner->token;
}

static scope **locate(gb_heap *heap, void *token) {
    scope **link = &heap->scopes;
    while (*link && (*link)->token != token) link = &(*link)->next;
    return link;
}

static library **confined(gb_heap *heap, void *token) {
    scope *owner = *locate(heap, token);
    if (owner) return &owner->libraries;
    snprintf(heap->lookup_error, sizeof(heap->lookup_error), "Invalid or closed library scope");
    return NULL;
}

int32_t gb_rt_open_library(gb_heap *heap, void *token, const char *name) {
    if (!active(heap)) return UV_EINVAL;
    library **list = token ? confined(heap, token) : &heap->libraries;
    if (!list) return UV_EINVAL;
    library *lib = load(heap, list, name);
    if (!lib) return name && *name ? UV_ENOMEM : UV_EINVAL;
    if (lib->state == LIB_FAILED) {
        snprintf(heap->lookup_error, sizeof(heap->lookup_error), "Cannot open %s (%s): %s",
                 name, lib->path, uv_dlerror(&lib->handle));
        return UV_ENOENT;
    }
    heap->lookup_error[0] = '\0';
    return GB_SUCCESS;
}

void *gb_rt_scope_lookup(gb_heap *heap, void *token, const char *name, const char *target) {
    if (!active(heap)) return NULL;
    library **list = confined(heap, token);
    return list ? lookup(heap, list, name, target) : NULL;
}

static void release(library *lib) {
    while (lib) {
        library *next = lib->next;
        while (lib->symbols) {
            symbol *entry = lib->symbols;
            lib->symbols = entry->next;
            free(entry);
        }
        // libuv also owns an error message after a failed open.
        if (lib->state != LIB_PENDING) uv_dlclose(&lib->handle);
        free(lib);
        lib = next;
    }
}

static void close_scope(scope **link) {
    scope *owner = *link;
    *link = owner->next;
    release(owner->libraries);
    free(owner);
}

int32_t gb_rt_close_scope(gb_heap *heap, void *token) {
    if (!active(heap)) return UV_EINVAL;
    scope **link = locate(heap, token);
    if (!*link) return UV_EINVAL;
    close_scope(link);
    return GB_SUCCESS;
}

void gb_close_scopes(gb_heap *heap) {
    while (heap->scopes) close_scope(&heap->scopes);
    heap->lookup_error[0] = '\0';
}

void gb_close_libraries(gb_heap *heap) {
    release(heap->libraries);
    heap->libraries = NULL;
}
