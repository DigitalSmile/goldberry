# Reuse the exact objects compiled for the platform library, including private dependencies.
if(NOT DEFINED GOLDBERRY_STATIC_ARCHIVES)
    set(GOLDBERRY_STATIC_ARCHIVES "$ENV{GOLDBERRY_STATIC_ARCHIVES}")
endif()
include("${CMAKE_CURRENT_LIST_DIR}/static_probe.cmake")

function(goldberry_static_archive target output_name module abi symbols system_libraries)
    if(NOT GOLDBERRY_STATIC_ARCHIVES)
        return()
    endif()
    if(WIN32)
        message(FATAL_ERROR "Static release archives require MSVC-compatible builds of all native dependencies.")
    endif()

    # Bind addresses by assembler name so functions and data need no C type declarations.
    set(lookup "goldberry_find_${module}")
    set(source "${CMAKE_CURRENT_BINARY_DIR}/${lookup}.c")
    set(prefix "")
    if(APPLE)
        set(prefix "_")
    endif()
    set(declarations "")
    set(entries "")
    foreach(symbol IN LISTS symbols)
        string(APPEND declarations "extern const char addr_${symbol}[] __asm__(\"${prefix}${symbol}\");\n")
        string(APPEND entries "    {\"${symbol}\", (uintptr_t)addr_${symbol}},\n")
    endforeach()
    file(CONFIGURE OUTPUT "${source}" CONTENT [=[
#include <stdint.h>
#include <string.h>

@declarations@
static const struct { const char *name; uintptr_t address; } symbols[] = {
@entries@};

uintptr_t @lookup@(const char *name) {
    for (size_t i = 0; i < sizeof(symbols) / sizeof(symbols[0]); ++i) {
        if (strcmp(name, symbols[i].name) == 0) return symbols[i].address;
    }
    return 0;
}
]=] @ONLY)
    add_library(${lookup} OBJECT "${source}")
    set_target_properties(${lookup} PROPERTIES C_VISIBILITY_PRESET hidden POSITION_INDEPENDENT_CODE ON)
    add_dependencies(${target} ${lookup})
    set_property(TARGET ${target} APPEND PROPERTY LINK_DEPENDS "$<TARGET_OBJECTS:${lookup}>")
    set(objects "$<TARGET_OBJECTS:${target}>" "$<TARGET_OBJECTS:${lookup}>")
    set(archives "")
    foreach(dep IN LISTS ARGN)
        if(TARGET "${dep}")
            get_target_property(kind "${dep}" TYPE)
            if(kind STREQUAL "OBJECT_LIBRARY")
                list(APPEND objects "$<TARGET_OBJECTS:${dep}>")
                continue()
            elseif(NOT kind STREQUAL "STATIC_LIBRARY")
                message(FATAL_ERROR "${target} expects a static archive, got ${dep} (${kind})")
            endif()
            list(APPEND archives "$<TARGET_FILE:${dep}>")
        else()
            list(APPEND archives "${dep}")
        endif()
    endforeach()

    set(directory "${CMAKE_BINARY_DIR}/static")
    set(archive "${directory}/lib${output_name}.a")
    if(APPLE)
        add_custom_command(TARGET ${target} POST_BUILD BYPRODUCTS "${archive}"
            COMMAND "${CMAKE_COMMAND}" -E make_directory "${directory}"
            COMMAND /usr/bin/libtool -static -o "${archive}" ${objects} ${archives}
            COMMAND_EXPAND_LISTS VERBATIM)
    else()
        set(merge "${CMAKE_CURRENT_FUNCTION_LIST_DIR}/merge_archive.cmake")
        set_property(TARGET ${target} APPEND PROPERTY LINK_DEPENDS "${merge}")
        add_custom_command(TARGET ${target} POST_BUILD BYPRODUCTS "${archive}"
            COMMAND "${CMAKE_COMMAND}" -E make_directory "${directory}"
            COMMAND "${CMAKE_COMMAND}" "-DAR=${CMAKE_AR}" "-DOUTPUT=${archive}"
                "-DOBJECTS=${objects}" "-DARCHIVES=${archives}" -P "${merge}" VERBATIM)
    endif()
    goldberry_static_probe(${target} ${output_name} ${abi} "${symbols}" ${lookup} ${system_libraries})
endfunction()
