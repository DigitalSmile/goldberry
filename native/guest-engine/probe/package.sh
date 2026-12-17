#!/usr/bin/env bash
# Build a private app image. No install, publication or changes to the host JDK.
set -euo pipefail

if [[ $# != 4 && $# != 6 ]]; then
    echo "Usage: $0 <build> <pc-bios> <virt.bin> <new-output-dir> [--sign <Developer ID name>]" >&2
    exit 2
fi
: "${JAVA_HOME:?Set JAVA_HOME to a native JDK 25 installation}"
host=$(uname -s)-$(uname -m)
case "$host" in
    Linux-x86_64|Linux-aarch64) suffix=so ;;
    Darwin-arm64) suffix=dylib ;;
    *) echo "Unsupported host $host" >&2; exit 1 ;;
esac
if [[ $# == 6 && ( $host != Darwin-arm64 || $5 != --sign || -z $6 ) ]]; then
    echo "Signing requires --sign <Developer ID name> on Apple Silicon." >&2
    exit 2
fi
version=$("$JAVA_HOME/bin/jpackage" --version)
if [[ $version != 25 && $version != 25.* ]]; then
    echo "Package the probe with JDK 25." >&2
    exit 1
fi

here=$(cd "$(dirname "$0")" && pwd -P)
sources="$here/src/main/java"
module=dev.goldberry.guest.probe
name=GoldberryProbe
mkdir "$4"
out=$(cd "$4" && pwd -P)
scratch=$(mktemp -d "${TMPDIR:-/tmp}/goldberry-worker.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
input="$scratch/input"
mkdir "$input"
for tool in qemu-img qemu-system-x86_64 qemu-system-aarch64; do
    cp "$1/lib$tool.$suffix" "$input/"
done
cp "$2/bios-256k.bin" "$2/kvmvapic.bin" "$input/"
cp "$3" "$input/virt.bin"
nasm -f bin "$here/boot.asm" -o "$input/boot.img"

"$JAVA_HOME/bin/javac" --release 25 -Xlint:all -Werror -d "$scratch/classes" "$sources/module-info.java" \
    "$sources"/dev/goldberry/guest/probe/*.java "$sources"/dev/goldberry/guest/probe/*/*.java
if [[ $host == Linux-x86_64 ]]; then
    cp "$here/linux/provision.sh" "$scratch/classes/dev/goldberry/guest/probe/linux/"
    # The agent bytes contribute to the toolchain cache key.
    (cd "$scratch/classes" && "$JAVA_HOME/bin/jar" --create --date=1980-01-01T00:00:02Z --file "$input/agent.jar" \
        dev/goldberry/guest/probe/{agent,protocol/BuildSession.class,protocol/LinuxJob.class,workspace})
fi
"$JAVA_HOME/bin/jar" --create --file "$scratch/worker.jar" -C "$scratch/classes" .
options=(--type app-image --name "$name" --dest "$out" --input "$input"
    --module-path "$scratch/worker.jar" --module "$module/$module.EngineWorker"
    --java-options "--enable-native-access=$module"
    --java-options '-Dgoldberry.engine.home=$APPDIR')
if [[ $host == Darwin-arm64 ]]; then
    python3 -B "$here/macos/stage.py" "$input"
    # Only the launcher needs entitlements. Let jpackage sign the libraries as nested code.
    chmod 644 "$input"/*
    options+=(--mac-package-identifier "$module" --java-options -XstartOnFirstThread)
    if [[ $# == 6 ]]; then
        options+=(--mac-sign --mac-signing-key-user-name "$6" --mac-entitlements "$here/macos/entitlements.plist")
    fi
fi
"$JAVA_HOME/bin/jpackage" "${options[@]}"
if [[ $host == Darwin-arm64 && $# == 4 ]]; then
    # jpackage's default ad hoc signature omits the launcher's entitlements.
    codesign --force --sign - --entitlements "$here/macos/entitlements.plist" "$out/$name.app"
fi
