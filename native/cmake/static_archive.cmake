# Reuse the exact objects compiled for the platform library, including private dependencies.
if(NOT DEFINED GOLDBERRY_STATIC_ARCHIVES)
    set(GOLDBERRY_STATIC_ARCHIVES "$ENV{GOLDBERRY_STATIC_ARCHIVES}")
endif()
include("${CMAKE_CURRENT_LIST_DIR}/static_probe.cmake")

function(goldberry_static_archive target output_name)
    if(NOT GOLDBERRY_STATIC_ARCHIVES)
        return()
    endif()
    if(WIN32)
        message(FATAL_ERROR "Static release archives require MSVC-compatible builds of all native dependencies.")
    endif()

    set(objects "$<TARGET_OBJECTS:${target}>")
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
endfunction()
