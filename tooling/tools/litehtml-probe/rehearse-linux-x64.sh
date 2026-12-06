#!/usr/bin/env bash
set -euo pipefail

if [[ "$(uname -s)" != Linux || "$(uname -m)" != x86_64 ]]; then
    printf 'This rehearsal uses the Linux x64 classifier.\n' >&2
    exit 2
fi
exec bash "$(dirname -- "$0")/rehearse.sh" "$@"
