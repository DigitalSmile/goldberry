#!/bin/bash
# Preserve the original ARM64-only command line.
exec "$(dirname -- "$0")/prepare-sysroot.sh" arm64 "$@"
