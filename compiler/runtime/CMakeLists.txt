cmake_minimum_required(VERSION 3.28)
find_program(ZIG zig REQUIRED)
set(CMAKE_C_COMPILER "${ZIG}" cc)
project(goldberry_runtime LANGUAGES C)

# The host archiver can write the wrong library format when cross-compiling.
set(CMAKE_C_ARCHIVE_CREATE "\"${ZIG}\" ar qc <TARGET> <LINK_FLAGS> <OBJECTS>")
set(CMAKE_C_ARCHIVE_APPEND "\"${ZIG}\" ar q <TARGET> <LINK_FLAGS> <OBJECTS>")
set(CMAKE_C_ARCHIVE_FINISH "\"${ZIG}\" ranlib <TARGET>")
set(CMAKE_C_STANDARD 17)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_C_EXTENSIONS OFF)
include(CTest)
include(FetchContent)

set(RPMALLOC_URL "https://codeload.github.com/mjansson/rpmalloc/tar.gz/refs/tags/2.0.1"
    CACHE STRING "Source archive or local file for rpmalloc")
set(LIBUV_URL "https://codeload.github.com/libuv/libuv/tar.gz/refs/tags/v1.53.0"
    CACHE STRING "Source archive or local file for libuv")
FetchContent_Declare(rpmalloc URL "${RPMALLOC_URL}"
    URL_HASH SHA256=7e91cac119f34a4c49f74c9c6eef305601871f470f65c76dd31f0c5c49db7360)
FetchContent_Declare(libuv URL "${LIBUV_URL}"
    URL_HASH SHA256=279f3f67a24bb9921fe999ca6cd5e332fade8d515873ef9ba054b70e70a31d9e
    EXCLUDE_FROM_ALL)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
set(LIBUV_BUILD_SHARED OFF)
set(ENABLE_CLANG_TIDY OFF)
FetchContent_MakeAvailable(rpmalloc libuv)

file(COPY "${rpmalloc_SOURCE_DIR}/LICENSE" DESTINATION "${CMAKE_CURRENT_BINARY_DIR}/notices/rpmalloc")
file(COPY "${libuv_SOURCE_DIR}/LICENSE" "${libuv_SOURCE_DIR}/LICENSE-extra"
    "${libuv_SOURCE_DIR}/include/uv/tree.h" "${libuv_SOURCE_DIR}/src/inet.c"
    DESTINATION "${CMAKE_CURRENT_BINARY_DIR}/notices/libuv")

add_library(rpmalloc STATIC "${rpmalloc_SOURCE_DIR}/rpmalloc/rpmalloc.c")
target_include_directories(rpmalloc PUBLIC "${rpmalloc_SOURCE_DIR}/rpmalloc")
target_compile_definitions(rpmalloc PRIVATE ENABLE_OVERRIDE=0 ENABLE_VALIDATE_ARGS=1 _GNU_SOURCE)
if(WIN32)
    target_compile_options(rpmalloc PRIVATE -include intsafe.h)
    # Zig's MinGW import library for WaitOnAddress and WakeByAddressSingle.
    get_target_property(uv_imports uv_a INTERFACE_LINK_LIBRARIES)
    list(TRANSFORM uv_imports REPLACE "^synchronization$" "api-ms-win-core-synch-l1-2-0")
    set_property(TARGET uv_a PROPERTY INTERFACE_LINK_LIBRARIES "${uv_imports}")
elseif(APPLE)
    # Zig ships both VM flags used by rpmalloc in vm_statistics.h.
    file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/compat/mach/mach_vm.h" "#include <mach/vm_statistics.h>\n")
    target_include_directories(rpmalloc PRIVATE "${CMAKE_CURRENT_BINARY_DIR}/compat")
endif()

add_library(gb_runtime STATIC src/arrays.c src/heap.c src/throwable.c src/worker.c)
target_include_directories(gb_runtime PUBLIC include)
target_compile_definitions(gb_runtime PRIVATE _POSIX_C_SOURCE=200809L)
target_link_libraries(gb_runtime PRIVATE rpmalloc uv_a)
if(NOT WIN32)
    target_link_libraries(gb_runtime PRIVATE m)
endif()
target_compile_options(gb_runtime PRIVATE -Wall -Wextra -Werror)

if(BUILD_TESTING)
    add_executable(runtime_test test/runtime_test.c)
    target_link_libraries(runtime_test PRIVATE gb_runtime uv_a)
    target_compile_definitions(runtime_test PRIVATE _POSIX_C_SOURCE=200809L)
    target_compile_options(runtime_test PRIVATE -Wall -Wextra -Werror)
    add_test(NAME runtime COMMAND runtime_test)
    set_tests_properties(runtime PROPERTIES TIMEOUT 30)
    add_executable(throwable_test test/throwable_test.c)
    target_link_libraries(throwable_test PRIVATE gb_runtime)
    target_compile_options(throwable_test PRIVATE -Wall -Wextra -Werror)
    add_test(NAME throwable COMMAND throwable_test)
    set_tests_properties(throwable PROPERTIES TIMEOUT 30)
endif()

set(KERNEL_OBJECT "" CACHE FILEPATH "Optional WALA-generated kernel.o for this target")
if(NOT KERNEL_OBJECT AND EXISTS "${CMAKE_CURRENT_BINARY_DIR}/kernel.o")
    set(KERNEL_OBJECT "${CMAKE_CURRENT_BINARY_DIR}/kernel.o")
endif()
if(KERNEL_OBJECT)
    if(NOT EXISTS "${KERNEL_OBJECT}")
        message(FATAL_ERROR "Missing WALA object ${KERNEL_OBJECT}")
    endif()
    add_executable(gb_run src/main.c "${KERNEL_OBJECT}")
    target_link_libraries(gb_run PRIVATE gb_runtime)
    target_compile_options(gb_run PRIVATE -Wall -Wextra -Werror)

    if(BUILD_TESTING)
        foreach(fixture IN ITEMS keep_alive_test state_test details_test array_copies_test class_mirrors_test
                narrow_values_test floating_values_test)
            add_executable(${fixture} EXCLUDE_FROM_ALL "test/${fixture}.c" "${KERNEL_OBJECT}")
            target_link_libraries(${fixture} PRIVATE gb_runtime)
            target_compile_options(${fixture} PRIVATE -Wall -Wextra -Werror)
        endforeach()
    endif()
endif()
