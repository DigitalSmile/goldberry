#!/usr/bin/env bash
set -euo pipefail

usage() {
    echo "Usage: $0 <html|media|vector>" >&2
    exit 2
}

[[ $# == 1 ]] || usage
module=$1
case "$module" in
    html)
        checks=(:optional:html:testNativesJar)
        ;;
    media)
        checks=(:optional:media:test :optional:media:testWithoutGpu
                :optional:media:testNativesJar :optional:media:gpuTest
                -Pgoldberry.media.required=true -Pgoldberry.platform.required=true)
        ;;
    vector)
        checks=(:optional:vector:test :optional:vector:testNativesJar
                -Pgoldberry.vector.required=true)
        ;;
    *) usage ;;
esac

# Git Bash's PWD starts with /d/ on Windows. Give Gradle the runner's native path.
./gradlew "${checks[@]}" -Pgoldberry.skipNative=true \
    "-Pgoldberry.$module.libdir=${GITHUB_WORKSPACE:-$PWD}/$module-natives" --no-daemon
