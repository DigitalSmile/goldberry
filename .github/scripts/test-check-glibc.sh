#!/usr/bin/env bash
# Produce real version needs without depending on the builder's own glibc.
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
echo 'void probe(void) {}' > "$work/provider.c"
echo 'extern void probe(void); void caller(void) { probe(); }' > "$work/caller.c"
for version in GLIBC_2.9 GLIBC_2.28 GLIBC_2.29 GLIBC_PRIVATE; do
    echo "$version { global: probe; };" > "$work/exports"
    cc -shared -fPIC -nostdlib "$work/provider.c" -Wl,--version-script="$work/exports" -o "$work/provider.so"
    cc -shared -fPIC -nostdlib "$work/caller.c" "$work/provider.so" -o "$work/caller.so"
    status=0
    bash "$(dirname "$0")/check-glibc.sh" "$work/caller.so" || status=$?
    case $version in
        GLIBC_2.9|GLIBC_2.28) test "$status" = 0 ;;
        *) test "$status" = 1 ;;
    esac
done
