#!/usr/bin/env bash
# WebKitGTK 4.1 comes from the builder. Use Buster's libc and matching C++ headers for the shim.
set -euo pipefail
dest=${1:?expected a new sysroot directory}
arch=$(dpkg --print-architecture)
case "$arch" in
    amd64|arm64) ;;
    *) echo "Unsupported Linux architecture: $arch" >&2; exit 1 ;;
esac
mkdir -- "$dest"
while read -r sha path; do
    [[ $path == *"_$arch.deb" ]] || continue
    deb="$dest/${path##*/}"
    curl -qfsSL --proto '=https' --proto-redir '=https' --retry 2 \
        "https://archive.debian.org/debian/$path" -o "$deb"
    echo "$sha  $deb" | sha256sum --check
    dpkg-deb --extract "$deb" "$dest"
done < native/cmake/webview-glibc.sha256

# Absolute development symlinks would select the builder's libdl and libpthread.
find "$dest" -type l -lname '/lib/*' -print0 | while IFS= read -r -d '' link; do
    target="$dest$(readlink "$link")"
    test -f "$target"
    ln -srfT "$target" "$link"
done
