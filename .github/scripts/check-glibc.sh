#!/usr/bin/env bash
# Check imports without loading the library or counting GLIBCXX and the library's own exports.
set -euo pipefail
export LC_ALL=C
file=${1:?expected a Linux library}
newest=$(readelf --wide --version-info "$file" | awk '
    /^Version needs section/ {needs=1}
    needs && $2 == "Name:" && $3 ~ /^GLIBC_/ {
        if ($3 !~ /^GLIBC_2\.[0-9]+(\.[0-9]+)?$/) {
            print "Unsupported glibc requirement: " $3 > "/dev/stderr"
            exit 1
        }
        print $3
    }' | sort -Vu | tail -1)
[[ -n $newest ]] || { echo "$file: missing glibc requirements" >&2; exit 1; }
echo "$file requires $newest (maximum GLIBC_2.28)"
test "$(printf '%s\n' "$newest" GLIBC_2.28 | sort -V | tail -1)" = GLIBC_2.28
