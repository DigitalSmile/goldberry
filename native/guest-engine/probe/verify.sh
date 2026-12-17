#!/usr/bin/env bash
# Run from outside the app, with no developer JDK or library search paths.
set -euo pipefail

if [[ ( $# != 2 && $# != 3 && $# != 6 && $# != 8 ) || ( $2 != tcg && $2 != hvf ) ||
      ( $# == 6 && $4 != --first-boot && $4 != --second-boot ) ||
      ( $# == 8 && ! ( $4 == --second-boot && $7 == --seconds ) &&
         ( $2 != hvf || $4 != --restore || ( $7 != --ipsw && $7 != --download ) ) ) ]]; then
    echo "Usage: $0 <GoldberryProbe[.app]> <tcg|hvf> [<ambrosia.zip>]" >&2
    echo "       $0 <GoldberryProbe.app> hvf <ambrosia.zip> --restore <reims-restore> <new-vm-dir> (--ipsw <file>|--download <cache>)" >&2
    echo "       $0 <GoldberryProbe[.app]> <tcg|hvf> <ambrosia.zip> --first-boot <reims-restore> <prepared-vm-dir>" >&2
    echo "       $0 <GoldberryProbe[.app]> <tcg|hvf> <ambrosia.zip> --second-boot <finalized-vm-dir> <new-output-dir> [--seconds N]" >&2
    exit 2
fi
image=$(cd "$1" && pwd -P)
mode=$2
host=$(uname -s)-$(uname -m)
if [[ $mode == hvf && $host != Darwin-arm64 ]]; then
    echo "HVF qualification requires Apple Silicon, found $host." >&2
    exit 1
fi
scratch=$(mktemp -d "${TMPDIR:-/tmp}/goldberry-verify.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
args=("$mode")
caller=$PWD
if [[ $# -ge 3 ]]; then
    probe=$(cd "$(dirname "$0")" && pwd -P)
    archive=$3
    [[ $archive = /* ]] || archive="$PWD/$archive"
    (cd "$scratch" && python3 -B "$probe/ambrosia.py" "$archive")
    args+=(ambrosia)
fi
cd "$scratch"
case "$host" in
    Darwin-arm64)
        launcher="$image/Contents/MacOS/GoldberryProbe"
        locale=en_US.UTF-8
        codesign --verify --deep --strict --verbose=2 "$image"
        codesign --display --entitlements - --xml "$launcher" > entitlements.plist
        for key in com.apple.security.hypervisor com.apple.security.cs.allow-jit; do
            if [[ $(PATH="$PATH:/usr/libexec" PlistBuddy -c "Print :$key" entitlements.plist) != true ]]; then
                echo "Missing launcher entitlement $key" >&2
                exit 1
            fi
        done
        if [[ $mode == hvf && $(sysctl -n kern.hv_support) != 1 ]]; then
            echo "Hypervisor.framework is unavailable on this host." >&2
            exit 1
        fi
        ;;
    Linux-x86_64|Linux-aarch64)
        launcher="$image/bin/GoldberryProbe"
        locale=C.UTF-8
        ;;
    *) echo "Unsupported host $host" >&2; exit 1 ;;
esac
env -i PATH=/usr/bin:/bin HOME="$PWD" TMPDIR="$PWD" LC_ALL="$locale" "$launcher" "${args[@]}"
if [[ $# -gt 3 ]]; then
    # Reuse the accelerator that just passed the empty-media check.
    operation=$4
    shift 4
    cd "$caller"
    if [[ $operation == --second-boot ]]; then
        python3 -B "$probe/macos/second_boot.py" "$launcher" "$scratch" "$mode" "$@"
        exit
    elif [[ $# == 2 ]]; then
        set -- "$@" --prepared
    fi
    python3 -B "$probe/macos/restore.py" --boot "$launcher" "$scratch" --accelerator "$mode" "$@"
fi
