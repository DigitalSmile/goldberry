#!/bin/bash
# Assemble Ubuntu 24.04 headers and libraries without running package scripts.
set -euo pipefail
if [[ $# != 2 && $# != 3 ]]; then
    echo "Usage: $0 {arm64|x64} new-directory [offline-deb-directory]" >&2
    exit 2
fi
arch=$1
shift
case "$arch" in
    arm64) mirror=https://ports.ubuntu.com/ubuntu-ports ;;
    x64)   mirror=https://archive.ubuntu.com/ubuntu ;;
    *) echo "Expected arm64 or x64, got $arch" >&2; exit 2 ;;
esac
out=$1
if [[ -z "$out" || -e "$out" || -L "$out" ]]; then
    echo "Expected a new sysroot directory: $out" >&2
    exit 1
fi
if [[ $# == 2 && ! -d "$2" ]]; then
    echo "Missing offline package directory: $2" >&2
    exit 1
fi

umask 077
stage=$(mktemp -d "$(dirname -- "$out")/.$arch-sysroot.XXXXXX")
trap 'rm -rf -- "$stage"' EXIT
mkdir "$stage/root"

# Pins from noble/main/binary-{arm64,amd64}/Packages.xz. Verify a private copy even
# when the package directory is shared with another build.
while read -r sha path; do
    name=${path##*/}
    deb="$stage/$name"
    if [[ $# == 2 ]]; then
        cp -- "$2/$name" "$deb"
    else
        curl -qfsSL --proto '=https' --proto-redir '=https' --retry 2 \
            "$mirror/$path" -o "$deb"
    fi
    if [[ $(shasum -a 256 < "$deb") != "$sha  -" ]]; then
        echo "Wrong SHA-256 for $name" >&2
        exit 1
    fi
    bsdtar -xOf "$deb" data.tar.zst | zstd -dqc | bsdtar -xf - -C "$stage/root"
done < "$(dirname -- "$0")/sysroot-$arch.sha256"

# Reproduce Ubuntu's merged /usr layout for glibc's absolute linker script
# paths. On x64 the dynamic loader is under /lib64.
ln -s usr/lib "$stage/root/lib"
if [[ "$arch" == x64 ]]; then
    ln -s usr/lib64 "$stage/root/lib64"
fi
mkdir -- "$out"
mv -- "$stage/root/"* "$out/"
