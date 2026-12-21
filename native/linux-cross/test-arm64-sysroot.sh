#!/bin/bash
# Exercise the real package layout and failure paths, always offline.
set -euo pipefail
if [[ $# != 1 || ! -d "$1" ]]; then
    echo "Usage: $0 offline-deb-directory" >&2
    exit 2
fi
here=$(cd "$(dirname "$0")" && pwd)
prepare="$here/prepare-arm64-sysroot.sh"
mkdir -p "$here/build"
work=$(mktemp -d "$here/build/test-sysroot.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
out="$work/ARM64 target"

"$prepare" "$out" "$1"
[[ $(readlink "$out/lib") == usr/lib ]]
for file in lib/ld-linux-aarch64.so.1 usr/include/{stdio.h,zlib.h,linux/types.h} \
        usr/lib/aarch64-linux-gnu/{Scrt1.o,libc.so.6,libgcc_s.so.1,libz.so} \
        usr/lib/gcc/aarch64-linux-gnu/13/{crtbeginS.o,libgcc.a}; do
    [[ -s "$out/$file" ]] || { echo "Missing $file" >&2; exit 1; }
done

echo keep > "$out/marker"
if "$prepare" "$out" "$1" 2>"$work/error"; then exit 1; fi
grep -q 'Expected a new sysroot' "$work/error"
[[ $(cat "$out/marker") == keep ]]

mkdir "$work/cache"
for package in "$1"/libc6_*_arm64.deb; do
    echo corrupt > "$work/cache/${package##*/}"
done
if "$prepare" "$work/bad" "$work/cache" 2>"$work/error"; then exit 1; fi
grep -q 'Wrong SHA-256' "$work/error"
[[ ! -e "$work/bad" ]]
echo 'ARM64 sysroot checks passed'
