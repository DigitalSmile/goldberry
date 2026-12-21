#!/bin/bash
# Assemble Ubuntu 24.04 ARM64 headers and libraries without running package scripts.
set -euo pipefail
if [[ $# != 1 && $# != 2 ]]; then
    echo "Usage: $0 new-directory [offline-deb-directory]" >&2
    exit 2
fi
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
stage=$(mktemp -d "$(dirname -- "$out")/.arm64-sysroot.XXXXXX")
trap 'rm -rf -- "$stage"' EXIT
mkdir "$stage/root"

# Pins from noble/main/binary-arm64/Packages.xz. Verify a private copy even
# when the package directory is shared with another build.
while read -r sha path; do
    name=${path##*/}
    deb="$stage/$name"
    if [[ $# == 2 ]]; then
        cp -- "$2/$name" "$deb"
    else
        curl -qfsSL --proto '=https' --proto-redir '=https' --retry 2 \
            "https://ports.ubuntu.com/ubuntu-ports/$path" -o "$deb"
    fi
    if [[ $(shasum -a 256 < "$deb") != "$sha  -" ]]; then
        echo "Wrong SHA-256 for $name" >&2
        exit 1
    fi
    bsdtar -xOf "$deb" data.tar.zst | zstd -dqc | bsdtar -xf - -C "$stage/root"
done <<'PACKAGES'
04d7cb73e608b41713b63ef915577f7f5d75e95b1b33174e82e05687fdb6cfaf pool/main/g/glibc/libc6_2.39-0ubuntu8_arm64.deb
cf8d2af040044ea5f9205a7a7a3eceabe9bc182fd780a1dac8e849f8eccee1f1 pool/main/g/glibc/libc6-dev_2.39-0ubuntu8_arm64.deb
f8faa5fee7174ec5fdd3eecbc27f38d530f7b500ad6763e2b57a9ac88622dc37 pool/main/g/gcc-13/libgcc-13-dev_13.2.0-23ubuntu4_arm64.deb
bb1c262f2ac9aeb357d3344a06f22f1057306694f6200896775a03ecced08b13 pool/main/g/gcc-14/libgcc-s1_14-20240412-0ubuntu1_arm64.deb
7fd438efa44a794b438e7dde7ac280166fb8d4b1cf7846393ce019714d8bb3e3 pool/main/l/linux/linux-libc-dev_6.8.0-31.31_arm64.deb
66aaebb68401a88b4f70a5f48e1a516b611fdcaae15208d8aee677c556d2cf01 pool/main/z/zlib/zlib1g_1.3.dfsg-3.1ubuntu2_arm64.deb
3ca97d064a8f3dbe3fed05b6132ba0890237d26fae16060c1fb8ea22c2a846e9 pool/main/z/zlib/zlib1g-dev_1.3.dfsg-3.1ubuntu2_arm64.deb
PACKAGES

# The glibc linker script names /lib. Reproduce Ubuntu's merged /usr layout.
ln -s usr/lib "$stage/root/lib"
mkdir -- "$out"
mv -- "$stage/root/"* "$out/"
