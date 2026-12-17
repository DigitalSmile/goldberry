#!/usr/bin/env bash
# A manual rehearsal reads the candidate version. A push must match it exactly.
set -euo pipefail
file=$(dirname "$0")/engine.properties
version=$(sed -n 's/^version=//p' "$file")
number='(0|[1-9][0-9]*)'
if [[ ! $version =~ ^$number\.$number\.$number$ ]] || ! grep -qx 'abi=1' "$file"; then
    echo 'Expected a three-part engine version and worker ABI 1.' >&2
    exit 1
fi
tag=guest-engine-$version
if [[ $# != 0 && ( $# != 1 || $1 != "$tag" ) ]]; then
    echo "Expected tag $tag for this checkout." >&2
    exit 1
fi
echo "$tag"
