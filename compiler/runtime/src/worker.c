#include "heap.h"

#include <assert.h>
#include <stdatomic.h>
#include <rpmalloc.h>
#include <uv.h>

typedef struct {
    gb_entry entry;
    void *argument;
    gb_heap heap;
    int32_t status;
    uv_sem_t finished;
} launch;

static void worker(void *data) {
    launch *job = data;
    rpmalloc_thread_initialize();
    // This leaf lives outside the allocation list. It never needs marking or sweeping.
    job->heap.emergency = (gb_object){.marked = true, .emergency_status = GB_ALLOCATION_FAILED};
    job->status = job->entry(&job->heap, job->argument);
    job->heap.state = NULL;
    gb_rt_v1_collect(&job->heap, NULL);
    assert(!job->heap.objects && !job->heap.used);
    rpmalloc_thread_finalize();
    uv_sem_post(&job->finished);
}

int32_t gb_rt_v1_run(gb_entry entry, void *argument, size_t heap_bytes) {
    static atomic_flag active = ATOMIC_FLAG_INIT;
    if (!entry) return UV_EINVAL;
    if (atomic_flag_test_and_set(&active)) return UV_EBUSY;

    launch job = {.entry = entry, .argument = argument, .heap.limit = heap_bytes};
    rpmalloc_config_t config = {.unmap_on_finalize = 1};
    int32_t status = UV_ENOMEM;
    if (rpmalloc_initialize_config(NULL, &config) == 0) {
        status = uv_sem_init(&job.finished, 0);
        if (status == 0) {
            uv_thread_t thread;
            status = uv_thread_create(&thread, worker, &job);
            if (status == 0) {
                // Even if join fails, the worker must have released the stack-owned job.
                uv_sem_wait(&job.finished);
                status = uv_thread_join(&thread);
                if (status == 0) status = job.status;
            }
            uv_sem_destroy(&job.finished);
        }
        rpmalloc_finalize();
    }
    atomic_flag_clear(&active);
    return status;
}
