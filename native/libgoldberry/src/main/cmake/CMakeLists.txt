# libgoldberry -- the single native artifact
# https://goldberry.dev/docs/contributing/building.html#the-native-superbuild
#
# Statically links every native dependency into ONE shared library, so
# distribution is a single file per platform/arch, following the LWJGL model.
# Built natively on each target's own runner -- there is no
# cross-compilation toolchain. Two runners cross-target within their own native
# toolchain: MSVC produces ARM64 from an x64 host with `-A ARM64`, and Xcode on
# Apple Silicon produces x86_64 via CMAKE_OSX_ARCHITECTURES.
#
# On Linux the build runs inside a manylinux_2_28 container, which is what pins
# the glibc floor at 2.28. A library built outside that container links against
# the host's glibc and is therefore NOT the publishable artifact.
#
# STATUS: builds and links on all four targets, so the upstream refs, the CMake
# target names, and all three branches of the export model below -- the ELF
# version script, Mach-O's -exported_symbols_list, and MSVC's /INCLUDE: and .def
# -- are confirmed against the pinned revisions rather than argued about. The
# Windows leg is also the only one that could catch Win64's 4-byte `long`, and
# the layout table passes there.

cmake_minimum_required(VERSION 3.28)

project(goldberry
    VERSION 0.1.0
    DESCRIPTION "Goldberry native core"
    LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Everything is compiled PIC because it all ends up inside one shared library.
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Static dependencies, one shared output. Hide everything that is not ours so
# statically linked upstreams do not leak symbols into the host process -- an
# app embedding its own SDL or HarfBuzz must not collide with ours.
set(BUILD_SHARED_LIBS OFF)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

include(FetchContent)
include(ExternalProject)

# ============================================================================
# Pinned upstream refs
#
# Read straight out of gradle/libs.versions.toml, which is the ONLY place a ref
# is written down. They used to be duplicated here and in every CI workflow,
# because the manylinux container has no JDK to read the catalog with -- but the
# JDK was never the thing that could read it. CMake can, and already parses a
# text file this way for the export list below.
#
# So there is no default to drift: a ref this build does not find in the catalog
# is a hard error rather than a stale copy that quietly builds something else.
# `./gradlew :native:libgoldberry:checkPinnedRefs` now checks that no copy has come back.
# ============================================================================
set(GOLDBERRY_VERSION_CATALOG "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../gradle/libs.versions.toml"
    CACHE FILEPATH "gradle/libs.versions.toml -- the one place upstream refs are pinned")

if(NOT EXISTS "${GOLDBERRY_VERSION_CATALOG}")
    message(FATAL_ERROR
        "The version catalog is not at '${GOLDBERRY_VERSION_CATALOG}'.\n"
        "Every upstream ref is pinned there and nowhere else. Configuring "
        "from outside a full checkout needs -DGOLDBERRY_VERSION_CATALOG=<path>.")
endif()

# Editing the catalog re-runs configure, so a bumped ref is re-fetched rather
# than silently kept from the last build's _deps.
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${GOLDBERRY_VERSION_CATALOG}")

file(STRINGS "${GOLDBERRY_VERSION_CATALOG}" _catalog_lines)

# Reads `key = "value"` out of the catalog's [versions] table.
#
# Anchored at the start of the line and requiring a quoted scalar, so a
# [libraries] entry that merely mentions the same word -- `version.ref = "yoga"`
# inside a braced table -- cannot match.
function(goldberry_pin _key _out)
    foreach(_line IN LISTS _catalog_lines)
        if(_line MATCHES "^[ \t]*${_key}[ \t]*=[ \t]*\"([^\"]*)\"")
            set(_value "${CMAKE_MATCH_1}")

            # A pin, not a range. A floating ref makes the artifact
            # irreproducible, and it is invisible: the build succeeds, against
            # whatever upstream happened to have committed that morning.
            if(_value MATCHES "^(master|main|HEAD|latest|trunk)$")
                message(FATAL_ERROR
                    "gradle/libs.versions.toml pins ${_key} to '${_value}', which floats.\n"
                    "Upstream refs must be a tag or a commit SHA so the artifact is "
                    "reproducible.")
            endif()

            set(${_out} "${_value}" PARENT_SCOPE)
            return()
        endif()
    endforeach()
    message(FATAL_ERROR
        "gradle/libs.versions.toml has no `${_key} = \"...\"` under [versions].\n"
        "Every upstream this build fetches is pinned there.")
endfunction()

goldberry_pin(blend2d GOLDBERRY_BLEND2D_REF)
goldberry_pin(asmjit GOLDBERRY_ASMJIT_REF)
goldberry_pin(yoga GOLDBERRY_YOGA_REF)
goldberry_pin(harfbuzz GOLDBERRY_HARFBUZZ_REF)
goldberry_pin(sdl3 GOLDBERRY_SDL3_REF)
goldberry_pin(md4c GOLDBERRY_MD4C_REF)
goldberry_pin(libwebp GOLDBERRY_LIBWEBP_REF)
goldberry_pin(webview GOLDBERRY_WEBVIEW_REF)

# The WebView2 SDK headers, fetched on Windows and nowhere else -- see the web
# view section at the bottom of this file. Pinned here with everything else even
# on the two platforms that never download it, because the catalog is the one
# list of what this build fetches and a ref that appears only inside
# a platform branch is one nothing reviews.
goldberry_pin(webview2 GOLDBERRY_WEBVIEW2_REF)

# PipeWire's headers, fetched on Linux only, and only where the system's
# PipeWire is older than SDL asks for -- see the SDL section below.
goldberry_pin(pipewire GOLDBERRY_PIPEWIRE_REF)

message(STATUS "Goldberry pins: blend2d ${GOLDBERRY_BLEND2D_REF}, asmjit ${GOLDBERRY_ASMJIT_REF}, "
    "yoga ${GOLDBERRY_YOGA_REF}, harfbuzz ${GOLDBERRY_HARFBUZZ_REF}, "
    "sdl3 ${GOLDBERRY_SDL3_REF}, md4c ${GOLDBERRY_MD4C_REF}, "
    "libwebp ${GOLDBERRY_LIBWEBP_REF}, webview ${GOLDBERRY_WEBVIEW_REF}, "
    "webview2 ${GOLDBERRY_WEBVIEW2_REF}, pipewire ${GOLDBERRY_PIPEWIRE_REF}")

set(GOLDBERRY_TARGET_ID "host" CACHE STRING "Distribution target id, e.g. linux-x64")

message(STATUS "Goldberry target: ${GOLDBERRY_TARGET_ID} (${CMAKE_SYSTEM_NAME}/${CMAKE_SYSTEM_PROCESSOR})")

# ============================================================================
# The desktop integrations, asked for on purpose
# https://goldberry.dev/docs/contributing/building.html#linux
#
# On Linux, three of the things this toolkit ships an API for are compiled into
# SDL only if a development package happened to be installed on the machine that
# built it, and are compiled OUT -- silently, into a call that succeeds and
# answers nothing -- if it was not:
#
#   dbus-1    SDL_GetSystemTheme() and its change event, the XDG portal file
#             dialog, and the screensaver inhibit. `src/core/linux/
#             SDL_system_theme.c` is the whole of SDL's theme detection on Linux
#             and every line of it is behind SDL_USE_LIBDBUS, which SDL #defines
#             from HAVE_DBUS_DBUS_H -- a BUILD-time probe for the headers. SDL
#             dlopen()s libdbus-1.so at run time, so the shipped binary needs no
#             D-Bus installed to USE it; it needed the headers to be able to.
#   ibus-1.0  the input method on X11. Not on Wayland, where SDL drives
#             zwp_text_input_v3 from the compositor and needs neither IBus nor
#             Fcitx -- which is why this one hides: the machine that built it and
#             the machine that found the bug can both be composing text fine.
#   libudev   input-device hotplug.
#
# All three defaulted to ON already and all three were off in the published
# library, because "ON" in SDL's CMake means "use it if the headers are there".
# Nothing said so: not the configure, not the build log, not the run. G32 is that
# entry, and it was found by an application asking why the toolkit thought a
# dark desktop had no colour-scheme setting.
#
# So the headers are a declared dependency of this superbuild. It probes for the
# same pkg-config modules SDL probes for, stops rather than shipping a library
# that cannot ask the desktop anything, and records what it found in the binary
# itself -- `goldberry_platform_capabilities`, which is what
# `Goldberry.capabilities()` reads back. A build may still be made without them,
# on purpose, with -DGOLDBERRY_REQUIRE_PLATFORM_INTEGRATION=OFF; what it may no
# longer do is claim to be the other kind.
# ============================================================================
# Probed here, before a single byte is downloaded, so "install this package" is
# the first thing a configure says rather than the thing it says after cloning
# 330 MB. The SDL_* options below are set here for the same reason they are set
# at all -- they have to be in the cache before SDL configures, which is further
# down.
option(GOLDBERRY_REQUIRE_PLATFORM_INTEGRATION
    "Stop the configure when a desktop integration's headers are absent" ON)

# Explicit rather than inherited. Each of these is ON by default in SDL, and
# writing them down is what makes the intent reviewable: the toolkit wants all
# three, and a future SDL that flips a default cannot take one away quietly.
set(SDL_DBUS ON CACHE BOOL "" FORCE)
set(SDL_IBUS ON CACHE BOOL "" FORCE)
set(SDL_LIBUDEV ON CACHE BOOL "" FORCE)

set(GOLDBERRY_PLATFORM_DEFINITIONS "")

# Probes for one integration's headers and records the answer.
#
# MODULES is a list because SDL's own probe is `pkg_search_module(DBUS dbus-1
# dbus)`: distributions disagree about the .pc file's name, and a probe that
# asks for fewer names than SDL does would report absent on a machine SDL builds
# fine on -- a false alarm is as bad as a silent downgrade, because the next
# person turns the check off.
#
# DEFINE is what the shim compiles against; REQUIRED says whether its absence
# stops the build. SDL_BUILD_CONFIG is the #define in SDL's generated
# SDL_build_config.h that this probe is a prediction of -- cross-checked below,
# once SDL has actually configured.
function(goldberry_desktop_integration)
    cmake_parse_arguments(GDI "REQUIRED" "NAME;DEFINE;SDL_BUILD_CONFIG;PURPOSE;APT;DNF" "MODULES" ${ARGN})

    set(_found OFF)
    if(PKG_CONFIG_FOUND)
        # Finds the first of MODULES that exists, like SDL's own search.
        pkg_search_module(GOLDBERRY_PKG_${GDI_NAME} QUIET ${GDI_MODULES})
        if(GOLDBERRY_PKG_${GDI_NAME}_FOUND)
            set(_found ON)
        endif()
    endif()

    if(_found)
        message(STATUS "Goldberry desktop integration: ${GDI_NAME} -- ${GDI_PURPOSE}")
        # list(APPEND) rather than a ";" join: the list starts empty, and joining
        # onto an empty string leaves a leading separator -- an empty element that
        # reaches the compiler as `-D`.
        set(_definitions ${GOLDBERRY_PLATFORM_DEFINITIONS})
        list(APPEND _definitions ${GDI_DEFINE})
        set(GOLDBERRY_PLATFORM_DEFINITIONS "${_definitions}" PARENT_SCOPE)
        set(GOLDBERRY_EXPECT_${GDI_SDL_BUILD_CONFIG} ON PARENT_SCOPE)
        return()
    endif()

    set(_how_to_install
        "  Debian/Ubuntu:       sudo apt install ${GDI_APT}\n"
        "  RHEL/Fedora/Alma:    sudo dnf install -y ${GDI_DNF}\n")

    if(GDI_REQUIRED AND GOLDBERRY_REQUIRE_PLATFORM_INTEGRATION)
        message(FATAL_ERROR
            "No development headers for ${GDI_NAME} (pkg-config: ${GDI_MODULES}).\n"
            "Without them SDL compiles out ${GDI_PURPOSE}, and the calls that back it "
            "answer 'the desktop does not say' on a desktop that does -- on every Linux "
            "session, forever, with no error anywhere. That has shipped once, and this "
            "is the stop that keeps it from shipping again.\n"
            ${_how_to_install}
            "Or configure with -DGOLDBERRY_REQUIRE_PLATFORM_INTEGRATION=OFF to build "
            "without it on purpose: the library then reports the capability as absent "
            "through Goldberry.capabilities() rather than pretending to have it.")
    endif()

    # Not required, or required and waived. Either way it is said out loud, in
    # the build log, naming the package -- which is the whole complaint in G32.
    message(WARNING
        "Goldberry: no headers for ${GDI_NAME} (pkg-config: ${GDI_MODULES}).\n"
        "This libgoldberry will be built WITHOUT ${GDI_PURPOSE}, and will report it as "
        "absent through Goldberry.capabilities().\n"
        ${_how_to_install})
endfunction()

if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    find_package(PkgConfig QUIET)
    if(NOT PKG_CONFIG_FOUND)
        message(WARNING
            "Goldberry: pkg-config is not installed, so the desktop integrations below "
            "cannot be probed for. SDL will make the same decision from the same absent "
            "tool and compile all of them out.")
    endif()

    goldberry_desktop_integration(
        NAME "D-Bus"
        MODULES dbus-1 dbus
        DEFINE GOLDBERRY_PLATFORM_DBUS
        SDL_BUILD_CONFIG HAVE_DBUS_DBUS_H
        PURPOSE "the desktop's light-or-dark setting, the portal file dialog and screensaver inhibition"
        APT libdbus-1-dev
        DNF dbus-devel
        REQUIRED)

    goldberry_desktop_integration(
        NAME "IBus"
        MODULES ibus-1.0
        DEFINE GOLDBERRY_PLATFORM_IBUS
        SDL_BUILD_CONFIG HAVE_IBUS_IBUS_H
        PURPOSE "the input method on X11 (Wayland needs none)"
        APT libibus-1.0-dev
        DNF ibus-devel)

    goldberry_desktop_integration(
        NAME "udev"
        MODULES libudev
        DEFINE GOLDBERRY_PLATFORM_UDEV
        SDL_BUILD_CONFIG HAVE_LIBUDEV_H
        PURPOSE "input-device hotplug"
        APT libudev-dev
        DNF systemd-devel)
endif()

# --- The download phase must be audible ---------------------------------------
#
# FetchContent clones seven repositories totalling roughly 330 MB. Left to its
# defaults that is several silent minutes: FETCHCONTENT_QUIET swallows the
# populate step's output, and git without --progress writes nothing at all when
# stdout is not a terminal -- which it never is under Gradle's Exec. The build
# was routinely reported as hung during exactly this window.
#
# So: unmute the populate step, and pass --progress to git (GIT_PROGRESS on each
# declaration below) so it reports even into a pipe. The configure step gets
# noisier; that is the point. A build that is doing something must look like it.
set(FETCHCONTENT_QUIET FALSE)

# Where the clones live. Gradle points this at native/libgoldberry/.deps/<target-id>, which
# is OUTSIDE build/ on purpose. Inside build/, `./gradlew clean`
# discards all 330 MB and the next build re-clones it.
#
# Per target rather than one shared directory: FETCHCONTENT_BASE_DIR holds the
# generator-specific `<name>-build` and `<name>-subbuild` trees beside the
# sources, so two targets sharing one base directory would fight over them.
if(FETCHCONTENT_BASE_DIR)
    message(STATUS "Goldberry: upstream sources cached in ${FETCHCONTENT_BASE_DIR}")
endif()

# ============================================================================
# Blend2D -- 2D vector rasterization
#
# JIT pipelines via AsmJit, banded multithreading, built-in PNG/JPEG/QOI codecs.
# Renders glyph runs straight from font outlines, which is why there is no
# FreeType here.
#
# NOTE: AsmJit allocates executable memory at runtime. On Apple
# Silicon that needs W^X handling (MAP_JIT + pthread_jit_write_protect_np).
# Verify on the macOS leg before trusting it.
# ============================================================================
# Blend2D does not consume asmjit as a CMake target -- it does
# `add_subdirectory("${ASMJIT_DIR}" asmjit)` with ASMJIT_EMBED, compiling asmjit
# straight into itself so the shared library avoids linking libstdc++. So it
# needs asmjit's SOURCE DIRECTORY, not a target.
#
# SOURCE_SUBDIR therefore points at a directory that does not exist: that makes
# FetchContent download asmjit without calling add_subdirectory() on it, leaving
# Blend2D to add it exactly once, its own way. Declaring it normally produces a
# rival asmjit subproject and duplicate targets.
#
# No GIT_SHALLOW here, and none on Blend2D below, because both are pinned to a
# commit SHA and CMake's own documentation says GIT_SHALLOW "works
# only with branch names and tags. A commit hash is not allowed."
#
# It would appear to work anyway today: a shallow clone fetches `--depth 1
# --no-single-branch`, so it contains every branch *tip*, and these SHAs are the
# tips of master right now. The checkout would start failing the day upstream
# commits anything -- on a clean clone, in CI, with "Failed to checkout tag" and
# nothing pointing at the cause. Paying for the full history is the cheaper of
# the two.
FetchContent_Declare(asmjit
    GIT_REPOSITORY https://github.com/asmjit/asmjit.git
    GIT_TAG ${GOLDBERRY_ASMJIT_REF}
    # GIT_PROGRESS but NOT GIT_SHALLOW -- see the note above. Progress is the
    # whole point of the audible download; shallow is what a SHA pin forbids.
    GIT_PROGRESS TRUE
    SOURCE_SUBDIR goldberry-do-not-add-subdirectory)

FetchContent_MakeAvailable(asmjit)

set(ASMJIT_DIR "${asmjit_SOURCE_DIR}" CACHE PATH "Location of asmjit" FORCE)

# Upstream's own guard for this cannot fire: blend2d/CMakeLists.txt writes
# `message(FATAL ...)`, and FATAL is not a CMake message mode. CMake treats the
# word as message text, prints it as a notice, and CARRIES ON -- straight into
# `add_subdirectory("")`, which resolves to Blend2D's own directory and recurses
# until the 1000-frame limit. The real error is then unrecognisable.
#
# So check it here, where it can still fail usefully.
if(NOT EXISTS "${ASMJIT_DIR}/CMakeLists.txt")
    message(FATAL_ERROR
        "asmjit was not populated at '${ASMJIT_DIR}'.\n"
        "Blend2D needs asmjit's source directory. Without it Blend2D recurses into "
        "itself and fails with 'Maximum recursion depth of 1000 exceeded'.")
endif()
message(STATUS "Goldberry: asmjit for Blend2D at ${ASMJIT_DIR}")

# No GIT_SHALLOW -- see the note on asmjit above.
FetchContent_Declare(blend2d
    GIT_REPOSITORY https://github.com/blend2d/blend2d.git
    GIT_TAG ${GOLDBERRY_BLEND2D_REF}
    GIT_PROGRESS TRUE)

set(BLEND2D_STATIC TRUE CACHE BOOL "" FORCE)
set(BLEND2D_TEST FALSE CACHE BOOL "" FORCE)

# ============================================================================
# Yoga -- flexbox layout
#
# Hidden behind an internal interface on the Java side so Taffy or a grid engine
# stays swappable later.
# ============================================================================
# SOURCE_SUBDIR yoga, so only the library is configured.
#
# Yoga's top-level CMakeLists.txt calls add_subdirectory(tests) unconditionally
# -- there is no option to turn it off -- which fetches googletest, builds
# yogatests, and then runs gtest_discover_tests. That last step EXECUTES the test
# binary at configure time, which is fatal on a cross-targeting runner: MSVC
# building ARM64 on an x64 host produces a yogatests.exe the host cannot run, and
# CMake reports it as "Error running test executable ... Result: unknown error"
# after five minutes of compiling.
#
# yoga/CMakeLists.txt is self-contained: it defines yogacore, includes Yoga's own
# project-defaults, and exports the include directory that makes <yoga/Yoga.h>
# resolve. Pointing at it skips the tests, the googletest dependency, and the
# gtest/gmock archives that were being built on every target for nothing.
FetchContent_Declare(yoga
    GIT_REPOSITORY https://github.com/facebook/yoga.git
    GIT_TAG ${GOLDBERRY_YOGA_REF}
    GIT_SHALLOW TRUE
    GIT_PROGRESS TRUE
    SOURCE_SUBDIR yoga)

# ============================================================================
# HarfBuzz -- text shaping
#
# UTF-16 in (matches Java strings), glyph IDs and positions out. Every optional
# integration is off: Goldberry segments with java.text.Bidi and BreakIterator,
# and rasterizes with Blend2D, so HarfBuzz needs neither ICU, GLib, nor FreeType.
# ============================================================================
FetchContent_Declare(harfbuzz
    GIT_REPOSITORY https://github.com/harfbuzz/harfbuzz.git
    GIT_TAG ${GOLDBERRY_HARFBUZZ_REF}
    GIT_SHALLOW TRUE
    GIT_PROGRESS TRUE)

set(HB_HAVE_FREETYPE OFF CACHE BOOL "" FORCE)
set(HB_HAVE_GLIB OFF CACHE BOOL "" FORCE)
set(HB_HAVE_ICU OFF CACHE BOOL "" FORCE)
set(HB_HAVE_CORETEXT OFF CACHE BOOL "" FORCE)
set(HB_HAVE_DIRECTWRITE OFF CACHE BOOL "" FORCE)
# The subsetter, for its instancer alone: a variable face is pinned to a static
# instance before Blend2D sees it, since Blend2D draws a variable face's default
# instance whatever it is told (ABI 23).
set(HB_BUILD_SUBSET ON CACHE BOOL "" FORCE)
set(HB_BUILD_UTILS OFF CACHE BOOL "" FORCE)
set(HB_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(SKIP_INSTALL_ALL ON CACHE BOOL "" FORCE)

# ============================================================================
# SDL3 -- the desktop backend
#
# Windowing, input, per-monitor DPI, clipboard, cursors, popups, tray, SDL_GPU.
#
# On Linux, patches/sdl3-pipewire-camera.patch fixes the camera's negotiation.
# SDL's PipeWire camera never answers the
# negotiated format with buffer parameters, so PipeWire 1.6 refuses its stream
# ("use input buffers: Invalid argument"), the camera's permission is never
# granted. The patch sends the parameters, as PipeWire's own capture example
# does, and approves a camera once to avoid a lock inversion when it resumes
# streaming. SDL now bounds the frame wait itself, so closing the camera can
# join its capture thread even when no frames arrive. Drop the patch when
# upstream handles negotiation and permission itself.
#
# Windows can change a monitor's DPI without changing its display mode.
# Refresh SDL's per-display scales on WM_DPICHANGED until SDL does this itself.
#
# On macOS, SDL adds its Metal view above any existing WKWebView on a claim.
# The Cocoa patch inserts the Metal view below its siblings so an embedded
# page remains visible if the compositor claims or reclaims its window.
# ============================================================================
set(_sdl3_patch_arguments "")
set(_sdl3_patch "")
if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    set(_sdl3_patch "${CMAKE_CURRENT_LIST_DIR}/patches/sdl3-pipewire-camera.patch")
elseif(CMAKE_SYSTEM_NAME STREQUAL "Windows")
    set(_sdl3_patch "${CMAKE_CURRENT_LIST_DIR}/patches/sdl3-windows-display-scale.patch")
elseif(CMAKE_SYSTEM_NAME STREQUAL "Darwin")
    set(_sdl3_patch "${CMAKE_CURRENT_LIST_DIR}/patches/sdl3-cocoa-metal-stacking.patch")
endif()
if(_sdl3_patch)
    find_package(Git REQUIRED)
    # A changed patch changes the declaration and reapplies.
    file(SHA256 "${_sdl3_patch}" _sdl3_patch_hash)
    set(_sdl3_patch_arguments PATCH_COMMAND
        "${CMAKE_COMMAND}" "-DGIT=${GIT_EXECUTABLE}" "-DPATCH=${_sdl3_patch}"
        "-DPATCH_HASH=${_sdl3_patch_hash}"
        -P "${CMAKE_CURRENT_LIST_DIR}/apply_patch.cmake")
endif()
FetchContent_Declare(sdl3
    GIT_REPOSITORY https://github.com/libsdl-org/SDL.git
    GIT_TAG ${GOLDBERRY_SDL3_REF}
    GIT_SHALLOW TRUE
    GIT_PROGRESS TRUE
    ${_sdl3_patch_arguments})

set(SDL_STATIC ON CACHE BOOL "" FORCE)
set(SDL_SHARED OFF CACHE BOOL "" FORCE)
set(SDL_TEST_LIBRARY OFF CACHE BOOL "" FORCE)
set(SDL_TESTS OFF CACHE BOOL "" FORCE)
set(SDL_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SDL_INSTALL OFF CACHE BOOL "" FORCE)

# --- PipeWire's headers, where the system's are older than SDL asks ----------
#
# SDL's PipeWire audio and camera drivers need libpipewire-0.3 >= 0.3.44 to
# compile and nothing at all to link: SDL loads the library at run time. The
# release container's AlmaLinux 8 ships 0.3.6, so SDL compiled both out and the
# camera check after the configure stopped the build. Where the system's
# PipeWire is that old, the pinned release's headers are staged under the build
# directory with .pc files that keep the system's libdir, ahead of SDL's own
# pkg-config check; SDL still reads the system's libpipewire-0.3.so for the name
# to load. A system with no PipeWire at all is not covered on purpose: the check
# after the configure names the package to install. pipewire_headers.cmake says
# how the headers are laid out.
set(GOLDBERRY_SDL_PIPEWIRE_FLOOR "0.3.44")
if(CMAKE_SYSTEM_NAME STREQUAL "Linux" AND PKG_CONFIG_FOUND)
    pkg_check_modules(GOLDBERRY_SYSTEM_PIPEWIRE QUIET libpipewire-0.3)
    if(GOLDBERRY_SYSTEM_PIPEWIRE_FOUND
            AND GOLDBERRY_SYSTEM_PIPEWIRE_VERSION VERSION_LESS GOLDBERRY_SDL_PIPEWIRE_FLOOR)
        # SOURCE_SUBDIR names a directory that does not exist, as asmjit's does:
        # download the tree, add nothing from it to this build.
        FetchContent_Declare(pipewire
            GIT_REPOSITORY https://github.com/PipeWire/pipewire.git
            GIT_TAG ${GOLDBERRY_PIPEWIRE_REF}
            GIT_SHALLOW TRUE
            GIT_PROGRESS TRUE
            SOURCE_SUBDIR goldberry-headers-only)
        FetchContent_MakeAvailable(pipewire)
        include("${CMAKE_CURRENT_LIST_DIR}/pipewire_headers.cmake")
        goldberry_stage_pipewire_headers(
            SOURCE_DIR "${pipewire_SOURCE_DIR}"
            DESTINATION "${CMAKE_BINARY_DIR}/pipewire-headers"
            SYSTEM_LIBDIR "${GOLDBERRY_SYSTEM_PIPEWIRE_LIBDIR}"
            OUT_VERSION _goldberry_pipewire_headers)
        if(DEFINED ENV{PKG_CONFIG_PATH} AND NOT "$ENV{PKG_CONFIG_PATH}" STREQUAL "")
            set(ENV{PKG_CONFIG_PATH} "${CMAKE_BINARY_DIR}/pipewire-headers/lib/pkgconfig:$ENV{PKG_CONFIG_PATH}")
        else()
            set(ENV{PKG_CONFIG_PATH} "${CMAKE_BINARY_DIR}/pipewire-headers/lib/pkgconfig")
        endif()
        message(STATUS
            "Goldberry: the system's PipeWire is ${GOLDBERRY_SYSTEM_PIPEWIRE_VERSION}, older than the "
            "${GOLDBERRY_SDL_PIPEWIRE_FLOOR} SDL compiles against; SDL gets PipeWire "
            "${_goldberry_pipewire_headers}'s headers and loads the system's library from "
            "${GOLDBERRY_SYSTEM_PIPEWIRE_LIBDIR} at run time")
    endif()
endif()


# ============================================================================
# md4c -- the Markdown parser
#
# The smallest upstream here by three orders of magnitude: one C file and a
# header, MIT, CommonMark plus tables, strikethrough, task lists and permissive
# autolinks. It is `goldberry-html`'s markdown half, and it is compiled INTO this
# library rather than into a native of its own -- a content module normally
# brings its own natives, but that rule was measured against a parser
# this size and found to cost more than it isolates.
#
# SOURCE_SUBDIR names a directory that does not exist, which is the trick asmjit
# uses above: FetchContent downloads md4c without calling add_subdirectory() on
# it, so its own CMake project -- which builds md4c-html, the md2html executable
# and a pkg-config file, and installs all three -- never runs. What this build
# wants is two translation units, added to the shim's target below.
FetchContent_Declare(md4c
    GIT_REPOSITORY https://github.com/mity/md4c.git
    GIT_TAG ${GOLDBERRY_MD4C_REF}
    GIT_SHALLOW TRUE
    GIT_PROGRESS TRUE
    SOURCE_SUBDIR do-not-add-this-subdirectory)

# ============================================================================
# webview/webview -- the engine behind `web-view`
#
# The only upstream here that does NOT end up in libgoldberry. It goes into
# `libgoldberry-webview`, built at the bottom of this file, because the engine
# behind it is the desktop's own -- WebKitGTK, WebView2, WKWebView -- and linking
# that into the toolkit's library would make GTK and WebKit load-time
# dependencies of every application on Linux.
#
# SOURCE_SUBDIR names a directory that does not exist, for md4c's reason: the
# upstream CMake project builds a shared library, an amalgamation target, tests
# and a packaging rule, and what this build wants is one header. The
# implementation is IN that header -- `core/src/webview.cc` is a single #include
# -- so `goldberry_webview.cc` is the translation unit and there is nothing to
# link.
FetchContent_Declare(webview
    GIT_REPOSITORY https://github.com/webview/webview.git
    GIT_TAG ${GOLDBERRY_WEBVIEW_REF}
    GIT_SHALLOW TRUE
    GIT_PROGRESS TRUE
    SOURCE_SUBDIR do-not-add-this-subdirectory)

# ============================================================================
# libwebp -- the WebP decoder
#
# Blend2D is compiled with the PNG, JPEG and QOI codecs and no others, so a WebP
# -- which is what most screenshot tools now write -- does not decode at all. The
# format is VP8, which is a video codec; there is no pure-Java answer worth
# writing, and the reference decoder is BSD and small.
#
# **`webp` and `webpdemux`**, for animation. This used to link `webpdecoder` alone --
# the decoder-only library -- on the grounds that Goldberry reads one still frame
# and writes PNG, so an encoder would be several hundred kilobytes nothing could
# reach. Two things changed: an application that photographs a canvas wants to
# *write* a WebP, and an animated WebP was what was left of the "one frame only"
# entry once animated GIF was built. Both live in targets upstream already
# builds -- `webp` is the decoder plus the encoder, `webpdemux` is the animation
# reader over it -- so this is a link line and an export list rather than new
# code.
#
# The command-line tools, the muxer (*writing* an animation) and the extras stay
# off: nothing here assembles a WebP animation, and switching on nine binaries
# to reach a library is how a build gets slow.
#
# Its headers mark the API `visibility("default")` on GCC and Clang -- unlike
# Blend2D's and HarfBuzz's, which do not when built statically -- so it needs no
# entry in the visibility fix-up below. The export list is still what decides
# what reaches Java.
FetchContent_Declare(libwebp
    GIT_REPOSITORY https://github.com/webmproject/libwebp.git
    GIT_TAG ${GOLDBERRY_LIBWEBP_REF}
    GIT_SHALLOW TRUE
    GIT_PROGRESS TRUE)

set(WEBP_BUILD_ANIM_UTILS OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_CWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_DWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_GIF2WEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_IMG2WEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_VWEBP OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBPINFO OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_LIBWEBPMUX OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBPMUX OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_EXTRAS OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_FUZZTEST OFF CACHE BOOL "" FORCE)
set(WEBP_BUILD_WEBP_JS OFF CACHE BOOL "" FORCE)

# asmjit is deliberately absent: it was populated above and is added by Blend2D.
FetchContent_MakeAvailable(blend2d yoga harfbuzz sdl3 md4c libwebp webview)

foreach(webp_target webp webpdemux)
    if(NOT TARGET ${webp_target})
        message(FATAL_ERROR
            "libwebp was fetched but defines no `${webp_target}` target.\n"
            "Those two are the codec and the animation reader this build links -- see "
            "the FetchContent block above. An upstream that "
            "renamed one is a build failure here rather than a missing symbol at load "
            "time.")
    endif()
endforeach()

# --- What SDL actually decided ------------------------------------------------
#
# The probe above is a *prediction* of what SDL's own CMake would find. This is
# the answer, read out of the header SDL just generated -- the same file the gap
# was diagnosed from:
#
#     $ grep DBUS .../build_config/SDL_build_config.h
#     /* #undef HAVE_DBUS_DBUS_H */
#
# Worth reading rather than trusting the prediction, because the two can differ
# and the difference is exactly the failure being fixed: a machine can have the
# headers while SDL still compiles the feature out -- a second pkg-config on the
# PATH, an SDL option flipped in a cache from an earlier configure, or an
# upstream that renamed the probe. The prediction is what produces a good error
# message; this is what makes it true.
#
# Read from the intermediate file SDL's configure_file writes during this
# configure, not from the header under include-config-<config>/. SDL writes that
# header with file(GENERATE), which runs only after the whole configure, so
# during configure it holds the previous run's answer, or nothing on a clean
# build directory. Reading it meant this check judged the last configure: it
# passed a build that had just lost a driver, and it failed one that had just
# gained the driver, as it did when the audio headers were installed.
# The generated header is kept as a fallback for an SDL that stops
# writing the intermediate file.
if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    set(_sdl_build_configs "")
    if(EXISTS "${sdl3_BINARY_DIR}/CMakeFiles/SDL_build_config.h.intermediate")
        list(APPEND _sdl_build_configs "${sdl3_BINARY_DIR}/CMakeFiles/SDL_build_config.h.intermediate")
    endif()
    file(GLOB _sdl_generated_build_configs
        "${sdl3_BINARY_DIR}/include-config-*/build_config/SDL_build_config.h"
        "${sdl3_BINARY_DIR}/include/build_config/SDL_build_config.h")
    list(APPEND _sdl_build_configs ${_sdl_generated_build_configs})

    if(_sdl_build_configs)
        list(GET _sdl_build_configs 0 _sdl_build_config)
        file(READ "${_sdl_build_config}" _sdl_build_config_text)

        foreach(_define IN ITEMS HAVE_DBUS_DBUS_H HAVE_IBUS_IBUS_H HAVE_LIBUDEV_H)
            set(_sdl_has OFF)
            if(_sdl_build_config_text MATCHES "\n#define ${_define}")
                set(_sdl_has ON)
            endif()
            if(GOLDBERRY_EXPECT_${_define} AND NOT _sdl_has)
                message(FATAL_ERROR
                    "The headers for ${_define} are installed, but SDL configured itself "
                    "without it:\n"
                    "  ${_sdl_build_config}\n"
                    "So this libgoldberry would report a capability it does not have, which "
                    "is the one outcome this build exists to rule out. Delete the build "
                    "directory and configure again; if it persists, SDL's probe and this "
                    "one have diverged and the superbuild is what needs fixing.")
            endif()
        endforeach()

        # --- Audio output: required, and checked against SDL's answer ---------
        #
        # goldberry-media plays through SDL's audio stream. SDL loads
        # libasound and libpulse at run time, but compiles the two drivers in only
        # when their headers are there at build time. Without them it builds with
        # only `dummy` and `disk`, which it never picks by itself. The configure
        # succeeds, and on that library every source with audio plays silently.
        # So this is fatal, with no degraded-platform waiver: a library without
        # an audio driver is wrong, not lesser. The release container runs this file past Gradle's
        # checkToolchain, and this is the only check it meets.
        foreach(_sdl_audio IN ITEMS SDL_AUDIO_DRIVER_ALSA SDL_AUDIO_DRIVER_PULSEAUDIO)
            # `1` at the end: SDL_AUDIO_DRIVER_ALSA_DYNAMIC shares the prefix.
            if(NOT _sdl_build_config_text MATCHES "\n#define ${_sdl_audio} 1")
                message(FATAL_ERROR
                    "SDL configured itself without ${_sdl_audio}:\n"
                    "  ${_sdl_build_config}\n"
                    "This libgoldberry would have no audio driver SDL picks by itself, and "
                    "goldberry-media would play every source without sound.\n"
                    "  Debian/Ubuntu:       sudo apt install libasound2-dev libpulse-dev\n"
                    "  RHEL/Fedora/Alma:    sudo dnf install -y alsa-lib-devel pulseaudio-libs-devel\n"
                    "Then delete the build directory and configure again: SDL caches what it found.")
            endif()
        endforeach()

        # --- Cameras and PipeWire: required, and checked against SDL's answer --
        #
        # goldberry-camera lists the cameras through SDL. V4L2 needs nothing but
        # the kernel's headers; PipeWire needs libpipewire-0.3's, and SDL compiles
        # its PipeWire audio and camera drivers from the one pkg-config check
        # (libpipewire-0.3 >= 0.3.44), loading the library at run time. Without
        # the headers both drop out and the configure succeeds: playback stays on
        # Pulse, which pipewire-pulse serves, but a camera only PipeWire serves
        # (a laptop's MIPI camera behind libcamera) is never listed. Fatal and not
        # waivable, as the audio drivers are, for the same reason: the release
        # container meets no other check.
        foreach(_sdl_driver IN ITEMS SDL_CAMERA_DRIVER_V4L2 SDL_CAMERA_DRIVER_PIPEWIRE SDL_AUDIO_DRIVER_PIPEWIRE)
            # `1` at the end: the `_DYNAMIC` names share the prefix.
            if(NOT _sdl_build_config_text MATCHES "\n#define ${_sdl_driver} 1")
                message(FATAL_ERROR
                    "SDL configured itself without ${_sdl_driver}:\n"
                    "  ${_sdl_build_config}\n"
                    "This libgoldberry would not list the cameras PipeWire serves.\n"
                    "  Debian/Ubuntu:       sudo apt install libpipewire-0.3-dev\n"
                    "  RHEL/Fedora/Alma:    sudo dnf install -y pipewire-devel\n"
                    "Then delete the build directory and configure again: SDL caches what it found.")
            endif()
        endforeach()

        # --- Two capabilities SDL's own answer is the *only* source for --------
        #
        # The three above are predicted by a pkg-config probe and confirmed here.
        # These two are read here and not predicted at all, which is a different
        # arrangement and a deliberate one: what SDL compiled is the fact.
        #
        # SDL_VIDEO_DRIVER_WAYLAND is decided by a single pkg_check_modules over
        # five specs in SDL's CheckWayland -- wayland-client, wayland-scanner,
        # wayland-egl, wayland-cursor and egl -- plus wayland-protocols and the
        # scanner *binary*. Lose any one and the entire Wayland driver is dropped
        # silently. A prediction of that would have to restate all seven
        # conditions, and a prediction narrower than what it predicts is worse
        # than none: under the all-of semantics Wayland needs, a probe that asked
        # for four of the five would report "available" on a machine where SDL
        # builds no Wayland driver, and the cross-check above would then fail a
        # build that was fine. So there is nothing to cross-check; SDL's answer is
        # the fact.
        #
        # HAVE_LIBDECOR_H is simpler and lands in the same place for a second
        # reason: `libdecor-devel` is in no repository the manylinux release
        # container has, so the honest report for that build is "it cannot" rather
        # than "install this" -- which is a capability and not a preflight error.
        foreach(_sdl_capability IN ITEMS SDL_VIDEO_DRIVER_WAYLAND HAVE_LIBDECOR_H)
            if(_sdl_build_config_text MATCHES "\n#define ${_sdl_capability}")
                set(_definitions ${GOLDBERRY_PLATFORM_DEFINITIONS})
                list(APPEND _definitions GOLDBERRY_PLATFORM_${_sdl_capability})
                set(GOLDBERRY_PLATFORM_DEFINITIONS "${_definitions}")
                message(STATUS "Goldberry desktop integration: SDL compiled in ${_sdl_capability}")
            else()
                # A warning rather than an error, and the message says what is
                # lost rather than what is missing -- because on the release
                # container neither package can be installed and the build must
                # still produce a library.
                message(WARNING
                    "Goldberry: SDL configured itself without ${_sdl_capability}:\n"
                    "  ${_sdl_build_config}\n"
                    "This libgoldberry will report the matching capability as absent through "
                    "Goldberry.capabilities(). For SDL_VIDEO_DRIVER_WAYLAND that means every "
                    "session falls back to X11 or XWayland, which resizes visibly worse "
                    "; for HAVE_LIBDECOR_H it means a Wayland window opens with no "
                    "titlebar and no resize edge.\n"
                    "  Debian/Ubuntu:       sudo apt install libwayland-dev wayland-protocols "
                    "libxkbcommon-dev libegl1-mesa-dev libdecor-0-dev\n"
                    "  RHEL/Fedora/Alma:    sudo dnf install -y wayland-devel wayland-protocols-devel "
                    "libxkbcommon-devel mesa-libEGL-devel libdecor-devel")
            endif()
        endforeach()
    else()
        # Not fatal: an upstream that moves its generated header is a broken
        # cross-check, not a broken library, and the capability bits still say
        # what the probe found.
        #
        # For the two capabilities read out of this file rather than predicted,
        # the consequence is stronger and is the right way round: they are
        # reported absent, because a build that could not read SDL's answer has
        # not earned the claim.
        message(WARNING
            "Goldberry: SDL's generated SDL_build_config.h was not found under "
            "${sdl3_BINARY_DIR}, so what SDL compiled in could not be cross-checked "
            "against this build's own probe, and the Wayland driver "
            "and window decorations are reported as absent.")
    endif()
endif()

if(NOT EXISTS "${md4c_SOURCE_DIR}/src/md4c.c")
    message(FATAL_ERROR
        "md4c was fetched but ${md4c_SOURCE_DIR}/src/md4c.c is not there.\n"
        "The shim compiles md4c's sources directly rather than linking its CMake "
        "targets, so a re-organised upstream tree is a build failure here rather "
        "than a missing symbol at load time.")
endif()

# Some upstreams must be compiled with DEFAULT symbol visibility.
#
# This is the export lesson in its third costume: a version script cannot
# promote a symbol that is already hidden. There, --exclude-libs,ALL did the
# hiding. Here it is the upstream headers, in two different ways.
#
# Blend2D:
#     #if !defined(BL_STATIC)
#       ... #define BL_API __attribute__((visibility("default")))
#     #endif
#     #ifndef BL_API
#       #define BL_API          <-- a static build gets nothing at all
#     #endif
#
# HarfBuzz, more bluntly still:
#     #ifndef HB_EXTERN
#     #define HB_EXTERN extern   <-- no visibility attribute, ever
#     #endif
#
# Neither decorates its API when built statically, so the
# CMAKE_CXX_VISIBILITY_PRESET=hidden set at the top of this file applies to
# every one of their functions. The failure is quiet and specific: the symbols
# link in perfectly well -- `-u` pulls each one out of its archive -- and arrive
# in libgoldberry.so as LOCAL, where nothing can call them. `nm -D` shows none
# of them while plain `nm` shows them all as lowercase `t`, and the exported
# count silently sits below the length of the export list.
#
# Yoga and SDL do not have this problem: YG_EXPORT and SDL_DECLSPEC are
# unconditionally visibility("default"), static build or not.
#
# Turning visibility back on for these targets does NOT leak their internals:
# the version script's `local: *` still hides everything that is not on the
# export list, which is the same argument as before. asmjit is compiled
# into the blend2d target rather than linked, so it is covered with it.
foreach(_target IN ITEMS blend2d harfbuzz)
    if(NOT TARGET ${_target})
        message(FATAL_ERROR
            "Expected a target named `${_target}`. Without it the visibility fix "
            "below does not apply and its symbols fail to export -- silently, as "
            "local symbols.")
    endif()
    set_target_properties(${_target} PROPERTIES
        C_VISIBILITY_PRESET default
        CXX_VISIBILITY_PRESET default
        VISIBILITY_INLINES_HIDDEN OFF)
endforeach()


# ============================================================================
# The one artifact
#
# goldberry_shim.c holds only what cannot live on the Java side, which its own
# header lists: the ABI probe, the layout table that is the safety
# argument for hand-written bindings, the capability word, the measure-callback
# probe, and Markdown's encoded event stream. Everything else crosses the
# boundary through FFM downcalls.
# ============================================================================
add_library(goldberry SHARED goldberry_shim.c)

# md4c's two translation units, compiled into the shim rather than linked as a
# library (see its FetchContent block above). `entity.c` is the HTML5 named
# entity table -- 2125 names -- which `goldberry_md_entity` hands to Java rather
# than Java carrying a second copy of it.
#
# Hidden visibility and no export-list entry of their own: nothing in Java binds
# `md_parse` directly. The four `goldberry_md_*` functions are the whole surface,
# because a document's event stream crosses the boundary as one buffer rather
# than as thousands of upcalls: the hot path does not cross FFM.
target_sources(goldberry PRIVATE
    "${md4c_SOURCE_DIR}/src/md4c.c"
    "${md4c_SOURCE_DIR}/src/entity.c")
target_include_directories(goldberry PRIVATE "${md4c_SOURCE_DIR}/src")

# What the probe above found, compiled into the library so it can be asked.
# Empty on macOS and Windows, where the shim needs
# no flag: every one of these is a system framework there rather than an optional
# third-party header, and `goldberry_platform_capabilities` says so itself.
target_compile_definitions(goldberry PRIVATE ${GOLDBERRY_PLATFORM_DEFINITIONS})

set_target_properties(goldberry PROPERTIES
    C_VISIBILITY_PRESET hidden
    OUTPUT_NAME goldberry)

# The shim includes upstream headers to compute sizeof/offsetof, so it needs the
# include paths -- but only PRIVATE ones. No upstream header is part of
# Goldberry's interface.
# Target names confirmed against the pinned revisions. Blend2D's is lowercase --
# `Blend2D::Blend2D` does not exist, whatever the project's own capitalisation
# suggests.
target_link_libraries(goldberry PRIVATE
    blend2d::blend2d
    yogacore
    # Before `harfbuzz`: it links it, and a static link line is read left to
    # right.
    harfbuzz-subset
    harfbuzz
    SDL3::SDL3-static
    # The demuxer first: it links `webp`, and a static link line is read left to
    # right.
    webpdemux
    webp)

# The one translation unit that reads SDL's private state: on Wayland, the seat
# a drag out starts from (`goldberry_wayland_drag_origin`, ABI 28). It is
# compiled with SDL's own private include directories and definitions, so it
# sees SDL's structs as SDL itself was compiled to see them, and an object
# library keeps those directories off the shim's other sources. It compiles
# on every platform: off Wayland the function is a stub answering false, as the
# export list is one list for all of them.
add_library(goldberry_sdl_private OBJECT goldberry_sdl_wayland.c)
target_include_directories(goldberry_sdl_private PRIVATE
    "$<TARGET_PROPERTY:SDL3-static,INCLUDE_DIRECTORIES>")
target_compile_definitions(goldberry_sdl_private PRIVATE
    "$<TARGET_PROPERTY:SDL3-static,COMPILE_DEFINITIONS>")
set_target_properties(goldberry_sdl_private PROPERTIES
    C_VISIBILITY_PRESET hidden
    POSITION_INDEPENDENT_CODE ON)
# Built after SDL, whose generated headers (the build config and the Wayland
# protocol headers) it includes.
add_dependencies(goldberry_sdl_private SDL3-static)
target_sources(goldberry PRIVATE $<TARGET_OBJECTS:goldberry_sdl_private>)

# ============================================================================
# Exported surface
#
# Goldberry calls upstream functions -- SDL_Init, hb_shape, YGNodeNew -- directly
# through FFM downcalls, with no C glue in between. For that to work each
# bound symbol has to be an exported dynamic symbol of libgoldberry. But
# everything is built with hidden visibility, and the upstream archives are
# statically linked, so by default those symbols are both hidden and dropped by
# the linker as unreferenced.
#
# exports/goldberry.symbols is the single, explicit list of what crosses the
# boundary. For each symbol the build does two things: forces the linker to pull
# it out of its static archive (-u), and marks it exported in the platform's own
# dialect. Nothing else escapes -- an app embedding its own SDL or HarfBuzz sees
# no collision with ours.
#
# A narrow, enumerable export list is only possible because the bindings are
# hand-written. A generated whole-header surface could not be listed.
# https://goldberry.dev/docs/contributing/repository.html#the-export-list-and-the-layout-probe
# ============================================================================
set(_symbols_file "${CMAKE_CURRENT_SOURCE_DIR}/exports/goldberry.symbols")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${_symbols_file}")
file(STRINGS "${_symbols_file}" _symbol_lines)
set(GOLDBERRY_EXPORTED_SYMBOLS "")
foreach(_line IN LISTS _symbol_lines)
    string(STRIP "${_line}" _line)
    if(_line STREQUAL "" OR _line MATCHES "^#")
        continue()
    endif()
    # Anything surviving the comment filter must be a C identifier. Without this
    # check, junk reaches the linker as `-u <junk>` and fails much later with a
    # version-script syntax error that names neither this file nor the offending
    # line. file(STRINGS) splitting a comment on a non-ASCII byte is exactly how
    # that happened once.
    if(NOT _line MATCHES "^[A-Za-z_][A-Za-z0-9_]*$")
        message(FATAL_ERROR
            "exports/goldberry.symbols: '${_line}' is not a valid symbol name.\n"
            "Every non-comment line must be a C identifier. If this looks like part "
            "of a comment, the comment probably contains a non-ASCII character.")
    endif()
    list(APPEND GOLDBERRY_EXPORTED_SYMBOLS "${_line}")
endforeach()
list(LENGTH GOLDBERRY_EXPORTED_SYMBOLS _symbol_count)
message(STATUS "Goldberry exports ${_symbol_count} native symbols")

set_property(TARGET goldberry APPEND PROPERTY LINK_DEPENDS "${_symbols_file}")

# Force each exported symbol to be linked in even though the shim never
# references it. Without this the static archives contribute nothing.
#
# Three dialects, because each native toolchain spells this differently -- and
# Mach-O needs the leading underscore that ELF does not.
#
# MSVC's go in a GENERATED SOURCE FILE rather than on the link line, as
# `#pragma comment(linker, ...)` directives, and the reason is a hard limit
# rather than tidiness. There are 253 of them; at `/INCLUDE:` plus a
# name each they are 7.7 KB of an 8.5 KB link line, and Ninja runs the link
# through `cmd.exe /C`, which refuses anything over 8191 characters. It fails
# as "The command line is too long" with no mention of what was too long.
#
# NOT a response file, which was the obvious answer and is wrong: RESPONSE
# FILES DO NOT NEST. The Visual Studio generator already passes the whole link
# through one of MSBuild's, so an `@file` inside it is never expanded and
# link.exe reads it as the name of a file to link:
#
#   LINK : fatal error LNK1104: cannot open file '@...\goldberry.force'
#
# That is the same disagreement between the two generators as the original
# bug, in the other direction -- Ninja was happy with the `@file` and MSBuild
# was not. A pragma satisfies both because it is not on a command line at all:
# the compiler writes each directive into the object's `.drectve` section, and
# the linker reads them from there whatever spawned it.
if(MSVC)
    set(_force_source "${CMAKE_BINARY_DIR}/goldberry_force.c")
    set(_force_block
        "// Generated by CMake from exports/goldberry.symbols -- do not edit.\n"
        "//\n"
        "// One linker directive per exported symbol, so that the static archives\n"
        "// contribute it even though no Goldberry source names it.\n\n")
    foreach(_symbol IN LISTS GOLDBERRY_EXPORTED_SYMBOLS)
        list(APPEND _force_block "#pragma comment(linker, \"/INCLUDE:${_symbol}\")\n")
    endforeach()
    string(JOIN "" _force_text ${_force_block})
    file(WRITE "${_force_source}" "${_force_text}")
    target_sources(goldberry PRIVATE "${_force_source}")
else()
    foreach(_symbol IN LISTS GOLDBERRY_EXPORTED_SYMBOLS)
        if(CMAKE_SYSTEM_NAME STREQUAL "Darwin")
            target_link_options(goldberry PRIVATE "LINKER:-u,_${_symbol}")
        else()
            target_link_options(goldberry PRIVATE "LINKER:-u,${_symbol}")
        endif()
    endforeach()
endif()

if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    # The `local: *` clause is what hides everything not listed. It is also
    # sufficient: --exclude-libs,ALL used to be here as belt-and-braces and had to
    # go, because it does not merely hide archive symbols by default -- it forces
    # them local, and a version script cannot promote a symbol the linker has
    # already been told to hide. With it in place, SDL_Init was pulled into the
    # library by -u, occupied its four megabytes, and was not exported: `nm -D`
    # reported goldberry's own four symbols and nothing else.
    #
    # That went unnoticed while every exported symbol came from goldberry_shim.c,
    # which is an object file rather than an archive member. SDL3 is the first
    # upstream symbol on the list, and it found the flaw immediately.
    set(_version_script "${CMAKE_BINARY_DIR}/goldberry.map")
    string(JOIN ";\n    " _sym_block ${GOLDBERRY_EXPORTED_SYMBOLS})
    file(WRITE "${_version_script}" "GOLDBERRY_0 {\n  global:\n    ${_sym_block};\n  local:\n    *;\n};\n")
    target_link_options(goldberry PRIVATE
        "LINKER:--version-script=${_version_script}"
        "LINKER:--no-undefined")

elseif(CMAKE_SYSTEM_NAME STREQUAL "Darwin")
    # Mach-O symbols carry a leading underscore.
    set(_export_list "${CMAKE_BINARY_DIR}/goldberry.exported_symbols")
    set(_macho_syms "")
    foreach(_symbol IN LISTS GOLDBERRY_EXPORTED_SYMBOLS)
        string(APPEND _macho_syms "_${_symbol}\n")
    endforeach()
    file(WRITE "${_export_list}" "${_macho_syms}")
    target_link_options(goldberry PRIVATE
        "LINKER:-exported_symbols_list,${_export_list}"
        "LINKER:-dead_strip")

elseif(CMAKE_SYSTEM_NAME STREQUAL "Windows")
    # A .def is the only way to export symbols that live in a static archive
    # rather than in this project's own sources -- __declspec(dllexport) cannot
    # reach them.
    set(_def_file "${CMAKE_BINARY_DIR}/goldberry.def")
    string(JOIN "\n    " _def_block ${GOLDBERRY_EXPORTED_SYMBOLS})
    file(WRITE "${_def_file}" "LIBRARY goldberry\nEXPORTS\n    ${_def_block}\n")
    if(MSVC)
        target_link_options(goldberry PRIVATE "/DEF:${_def_file}")
    else()
        target_link_options(goldberry PRIVATE "${_def_file}")
    endif()
endif()

install(TARGETS goldberry
    RUNTIME DESTINATION lib     # Windows DLLs land beside the others on purpose:
    LIBRARY DESTINATION lib     # NativeLibrary looks in one place per target.
    ARCHIVE DESTINATION lib)

include("${CMAKE_CURRENT_LIST_DIR}/../../../../cmake/static_archive.cmake")
if(GOLDBERRY_STATIC_ARCHIVES)
    # WebP pulls in SharpYUV transitively. SDL's private object is a source of the shared target.
    get_target_property(_core_archives goldberry LINK_LIBRARIES)
    if(APPLE)
        set(_desktop_libraries iconv objc)
        foreach(framework IN ITEMS CoreMedia CoreVideo Cocoa UniformTypeIdentifiers IOKit ForceFeedback
                Carbon CoreAudio AudioToolbox AVFoundation CoreGraphics Foundation GameController Metal
                QuartzCore CoreHaptics)
            list(APPEND _desktop_libraries "-framework ${framework}")
        endforeach()
    else()
        # AsmJit's shm_open and shm_unlink come from librt on the glibc 2.28 baseline.
        set(_desktop_libraries m pthread ${CMAKE_DL_LIBS} rt)
    endif()
    goldberry_static_archive(goldberry goldberry core 30 "${GOLDBERRY_EXPORTED_SYMBOLS}"
        "${_desktop_libraries}" goldberry_sdl_private ${_core_archives} sharpyuv)
endif()


# ============================================================================
# libgoldberry-webview -- the engine behind `web-view`
#
# The second artifact, and the only one an installation is allowed not to have.
#
# It is separate for one reason, and the reason is load time rather than size:
# the engine is the desktop's own, so linking it into libgoldberry would put GTK
# and WebKit in that library's DT_NEEDED. Every Goldberry application on Linux
# would then require them to start -- including the overwhelming majority that
# never open a page -- and one on a machine without them would fail to load the
# toolkit at all rather than fail to open a web view.
#
# Nothing links against this. Java opens it on demand through
# `WebviewLibrary`, and where it is absent `Capability.WEB_VIEW` is not reported
# and `WebViews.open` answers empty -- the same shape `Host.tray` has for a
# desktop with no notification area.
#
# It is also the one place in this build where a missing dependency is NOT a
# failure. Everything else here is required, because a toolkit that silently
# drops its text shaping is the bug the capability word exists about; a web view is a
# feature an application opts into by calling for it, so a build without WebKit's
# headers produces one library instead of two and says so.
# ============================================================================

set(GOLDBERRY_WEBVIEW_AVAILABLE OFF)

if(CMAKE_SYSTEM_NAME STREQUAL "Linux" OR CMAKE_SYSTEM_NAME STREQUAL "FreeBSD")
    # The GTK3 pairing FIRST, which is the reverse of webview's own CMake and of
    # every upstream recommendation. It is not a preference; it is a constraint,
    # and it was paid for with a SIGSEGV.
    #
    # GObject's type registry is process-global, and gdk-3 and gdk-4 both register
    # a type called `GdkDisplayManager`. Two GTK majors in one process therefore
    # kill it: the second registration returns 0, g_once_init_leave_pointer
    # asserts, and gtk_init_check dereferences NULL.
    #
    # A Goldberry process is ALREADY a GTK 3 process whenever it shows a tray
    # icon, because SDL's Linux tray is libayatana-appindicator and that links
    # libgtk-3. `tray-icon` is an ordinary part of the catalog, so
    # the toolkit cannot be a GTK 4 process on Linux -- and a web view built
    # against webkitgtk-6.0 makes it one the first time a page is opened.
    #
    # So: webkit2gtk-4.1, which is WebKitGTK on GTK 3, sharing the one libgtk-3
    # the tray already mapped. 6.0 stays in the list because a build with no 4.1
    # available is better off with a web view that works in the (common) case of
    # an application that shows no tray -- and the shim refuses at run time
    # rather than crashing when it finds the other major already loaded.
    #
    # The header picks its platform backend by itself and reads the WebKit version
    # out of the headers it was given, so choosing the pkg-config module is the
    # whole of the choice.
    find_package(PkgConfig QUIET)
    if(PkgConfig_FOUND)
        pkg_search_module(GOLDBERRY_WEBKITGTK IMPORTED_TARGET webkit2gtk-4.1 webkitgtk-6.0)
        if(GOLDBERRY_WEBKITGTK_FOUND)
            if("${GOLDBERRY_WEBKITGTK_MODULE_NAME}" STREQUAL "webkitgtk-6.0")
                pkg_check_modules(GOLDBERRY_GTK IMPORTED_TARGET gtk4)
            else()
                pkg_check_modules(GOLDBERRY_GTK IMPORTED_TARGET gtk+-3.0)
            endif()
            if(GOLDBERRY_GTK_FOUND)
                set(GOLDBERRY_WEBVIEW_AVAILABLE ON)
            endif()
        endif()
    endif()
elseif(CMAKE_SYSTEM_NAME STREQUAL "Darwin")
    # WKWebView is a system framework, and its headers are in the SDK that every
    # Xcode installs. There is nothing to probe for and nothing to fetch.
    set(GOLDBERRY_WEBVIEW_AVAILABLE ON)
    set(GOLDBERRY_WEBVIEW_ENGINE "WKWebView")
elseif(CMAKE_SYSTEM_NAME STREQUAL "Windows")
    # WebView2 is two things with one name, and conflating them is what broke the
    # Windows leg of snapshot run 25. The *runtime* is Edge and ships
    # with the OS -- which is what the line that used to stand here said, and it
    # is true. The *SDK header* does not: `WebView2.h` is delivered only in the
    # Microsoft.Web.WebView2 NuGet package, and `webview.h` includes it by name.
    # A runner with Edge installed and no package therefore fails to compile:
    #
    #   webview.h(2788,10): error C1083: Cannot open include file: 'WebView2.h'
    #
    # webview's own CMake downloads that package. This build does not use it --
    # SOURCE_SUBDIR above names a directory that does not exist, for the reasons
    # given there -- so the download belongs here.
    #
    # HEADERS ONLY, which is the same shape as Linux: nothing out of the package
    # is linked and nothing out of it is shipped. webview's built-in loader
    # resolves `WebView2Loader.dll` with LoadLibrary at run time, against the
    # Edge that is already on the machine.
    if(NOT GOLDBERRY_WEBVIEW2_INCLUDE_DIR)
        # A URL rather than a git ref, and deliberately no URL_HASH: a NuGet
        # version is immutable by NuGet's own policy -- a package cannot be
        # republished under a version it has already used -- which makes this a
        # stronger pin than the git *tags* every other upstream here is fetched
        # by, and those carry no hash either.
        #
        # DOWNLOAD_NAME because the URL's last component is a bare version with
        # no extension, and CMake will not extract an archive whose name gives it
        # no format to extract. SOURCE_SUBDIR for md4c's reason: the package is a
        # pile of headers with no CMake project in it, and MakeAvailable must
        # populate it without trying to add_subdirectory anything.
        FetchContent_Declare(mswebview2
            URL "https://www.nuget.org/api/v2/package/Microsoft.Web.WebView2/${GOLDBERRY_WEBVIEW2_REF}"
            DOWNLOAD_NAME "microsoft-web-webview2-${GOLDBERRY_WEBVIEW2_REF}.zip"
            DOWNLOAD_EXTRACT_TIMESTAMP TRUE
            SOURCE_SUBDIR do-not-add-this-subdirectory)
        FetchContent_MakeAvailable(mswebview2)

        # A cache variable, so `-DGOLDBERRY_WEBVIEW2_INCLUDE_DIR=<path>` skips the
        # download entirely for a machine that already has the SDK installed.
        find_path(GOLDBERRY_WEBVIEW2_INCLUDE_DIR WebView2.h
            PATHS "${mswebview2_SOURCE_DIR}/build/native/include"
            NO_DEFAULT_PATH
            DOC "The directory holding WebView2.h -- the Microsoft WebView2 SDK headers")
    endif()

    # Not fatal when the package yields no header, which is this section's rule
    # everywhere: a web view is a feature an application opts into, so a layout
    # change at Microsoft's end must cost the second library rather than the
    # whole native build.
    if(GOLDBERRY_WEBVIEW2_INCLUDE_DIR)
        set(GOLDBERRY_WEBVIEW_AVAILABLE ON)
        set(GOLDBERRY_WEBVIEW_ENGINE "WebView2 SDK ${GOLDBERRY_WEBVIEW2_REF}")
    else()
        # One quoted argument, spanning lines. Two would be a CMake *list*, and
        # the reason would reach the reader with a semicolon in the middle of it.
        set(GOLDBERRY_WEBVIEW_UNAVAILABLE_REASON
            "the Microsoft.Web.WebView2 package was fetched but holds no WebView2.h. \
Point -DGOLDBERRY_WEBVIEW2_INCLUDE_DIR at an installed SDK to build it.")
    endif()
endif()

if(NOT GOLDBERRY_WEBVIEW_AVAILABLE)
    if(NOT GOLDBERRY_WEBVIEW_UNAVAILABLE_REASON)
        set(GOLDBERRY_WEBVIEW_UNAVAILABLE_REASON
            "no WebKitGTK development headers. Install libwebkitgtk-6.0-dev \
(Debian/Ubuntu) or webkitgtk6.0-devel (RHEL/Fedora) to build it.")
    endif()
    message(STATUS
        "Goldberry web view: OFF -- ${GOLDBERRY_WEBVIEW_UNAVAILABLE_REASON} "
        "libgoldberry-webview will not be built and `web-view` will report itself "
        "unavailable at run time.")
else()
    if(NOT GOLDBERRY_WEBVIEW_ENGINE)
        set(GOLDBERRY_WEBVIEW_ENGINE "${GOLDBERRY_WEBKITGTK_MODULE_NAME}")
    endif()
    message(STATUS "Goldberry web view: ON (${GOLDBERRY_WEBVIEW_ENGINE})")

    add_library(goldberry-webview SHARED goldberry_webview.cc)

    # The implementation lives in the header, so this is the only translation
    # unit and there is nothing of webview's to link.
    target_include_directories(goldberry-webview PRIVATE "${webview_SOURCE_DIR}/core/include")

    set_target_properties(goldberry-webview PROPERTIES
        # The shim marks each exported function with GOLDBERRY_WEBVIEW_EXPORT.
        CXX_VISIBILITY_PRESET default
        OUTPUT_NAME goldberry-webview)

    if(CMAKE_SYSTEM_NAME STREQUAL "Linux" OR CMAKE_SYSTEM_NAME STREQUAL "FreeBSD")
        # A newer compiler can emit C++ runtime calls absent from the target sysroot.
        target_link_options(goldberry-webview PRIVATE "LINKER:--no-undefined")
        if(GOLDBERRY_WEBVIEW_SYSROOT)
            # Only this target needs the newer host's GTK SDK alongside the release libc.
            set(_root "${GOLDBERRY_WEBVIEW_SYSROOT}")
            set(_arch "${CMAKE_LIBRARY_ARCHITECTURE}")
            if(NOT EXISTS "${_root}/lib/${_arch}/libc-2.28.so"
                    OR NOT EXISTS "${_root}/usr/lib/gcc/${_arch}/8/libstdc++.so")
                message(FATAL_ERROR "Incomplete glibc 2.28 WebView sysroot for ${_arch}")
            endif()
            target_compile_options(goldberry-webview PRIVATE
                "--sysroot=${_root}" -nostdinc++
                "-isystem${_root}/usr/include/c++/8"
                "-isystem${_root}/usr/include/${_arch}/c++/8"
                "-isystem${_root}/usr/include/c++/8/backward"
                "-idirafter/usr/include/${_arch}" -idirafter/usr/include)
            target_link_options(goldberry-webview PRIVATE
                "--sysroot=${_root}" "-B${_root}/usr/lib/${_arch}/"
                "-L${_root}/usr/lib/gcc/${_arch}/8"
                "-L${_root}/usr/lib/${_arch}" "-L${_root}/lib/${_arch}")
        endif()
        # X11 as well as GTK: embedding a page is XReparentWindow, which is
        # Xlib's rather than GDK's. gdk-x11 would pull it in anyway,
        # but a link line that states what the source calls is one that keeps
        # working when a dependency stops re-exporting something.
        pkg_check_modules(GOLDBERRY_X11 IMPORTED_TARGET x11)
        target_link_libraries(goldberry-webview PRIVATE
            PkgConfig::GOLDBERRY_WEBKITGTK
            PkgConfig::GOLDBERRY_GTK
            PkgConfig::GOLDBERRY_X11
            dl)
    elseif(CMAKE_SYSTEM_NAME STREQUAL "Darwin")
        target_link_libraries(goldberry-webview PRIVATE
            "-framework WebKit"
            "-framework Cocoa")
        # The cookie store answers through a completion block, and the shim is
        # C++. Apple's Clang has blocks on by default; said here so that a
        # different default is a compile error rather than a guess.
        target_compile_options(goldberry-webview PRIVATE -fblocks)
    elseif(CMAKE_SYSTEM_NAME STREQUAL "Windows")
        # The SDK headers found above. An include directory and no library: the
        # six below are Windows' own, and `WebView2Loader.dll` is opened by name
        # at run time rather than linked.
        target_include_directories(goldberry-webview PRIVATE "${GOLDBERRY_WEBVIEW2_INCLUDE_DIR}")
        target_link_libraries(goldberry-webview PRIVATE advapi32 ole32 shell32 shlwapi user32 version)
    endif()

    install(TARGETS goldberry-webview
        RUNTIME DESTINATION lib
        LIBRARY DESTINATION lib
        ARCHIVE DESTINATION lib)

    if(GOLDBERRY_STATIC_ARCHIVES)
        set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/goldberry_webview.cc")
        file(STRINGS goldberry_webview.cc _exports REGEX "^GOLDBERRY_WEBVIEW_EXPORT ")
        set(_webview_symbols "")
        foreach(declaration IN LISTS _exports)
            if(NOT declaration MATCHES "(goldberry_webview_[a-z_]+)\\(")
                message(FATAL_ERROR "Unrecognized WebView export: ${declaration}")
            endif()
            list(APPEND _webview_symbols "${CMAKE_MATCH_1}")
        endforeach()
        get_target_property(_webview_libraries goldberry-webview LINK_LIBRARIES)
        goldberry_static_archive(goldberry-webview goldberry-webview webview 9
            "${_webview_symbols}" "${_webview_libraries}")
    endif()
endif()
