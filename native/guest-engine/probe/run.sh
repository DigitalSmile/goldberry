#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 0 && $# != 2 && $# != 3 ]]; then
    echo "Usage: $0 [<engine-build-dir> <reims-pc-bios-dir> [<virt.bin>]]" >&2
    exit 2
fi
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 25 installation}"
source_dir=$(cd "$(dirname "$0")" && pwd)
scratch=$(mktemp -d "${TMPDIR:-/tmp}/goldberry-engine-test.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
if [[ $# -ge 2 ]]; then
    build=$(cd "$1" && pwd)
    bios=$(cd "$2" && pwd)
    cp "$bios/bios-256k.bin" "$bios/kvmvapic.bin" "$scratch/"
    if [[ $# == 3 ]]; then
        cp "$3" "$scratch/virt.bin"
        set -- both
    else
        set -- pc
    fi
    nasm -f bin "$source_dir/boot.asm" -o "$scratch/boot.img"
fi

# ProcessBuilder and the Java launcher use the native locale for argv.
case "$(uname -s)" in
    Darwin)
        export LC_ALL=en_US.UTF-8
        suffix=dylib
        flags=(-dynamiclib -o "$scratch/libfixture.dylib") ;;
    Linux)
        export LC_ALL=C.UTF-8
        suffix=so
        flags=(-shared -fPIC -o "$scratch/libfixture.so") ;;
    *) echo "This probe requires Linux or macOS" >&2; exit 2 ;;
esac
if [[ $# != 0 ]]; then
    for tool in qemu-img qemu-system-x86_64 qemu-system-aarch64; do
        library="lib$tool.$suffix"
        ln -s "$build/$library" "$scratch/$library"
    done
fi
"${CC:-cc}" "${flags[@]}" "$source_dir/src/test/fixture.c"
"$JAVA_HOME/bin/javac" --release 25 -Xlint:all -Werror -d "$scratch" \
    "$source_dir"/src/main/java/dev/goldberry/guest/probe/*.java \
    "$source_dir"/src/main/java/dev/goldberry/guest/probe/*/*.java \
    "$source_dir"/src/test/java/dev/goldberry/guest/probe/*.java \
    "$source_dir"/src/test/java/dev/goldberry/guest/probe/linux/*.java
(
    cd "$scratch"
    if [[ $(uname -sm) == "Linux x86_64" ]]; then
        "$JAVA_HOME/bin/java" --enable-native-access=ALL-UNNAMED -cp . dev.goldberry.guest.probe.linux.NoCloudSeedTest
        "$JAVA_HOME/bin/java" --enable-native-access=ALL-UNNAMED -cp . dev.goldberry.guest.probe.linux.LinuxImageTest
    fi
    # Reproduce the marker inherited from a packaged Linux launcher.
    _JPACKAGE_LAUNCHER=0 "$JAVA_HOME/bin/java" -cp . dev.goldberry.guest.probe.EngineWorkerTest "$@"
)
