#include "gb_throwable.h"
#include "check.h"

#include <string.h>

static int32_t first(gb_heap *heap, void *argument) {
    (void)argument;
    int32_t result;
    CHECK(gb_managed_v1(heap, NULL, 0, 9, &result) == 0 && result == 9);
    CHECK(gb_managed_v1(heap, NULL, 3, 9, &result) == 0 && result == 10);
    CHECK(gb_managed_v1(heap, NULL, 4, 9, &result) == 0 && result == 12);
    CHECK(gb_managed_v1(heap, NULL, 5, 0, &result) == 0 && result == 5);
    CHECK(gb_managed_v1(heap, NULL, 7, 9, &result) == 0 && result == 16);
    CHECK(gb_managed_v1(heap, NULL, 8, 0, &result) == 0 && result == 10);
    CHECK(gb_managed_v1(heap, NULL, 9, 0, &result) == 0 && result == 99);
    CHECK(gb_managed_v1(heap, NULL, 10, 0, &result) == GB_INITIALIZER_ERROR);
    CHECK(!gb_rt_v1_message(gb_rt_v1_last(heap)) && gb_rt_v1_cause(gb_rt_v1_last(heap)));
    CHECK(gb_managed_v1(heap, NULL, 11, 0, &result) == 0 && result == 17);
    return 0;
}

static int32_t second(gb_heap *heap, void *argument) {
    (void)argument;
    int32_t result;
    gb_rt_v1_collect(heap, NULL);
    CHECK(gb_managed_v1(heap, NULL, 1, 0, &result) == 0 && result == 19);
    CHECK(gb_managed_v1(heap, NULL, 3, 9, &result) == 0 && result == 11);
    CHECK(gb_managed_v1(heap, NULL, 4, 9, &result) == 0 && result == 13);
    result = 123456;
    CHECK(gb_managed_v1(heap, NULL, 6, 0, &result) == GB_APPLICATION_EXCEPTION && result == 123456);
    gb_rt_v1_collect(heap, NULL);
    gb_object *error = gb_rt_v1_last(heap);
    CHECK(error && !strcmp(gb_rt_v1_class_name(error), "dev.goldberry.compiler.runtime.ThrowableDetails$Failure"));
    CHECK(!strcmp(gb_rt_v1_message(error), "invalid record"));
    CHECK(gb_rt_v1_depth(error) == 3);
    CHECK(!strcmp(gb_rt_v1_method(error, 0), "fail") && gb_rt_v1_line(error, 0) > 0);
    CHECK(!strcmp(gb_rt_v1_method(error, 1), "capture"));
    CHECK(!strcmp(gb_rt_v1_method(error, 2), "run"));
    CHECK(!strcmp(gb_rt_v1_message(gb_rt_v1_cause(error)), "invalid input"));
    CHECK(gb_rt_v1_suppressed_count(error) == 1);
    CHECK(!strcmp(gb_rt_v1_message(gb_rt_v1_suppressed(error, 0)), "cleanup failed"));
    CHECK(gb_managed_v1(heap, NULL, 1, 0, &result) == 0 && result == 19);
    CHECK(!gb_rt_v1_last(heap));
    return 0;
}

static int32_t session(gb_application *app, void *argument) {
    CHECK(gb_rt_v1_call(app, first, argument) == 0);
    return gb_rt_v1_call(app, second, argument);
}

int main(void) {
    CHECK(gb_rt_v1_application(session, NULL, 4096) == 0);
    CHECK(gb_rt_v1_application(session, NULL, 4096) == 0);
    return 0;
}
