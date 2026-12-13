# Require the complete export list (including data) from the merged archive alone.
function(goldberry_static_probe target output_name abi symbols lookup)
    set(probe "${target}_static_probe")
    set(source "${CMAKE_CURRENT_BINARY_DIR}/${probe}.c")
    if(output_name STREQUAL "goldberry")
        set(return_type uint32_t)
        set(abi_function goldberry_abi_version)
    else()
        set(return_type int)
        string(REPLACE "-" "_" abi_function "${output_name}_abi")
    endif()
    string(JOIN "\",\n        \"" names ${symbols})
    file(CONFIGURE OUTPUT "${source}" CONTENT [=[
#include <stdint.h>
#include <stdio.h>
extern uintptr_t @lookup@(const char *name);
int main(void) {
    static const char *const names[] = {
        "@names@"
    };
    for (size_t i = 0; i < sizeof(names) / sizeof(names[0]); ++i) {
        if (!@lookup@(names[i])) {
            fprintf(stderr, "@lookup@ failed for %s\n", names[i]);
            return 1;
        }
    }
    if (@lookup@("goldberry_missing_symbol")) return 2;
    @return_type@ (*version)(void) = (@return_type@ (*)(void))@lookup@("@abi_function@");
    return !version || version() != @abi@;
}
]=] @ONLY)

    add_executable(${probe} "${source}")
    add_dependencies(${probe} ${target})
    set_target_properties(${probe} PROPERTIES LINKER_LANGUAGE CXX)
    target_link_libraries(${probe} PRIVATE "${CMAKE_BINARY_DIR}/static/lib${output_name}.a" ${ARGN})
    add_custom_command(TARGET ${probe} POST_BUILD COMMAND ${probe} VERBATIM)
endfunction()
