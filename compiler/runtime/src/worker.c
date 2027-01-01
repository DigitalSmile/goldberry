#include "heap.h"

#include <assert.h>
#include <rpmalloc.h>
#include <uv.h>

_Thread_local gb_heap *gb_current_heap;

static void report(gb_heap *heap, const gb_frame *roots, int32_t kind, const char *name, const gb_trace *trace) {
    heap->last = kind ? gb_rt_throwable(heap, roots, kind, name, trace, 0, 0) : NULL;
    if (kind == GB_DIVIDE_BY_ZERO) gb_rt_set_message(heap->last, "/ by zero");
}

typedef struct {
    gb_entry entry;
    void *argument;
    gb_heap *heap;
    int32_t status;
    uv_sem_t finished;
} launch;

static void worker(void *data) {
    launch *job = data;
    rpmalloc_thread_initialize();
    gb_current_heap = job->heap;
    job->status = job->entry(job->heap, job->argument);
    gb_current_heap = NULL;
    gb_close_scopes(job->heap);
    gb_rt_collect(job->heap, NULL);
    rpmalloc_thread_finalize();
    uv_sem_post(&job->finished);
}

static int32_t start(gb_application *application, void *data) {
    launch *job = data;
    if (atomic_flag_test_and_set(&application->busy)) return UV_EBUSY;
    job->heap = &application->heap;
    int32_t status = uv_sem_init(&job->finished, 0);
    if (status == 0) {
        uv_thread_t thread;
        status = uv_thread_create(&thread, worker, job);
        if (status == 0) {
            application->started = true;
            // Even if join fails, the worker must have released the stack-owned job.
            uv_sem_wait(&job->finished);
            status = uv_thread_join(&thread);
            if (status == 0) status = job->status;
        }
        uv_sem_destroy(&job->finished);
    }
    atomic_flag_clear(&application->busy);
    return status;
}

int32_t gb_rt_call(gb_application *application, gb_entry entry, void *argument) {
    if (!application || !entry) return UV_EINVAL;
    launch job = {.entry = entry, .argument = argument};
    return start(application, &job);
}

int32_t gb_rt_run(gb_entry entry, void *argument, size_t heap_bytes) {
    if (!entry) return UV_EINVAL;
    launch job = {.entry = entry, .argument = argument};
    return gb_rt_application(start, &job, heap_bytes);
}

int32_t gb_rt_application(gb_main main, void *argument, size_t heap_bytes) {
    static atomic_flag active = ATOMIC_FLAG_INIT;
    if (!main) return UV_EINVAL;
    if (atomic_flag_test_and_set(&active)) return UV_EBUSY;

    rpmalloc_config_t config = {.unmap_on_finalize = 1};
    int32_t status = UV_ENOMEM;
    if (rpmalloc_initialize_config(NULL, &config) == 0) {
        gb_application application = {
            .heap = {.abi = GB_RT_ABI_VERSION, .report = report, .limit = heap_bytes},
            .busy = ATOMIC_FLAG_INIT
        };
        // This leaf lives outside the allocation list. It never needs marking or sweeping.
        application.heap.emergency = (gb_object){.marked = true, .emergency_status = GB_ALLOCATION_FAILED};
        status = main(&application, argument);
        application.heap.state = NULL;
        application.heap.last = NULL;
        application.heap.messages = NULL;
        gb_rt_collect(&application.heap, NULL);
        assert(!application.heap.objects && !application.heap.used);
        gb_close_libraries(&application.heap);
        rpmalloc_finalize();
    }
    atomic_flag_clear(&active);
    return status;
}
