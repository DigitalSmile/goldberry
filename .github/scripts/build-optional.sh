#!/usr/bin/env bash
set -euo pipefail

usage() {
    echo "Usage: $0 <html|media|vector> <linux-x64|linux-aarch64|macos-aarch64|windows-x64>" >&2
    echo "Windows builds Media and Vector in MSYS2. Only HTML uses this script on Windows." >&2
    exit 2
}

[[ $# == 2 ]] || usage
module=$1
target=$2
case "$target" in
    linux-x64|linux-aarch64|macos-aarch64) ;;
    windows-x64) [[ $module == html ]] || usage ;;
    *) usage ;;
esac

case "$module" in
    html)
        # Keep the default generator for Xcode tools and Visual Studio.
        configure=(-S optional/html/src/main/cmake -B build/html-native)
        if [[ $target == linux-* ]]; then
            configure+=(-G Ninja)
        fi
        cmake "${configure[@]}" -DCMAKE_BUILD_TYPE=Release
        cmake --build build/html-native --config Release --parallel
        cmake --install build/html-native --config Release --component litehtml_adapter --prefix build/html-install
        exit 0
        ;;
    media) deps=GOLDBERRY_MEDIA_DEPS_DIR ;;
    vector) deps=GOLDBERRY_VECTOR_DEPS_DIR ;;
    *) usage ;;
esac

cmake -S "optional/$module/src/main/cmake" -B "build/$module" \
    -G Ninja -DCMAKE_BUILD_TYPE=Release \
    "-DCMAKE_INSTALL_PREFIX=$PWD/build/$module-install" \
    "-DGOLDBERRY_TARGET_ID=$target" \
    "-D$deps=$PWD/optional/$module/.deps/$target"
cmake --build "build/$module" --target install
