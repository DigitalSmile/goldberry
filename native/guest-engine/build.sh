#!/usr/bin/env bash
# Build only the private system and image libraries. No install or signing.
set -euo pipefail

fail() {
    echo "Guest engine build failed. $*" >&2
    exit 1
}

if [[ $# != 2 || -z $1 || -z $2 ]]; then
    echo "Usage: $0 <prepared-reims-dir> <build-dir>" >&2
    exit 2
fi
jobs=${JOBS:-4}
[[ $jobs =~ ^[1-9][0-9]*$ ]] || fail "JOBS must be a positive integer."
host=$(uname -s)-$(uname -m)
case "$host" in
    Linux-x86_64|Linux-aarch64)
        platform=(--disable-hvf)
        suffix=so
        prefix=
        ;;
    Darwin-arm64)
        # Leave room for install_name_tool to relocate packaged dependencies.
        platform=(--enable-hvf --extra-ldflags=-Wl,-headerpad_max_install_names)
        suffix=dylib
        prefix=_
        ;;
    *) fail "Unsupported host $host. Use Linux x64 or arm64, or a native arm64 shell on Apple Silicon." ;;
esac
if [[ $host == Linux-x86_64 ]]; then
    platform+=(--enable-kvm)
else
    platform+=(--disable-kvm)
fi

here=$(cd "$(dirname "$0")" && pwd -P)
reims=$(cd "$1" && pwd -P)
build=$(python3 -c 'from pathlib import Path; import sys; print(Path(sys.argv[1]).resolve())' "$2")
[[ "$build/" != "$reims/"* ]] || fail "Choose a build directory outside the Reims sources."
[[ $build$reims != *[[:space:]:]* ]] || fail "QEMU paths cannot contain whitespace or colons."
python3 -B "$here/prepare.py" --check "$reims"
mkdir -p "$build"
cd "$build"
if [[ -n $(ls -A) ]] && ! grep -Fqx "SRC_PATH=$reims" config-host.mak 2>/dev/null; then
    fail "Choose an empty directory or a previous build of the same Reims checkout."
fi

"$reims/configure" --disable-download --without-default-features \
    --target-list=x86_64-softmmu,aarch64-softmmu --enable-tcg "${platform[@]}" \
    --enable-tools --enable-fdt=internal --enable-nettle --disable-reims-vgpu \
    --disable-docs --disable-tests --disable-plugins --disable-modules \
    --disable-werror --disable-rust -Db_staticpic=true -Dgoldberry_shared=true \
    -Doptimization=2

# The VMApple AES device rejects QEMU's built-in cipher implementation.
grep -qx '#define CONFIG_NETTLE' config-host.h || fail "Missing Nettle for VMApple AES."
grep -qx '#define CONFIG_VMAPPLE 1' aarch64-softmmu-config-devices.h || fail "Missing VMApple machine."
for target in x86_64 aarch64; do
    header="$target-softmmu-config-target.h"
    grep -qx '#define CONFIG_TCG 1' "$header" || fail "Missing TCG for $target."
    if [[ $host == Linux-x86_64 && $target == x86_64 ]]; then
        grep -qx '#define CONFIG_KVM 1' "$header" || fail "Missing KVM for $target."
    elif grep -qx '#define CONFIG_KVM 1' "$header"; then
        fail "Unexpected KVM for $target on $host."
    fi
    if [[ $host == Darwin-arm64 && $target == aarch64 ]]; then
        grep -qx '#define CONFIG_HVF 1' "$header" || fail "Missing HVF for $target."
    elif grep -qx '#define CONFIG_HVF 1' "$header"; then
        fail "Unexpected HVF for $target on $host."
    fi
done

libraries=("libqemu-img.$suffix" "libqemu-system-x86_64.$suffix" "libqemu-system-aarch64.$suffix")
expected=$(printf '%s\n' "${prefix}gb_engine_abi_version" "${prefix}gb_engine_capabilities" "${prefix}gb_engine_run")
ninja -j "$jobs" "${libraries[@]}"
for lib in "${libraries[@]}"; do
    if [[ $host == Darwin-arm64 ]]; then
        lipo "$lib" -verify_arch arm64 || fail "Missing arm64 slice in $lib."
        exports=$(nm -arch arm64 -gUj "$lib" | LC_ALL=C sort)
        dependencies=$(otool -arch arm64 -L "$lib")
        printf '%s\n' "$dependencies"
        if [[ $lib == libqemu-system-aarch64.dylib ]]; then
            [[ $dependencies == *"/Hypervisor.framework/"* ]] || fail "Missing Hypervisor.framework in $lib."
        fi
    else
        exports=$(nm -D --defined-only -j "$lib" | LC_ALL=C sort)
    fi
    [[ $exports == "$expected" ]] || fail "Expected only the Goldberry adapter ABI in $lib, got '$exports'."
    echo "Verified $build/$lib"
done
