#include "gb_foreign.h"
#include "check.h"

#include <string.h>
#include <uv.h>

typedef struct {
    const char *path;
    gb_heap *heap;
    void *token;
    void *address;
    int denied;
} test;

static int next(void *address, int expected) {
    int (*call)(void) = (int (*)(void))address;
#if defined(__linux__) && !defined(__GLIBC__)
    // musl retains the DSO and its globals even after the final dlclose.
    static int previous;
    expected = ++previous;
#endif
    return call && call() == expected;
}

static void foreign(void *argument) {
    test *t = argument;
    t->denied = !gb_rt_open_scope(t->heap)
            && gb_rt_open_library(t->heap, NULL, "fixture") < 0
            && gb_rt_open_library(t->heap, t->token, "fixture") < 0
            && !gb_rt_scope_lookup(t->heap, t->token, "fixture", "gb_fixture_next")
            && !gb_rt_lookup(t->heap, "fixture", "gb_fixture_next")
            && gb_rt_close_scope(t->heap, t->token) < 0;
}

static int32_t confined(gb_heap *heap, void *argument) {
    test *t = argument;
    CHECK(!gb_rt_lookup_count(heap) && !gb_rt_lookup_error(heap));
    CHECK(!gb_rt_lookup(heap, NULL, "name") && !gb_rt_lookup(heap, "fixture", ""));
    void *scope = gb_rt_open_scope(heap);
    CHECK(scope && scope != t->token);
    CHECK(!gb_rt_scope_lookup(heap, t->token, "fixture", "gb_fixture_next"));
    t->token = scope;
    t->heap = heap;
    uv_thread_t thread;
    CHECK(uv_thread_create(&thread, foreign, t) == 0);
    CHECK(uv_thread_join(&thread) == 0 && t->denied);

    CHECK(gb_rt_open_library(heap, scope, "gb_absent_fixture") < 0);
    CHECK(gb_rt_lookup_error(heap) && strstr(gb_rt_lookup_error(heap), "gb_absent_fixture"));
    CHECK(gb_rt_open_library(heap, scope, "fixture") == 0 && !gb_rt_lookup_error(heap));
    CHECK(gb_rt_open_library(heap, scope, "fixture") == 0 && !gb_rt_lookup_count(heap));
    CHECK(!gb_rt_scope_lookup(heap, scope, "fixture", "missing"));
    CHECK(!gb_rt_scope_lookup(heap, scope, "fixture", "missing"));
    CHECK(gb_rt_lookup_count(heap) == 1);
    void *address = gb_rt_scope_lookup(heap, scope, "fixture", "gb_fixture_next");
    CHECK(next(address, 1) && !gb_rt_lookup_error(heap));
    CHECK(gb_rt_scope_lookup(heap, scope, "fixture", "gb_fixture_next") == address);
    CHECK(gb_rt_lookup_count(heap) == 2);
    CHECK(gb_rt_close_scope(heap, scope) == 0);
    CHECK(gb_rt_close_scope(heap, scope) < 0);
    CHECK(gb_rt_open_library(heap, scope, "fixture") < 0);
    t->token = gb_rt_open_scope(heap);
    CHECK(t->token && t->token != scope);
    CHECK(!gb_rt_scope_lookup(heap, scope, "fixture", "gb_fixture_next"));
    CHECK(next(gb_rt_scope_lookup(heap, t->token, "fixture", "gb_fixture_next"), 1));
    // Leave the second scope open for worker cleanup.
    return 0;
}

static int32_t shared(gb_heap *heap, void *argument) {
    test *t = argument;
    CHECK(gb_rt_lookup_count(heap) == 3);
    CHECK(!gb_rt_scope_lookup(heap, t->token, "fixture", "gb_fixture_next"));
    CHECK(gb_rt_close_scope(heap, t->token) < 0);
    CHECK(gb_rt_open_library(heap, NULL, "") < 0);
    CHECK(gb_rt_open_library(heap, NULL, "gb_absent_fixture") < 0);
    CHECK(gb_rt_open_library(heap, NULL, "gb_absent_fixture") < 0);
    CHECK(gb_rt_lookup_count(heap) == 3);
    CHECK(!gb_rt_lookup(heap, "gb_absent_fixture", "missing"));
    CHECK(!gb_rt_lookup(heap, "gb_absent_fixture", "missing"));
    const char *error = gb_rt_lookup_error(heap);
    CHECK(error && strstr(error, "gb_absent_fixture") && strstr(error, "missing"));
    CHECK(gb_rt_open_library(heap, NULL, "fixture") == 0 && !gb_rt_lookup_error(heap));
    char symbol[] = "gb_fixture_next";
    t->address = gb_rt_lookup(heap, "fixture", symbol);
    symbol[0] = '\0';
    CHECK(next(t->address, 1) && !gb_rt_lookup_error(heap));
    CHECK(!gb_rt_lookup(heap, "fixture", "missing"));
    CHECK(next(gb_rt_lookup(heap, t->path, "gb_fixture_next"), 2));
    CHECK(gb_rt_lookup_count(heap) == 7);
    return 0;
}

static int32_t reuse(gb_heap *heap, void *argument) {
    test *t = argument;
    CHECK(gb_rt_open_library(heap, NULL, "gb_absent_fixture") < 0);
    CHECK(gb_rt_open_library(heap, NULL, "fixture") == 0);
    CHECK(!gb_rt_lookup(heap, "fixture", "missing"));
    const char *error = gb_rt_lookup_error(heap);
    CHECK(error && strstr(error, "fixture") && strstr(error, "missing"));
    CHECK(gb_rt_lookup(heap, "fixture", "gb_fixture_next") == t->address);
    CHECK(next(t->address, 3) && gb_rt_lookup_count(heap) == 7);
    return 0;
}

static int32_t session(gb_application *application, void *argument) {
    test *t = argument;
    char name[] = "fixture";
    CHECK(gb_rt_library(application, name, "") < 0);
    CHECK(gb_rt_library(application, name, t->path) == 0);
    CHECK(gb_rt_library(application, name, t->path) < 0);
    name[0] = '\0';
    CHECK(gb_rt_call(application, confined, t) == 0);
    CHECK(gb_rt_library(application, "late", t->path) < 0);
    CHECK(gb_rt_call(application, shared, t) == 0);
    return gb_rt_call(application, reuse, t);
}

int main(int argc, char **argv) {
    CHECK(argc == 2);
    test t = {.path = argv[1]};
    CHECK(gb_rt_application(session, &t, 0) == 0);
    CHECK(gb_rt_application(session, &t, 0) == 0);
    return 0;
}
