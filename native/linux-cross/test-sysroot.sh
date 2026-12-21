#!/bin/bash
# Exercise the real package layouts and failure paths, always offline.
set -euo pipefail
if [[ $# != 2 || ! -d "$2" ]]; then
    echo "Usage: $0 {arm64|x64} offline-deb-directory" >&2
    exit 2
fi
here=$(cd "$(dirname "$0")" && pwd)
arch=$1
cache=$2
case "$arch" in
    arm64)
        # Include the original entry point in the test.
        prepare=("$here/prepare-arm64-sysroot.sh")
        triplet=aarch64-linux-gnu
        loader=lib/ld-linux-aarch64.so.1
        ;;
    x64)
        prepare=("$here/prepare-sysroot.sh" x64)
        triplet=x86_64-linux-gnu
        loader=lib64/ld-linux-x86-64.so.2
        ;;
    *) echo "Expected arm64 or x64, got $arch" >&2; exit 2 ;;
esac

mkdir -p "$here/build"
work=$(mktemp -d "$here/build/test-sysroot.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
out="$work/$arch target"
"${prepare[@]}" "$out" "$cache"
[[ $(readlink "$out/lib") == usr/lib ]]
if [[ "$arch" == x64 ]]; then
    [[ $(readlink "$out/lib64") == usr/lib64 ]]
fi
for file in "$loader" usr/include/{stdio.h,zlib.h,linux/types.h} \
        usr/lib/"$triplet"/{Scrt1.o,libc.so.6,libgcc_s.so.1,libz.so} \
        usr/lib/gcc/"$triplet"/13/{crtbeginS.o,libgcc.a}; do
    [[ -s "$out/$file" ]] || { echo "Missing $file" >&2; exit 1; }
done
grep -q "/$loader" "$out/usr/lib/$triplet/libc.so"

echo keep > "$out/marker"
if "${prepare[@]}" "$out" "$cache" 2>"$work/error"; then exit 1; fi
grep -q 'Expected a new sysroot' "$work/error"
[[ $(cat "$out/marker") == keep ]]

if "$here/prepare-sysroot.sh" invalid "$work/bad" "$cache" 2>"$work/error"; then exit 1; fi
grep -q 'Expected arm64 or x64' "$work/error"
[[ ! -e "$work/bad" ]]

mkdir "$work/cache"
for package in "$cache"/libc6_*.deb; do
    echo corrupt > "$work/cache/${package##*/}"
done
if "${prepare[@]}" "$work/bad" "$work/cache" 2>"$work/error"; then exit 1; fi
grep -q 'Wrong SHA-256' "$work/error"
[[ ! -e "$work/bad" ]]
echo "$arch sysroot checks passed"
