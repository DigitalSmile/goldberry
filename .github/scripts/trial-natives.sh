#!/usr/bin/env bash
# Build independent libraries concurrently on one runner. Only stage their release payloads.
set -eo pipefail
: "${TARGET:?missing runner target}"
work=${TRIAL_WORK:-"$PWD/build/trial-native"}
artifacts=${TRIAL_ARTIFACTS:-"$PWD/build/trial-local"}
mkdir -p "$work"
export CMAKE_BUILD_PARALLEL_LEVEL=2

parallel() {
  local pids=() task pid status=0
  for task in "$@"; do "$task" & pids+=("$!"); done
  for pid in "${pids[@]}"; do wait "$pid" || status=1; done
  return "$status"
}

# Linux containers run as root. A restored checkout is owned by the runner.
trust_restored_sources() {
  local src
  for src in "$work"/deps/*/*-src; do
    if [[ -d "$src/.git" ]]; then git config --global --add safe.directory "$src"; fi
  done
}

stage() {
  local dir="$artifacts/$1/$TARGET"
  shift
  mkdir -p "$dir"
  cp -R "$@" "$dir/"
}

core() {
  local compiler=() lib="$work/core-install/lib"
  if [[ "$TARGET" == windows-x64 ]]; then
    local cl
    cl=$(cygpath -am "$(command -v cl.exe)")
    compiler=("-DCMAKE_C_COMPILER=$cl" "-DCMAKE_CXX_COMPILER=$cl")
  fi
  cmake -S native/libgoldberry/src/main/cmake -B "$work/core" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_INSTALL_PREFIX="$work/core-install" -DGOLDBERRY_TARGET_ID="$TARGET" \
    -DFETCHCONTENT_BASE_DIR="$work/deps/core" "${compiler[@]}"
  cmake --build "$work/core" --target install
  case "$TARGET" in
    linux-*) stage native "$lib/libgoldberry.so" ;;
    windows-x64) stage native "$lib"/{goldberry,goldberry-webview}.dll ;;
    macos-aarch64)
      stage native "$lib"/{libgoldberry,libgoldberry-webview}.dylib
      otool -L "$lib/libgoldberry-webview.dylib" | grep 'WebKit.framework'
      local dylib minos
      for dylib in "$lib"/*.dylib; do
        minos=$(otool -l "$dylib" | awk '/LC_BUILD_VERSION/{build=1} build && $1=="minos"{print $2; build=0}')
        test "$minos" = "$MACOSX_DEPLOYMENT_TARGET"
      done ;;
  esac
}

optional() {
  local module=$1 upper=$2 args=()
  if [[ "$TARGET" == windows-x64 ]]; then
    args+=(-DCMAKE_C_COMPILER=gcc -DCMAKE_CXX_COMPILER=g++)
    if [[ "$module" == media ]]; then args+=(-DGOLDBERRY_SH=/usr/bin/sh -DGOLDBERRY_MAKE=/usr/bin/make); fi
  fi
  cmake -S "optional/$module/src/main/cmake" -B "$work/$module" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$work/$module-install" \
    "-DGOLDBERRY_${upper}_DEPS_DIR=$work/deps/$module" -DGOLDBERRY_TARGET_ID="$TARGET" "${args[@]}"
  cmake --build "$work/$module" --target install
  stage "$module-natives" "$work/$module-install/lib/."
}

media() { optional media MEDIA; }
vector() { optional vector VECTOR; }

html() {
  local generator=()
  if [[ "$TARGET" != windows-x64 ]]; then generator=(-G Ninja); fi
  cmake -S optional/html/src/main/cmake -B "$work/html" "${generator[@]}" -DCMAKE_BUILD_TYPE=Release \
    -DFETCHCONTENT_BASE_DIR="$work/deps/html"
  cmake --build "$work/html" --config Release
  cmake --install "$work/html" --config Release --component litehtml_adapter --prefix "$work/html-install"
  stage html-natives "$work/html-install/lib/."
}

case "$1" in
  manylinux)
    origin=()
    for attempt in 1 2 3; do
      dnf install -y "${origin[@]}" git make nasm libxml2-devel wayland-devel wayland-protocols-devel \
        libX11-devel libxcb-devel libXext-devel libXrandr-devel libXcursor-devel \
        libXi-devel libXfixes-devel libXtst-devel libXScrnSaver-devel libxkbcommon-devel \
        libxkbfile-devel alsa-lib-devel pulseaudio-libs-devel pipewire-devel \
        dbus-devel systemd-devel ibus-devel && break
      [[ "$attempt" -lt 3 ]] || exit 1
      dnf clean metadata
      if [[ "$attempt" == 2 ]]; then
        base=https://repo.almalinux.org/almalinux/$(rpm -E %rhel)
        for repo in baseos:BaseOS appstream:AppStream powertools:PowerTools; do
          origin+=("--setopt=${repo%%:*}.mirrorlist=" "--setopt=${repo%%:*}.baseurl=$base/${repo#*:}/$(uname -m)/os/")
        done
      fi
      sleep 30
    done
    export PATH="/opt/python/cp312-cp312/bin:$PATH"
    pip install cmake ninja meson
    trust_restored_sources
    parallel core media vector html
    for family in native media-natives vector-natives html-natives; do
      for lib in "$artifacts/$family/$TARGET/"*.so; do
        [[ "$lib" != */libgoldberry-webview.so ]] || continue
        newest=$(objdump -T "$lib" | grep -o 'GLIBC_[0-9.]*' | sort -V | tail -1)
        test -n "$newest"
        test "$(printf '%s\n' "$newest" GLIBC_2.28 | sort -V | tail -1)" = GLIBC_2.28
      done
    done ;;
  webview)
    export DEBIAN_FRONTEND=noninteractive
    apt-get update
    apt-get install -y --no-install-recommends ca-certificates git build-essential pkg-config python3-pip \
      binutils libx11-dev libxext-dev libxrandr-dev libxcursor-dev libxi-dev libxfixes-dev \
      libxss-dev libxtst-dev libwayland-dev wayland-protocols libdecor-0-dev libxkbcommon-dev \
      libegl1-mesa-dev libgles2-mesa-dev libasound2-dev libpulse-dev libpipewire-0.3-dev \
      libdbus-1-dev libudev-dev libibus-1.0-dev libwebkit2gtk-4.1-dev
    pip3 install cmake ninja
    trust_restored_sources
    cmake -S native/libgoldberry/src/main/cmake -B "$work/webview" -G Ninja \
      -DCMAKE_BUILD_TYPE=Release -DGOLDBERRY_TARGET_ID="$TARGET" -DFETCHCONTENT_BASE_DIR="$work/deps/webview"
    cmake --build "$work/webview" --target goldberry-webview
    objdump -p "$work/webview/libgoldberry-webview.so" | grep 'NEEDED.*libwebkit2gtk-4.1.so.0'
    stage native "$work/webview/libgoldberry-webview.so" ;;
  windows)
    # Core and HTML use MSVC. The codecs and ThorVG use MSYS2's UCRT64 tools.
    codecs() {
      MSYSTEM=UCRT64 CHERE_INVOKING=1 MSYS2_PATH_TYPE=minimal "$(cygpath -u "$MSYS2_LOCATION")/usr/bin/bash.exe" \
        -lc 'bash .github/scripts/trial-natives.sh codecs'
    }
    parallel core html codecs ;;
  codecs)
    if [[ "$TARGET" == windows-x64 ]]; then git config --global core.autocrlf false; fi
    parallel media vector ;;
  macos) parallel core media vector html ;;
  *) echo "Unknown native build: $1" >&2; exit 2 ;;
esac
