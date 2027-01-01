# Native runtime kernel

This opt-in C17 library starts one worker with [libuv](https://docs.libuv.org/en/v1.x/threading.html)
and manages a private heap using [rpmalloc](https://github.com/mjansson/rpmalloc).
It builds outside the Java compiler JAR. A scalar `kernel.o` can still
link directly into another program.

## Build and run

Use JDK 25 and LLVM 21 to [emit the Score example](../README.md#compile-a-kernel).
Keep the same shell so `$work/out/kernel.o` points to the object.
Put Zig 0.15.2, CMake 3.28 or newer and Ninja on `PATH`. Run from the
repository root on Linux x64.

```bash
cmake -S compiler/runtime -B "$work/native" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release -DKERNEL_OBJECT="$work/out/kernel.o"
cmake --build "$work/native" --parallel 2
ctest --test-dir "$work/native" --output-on-failure
"$work/native/gb_run" 5 7
```

Expect `162`. CMake uses `zig cc -std=c17` for the runtime. With no
`KERNEL_OBJECT` it builds the static library and tests alone. Match the
object's architecture, OS and C ABI to the linker target. The build stages
the dependency notices under `notices/` beside the executable.

The first configure fetches SHA-256-pinned source archives for
[rpmalloc 2.0.1](https://github.com/mjansson/rpmalloc/tree/2.0.1)
and [libuv 1.53.0](https://github.com/libuv/libuv/releases/tag/v1.53.0).
For offline builds pass `-DRPMALLOC_URL=/absolute/path/rpmalloc.tar.gz`
and `-DLIBUV_URL=/absolute/path/libuv.tar.gz` using the same archives as
[the build](CMakeLists.txt). The hashes still apply.

Run `bash compiler/runtime/test/link.sh` with a populated Gradle cache
and `JAVA_HOME` and `LLVM_LIBRARY` set. The script accepts the same archive
options. It compiles the Java test fixture through WALA, links it with
the runtime and checks output, arithmetic failure and invalid arguments.

## Embedding contract

Link the CMake target `gb_runtime` to include its static dependencies.
Use [gb_runtime.h](include/gb_runtime.h) from a trusted native caller.
`gb_rt_v1_run` owns rpmalloc for the duration of a synchronous launch.
Do not share that allocator instance with another user. Standard libc
allocation remains unchanged. The caller waits for the worker and keeps
its argument alive through return. Overlapping and nested launches fail.

The heap budget counts requested object bytes, reference slots and
headers. It excludes allocator bookkeeping. Each object has zeroed slots
followed by scalar data. Keep references only in the slots and in the
explicit `gb_frame` chain supplied at allocation or collection. Every
slot must contain null or a live object from the same heap. Native locals
and scalar data are invisible to the collector. Use the requested data
length when accessing the payload. All pointers expire when their object
is reclaimed or the worker exits.

The collector runs on allocation pressure and explicit requests. It
marks live objects without moving them, frees unreachable cycles and
returns the number of objects freed. Allocation returns null on invalid
size or exhaustion. The CLI supplies a zero-byte heap to the current
scalar entry. Managed Java allocation and Java thread semantics are
[planned](../../docs/compiler-runtime-plan.md).

[Verification](../../docs/verification.md#native-runtime-kernel)
