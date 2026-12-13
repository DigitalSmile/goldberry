include(FetchContent)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
set(BUILD_SHARED_LIBS OFF)
set(EXTERNAL_GUMBO OFF)
set(LITEHTML_BUILD_TESTING OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")

FetchContent_Declare(litehtml
    URL https://codeload.github.com/litehtml/litehtml/tar.gz/refs/tags/v0.10
    URL_HASH SHA256=7700eced92847d34ad9846b138cf195a9c974b519be70de58797880ae9da649e)
FetchContent_MakeAvailable(litehtml)

set(adapter goldberry_litehtml)
if(GOLDBERRY_LITEHTML_PROBE)
    set(adapter goldberry_litehtml_probe)
endif()

add_library(${adapter} SHARED "${CMAKE_CURRENT_LIST_DIR}/litehtml.cpp")
target_compile_features(${adapter} PRIVATE cxx_std_17)
target_link_libraries(${adapter} PRIVATE litehtml)
if(WIN32)
    set_target_properties(${adapter} PROPERTIES PREFIX "")
    if(MINGW)
        target_link_options(${adapter} PRIVATE -static -static-libgcc -static-libstdc++)
    endif()
elseif(NOT APPLE)
    target_link_options(${adapter} PRIVATE "LINKER:--exclude-libs,ALL")
endif()

if(GOLDBERRY_LITEHTML_PROBE)
    target_compile_definitions(${adapter} PRIVATE GOLDBERRY_LITEHTML_PROBE)
    install(TARGETS ${adapter}
        LIBRARY DESTINATION . COMPONENT litehtml_probe
        RUNTIME DESTINATION . COMPONENT litehtml_probe)
    return()
endif()

# Only the adapter's C interface is exported.
set(exports goldberry_litehtml_abi goldberry_litehtml_view_open goldberry_litehtml_view_layout
    goldberry_litehtml_view_hit goldberry_litehtml_view_close)
if(APPLE)
    set(export_file "${CMAKE_CURRENT_BINARY_DIR}/litehtml.exports")
    string(JOIN "\n_" export_lines ${exports})
    file(CONFIGURE OUTPUT "${export_file}" CONTENT "_${export_lines}\n")
    target_link_options(${adapter} PRIVATE "LINKER:-exported_symbols_list,${export_file}")
elseif(NOT WIN32)
    set(export_file "${CMAKE_CURRENT_BINARY_DIR}/litehtml.exports")
    string(JOIN ";\n    " export_lines ${exports})
    file(CONFIGURE OUTPUT "${export_file}" CONTENT "{\n  global:\n    ${export_lines};\n  local: *;\n};\n")
    target_link_options(${adapter} PRIVATE "LINKER:--version-script=${export_file}" "LINKER:--no-undefined"
        -static-libgcc -static-libstdc++)
endif()
if(DEFINED export_file)
    set_property(TARGET ${adapter} APPEND PROPERTY LINK_DEPENDS "${export_file}")
endif()

include("${CMAKE_CURRENT_LIST_DIR}/../../../../../native/cmake/static_archive.cmake")
goldberry_static_archive(${adapter} ${adapter} litehtml gumbo)
goldberry_static_probe(${adapter} ${adapter} 1 "${exports}")

install(TARGETS ${adapter}
    LIBRARY DESTINATION lib COMPONENT litehtml_adapter
    RUNTIME DESTINATION lib COMPONENT litehtml_adapter)
install(FILES "${litehtml_SOURCE_DIR}/LICENSE"
    DESTINATION lib RENAME litehtml-LICENSE.txt COMPONENT litehtml_adapter)
install(FILES "${litehtml_SOURCE_DIR}/src/gumbo/LICENSE"
    DESTINATION lib RENAME gumbo-LICENSE.txt COMPONENT litehtml_adapter)
