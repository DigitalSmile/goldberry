#!/usr/bin/env bash
# Link the same WALA fixture that the Java tests call through FFM.
set -euo pipefail
cd "$(dirname "$0")/../../.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

case "$(uname -sm)" in
    'Linux x86_64') target=x86_64-linux-gnu ;;
    'Linux aarch64') target=aarch64-linux-gnu ;;
    'Darwin arm64') target=aarch64-macos ;;
    *) echo "Unsupported test host" >&2; exit 1 ;;
esac

entry='dev.goldberry.compiler.wala.WalaMainTest$Example.run(II)I'
./gradlew --offline -Pgoldberry.skipNative=true :compiler:testClasses :compiler:walaOnlyCompile \
    --args="$target $entry compiler/build/classes/java/test '$work/out'"
cmake -S compiler/runtime -B "$work/build" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    "$@" -DKERNEL_OBJECT="$work/out/kernel.o"
cmake --build "$work/build" --parallel 2
ctest --test-dir "$work/build" --no-tests=error --output-on-failure

check_run() {
    local code=$1 output=$2 status=0
    shift 2
    "$work/build/gb_run" "$@" > "$work/stdout" 2>"$work/stderr" || status=$?
    if [[ $status != "$code" || $(cat "$work/stdout") != "$output" ]]; then
        cat "$work/stdout" "$work/stderr" >&2
        echo "Unexpected result for $* (exit $status)" >&2
        exit 1
    fi
}

check_run 0 7 5 4
check_run 0 5 -1 4
check_run 2 "" 1 0
check_run 1 "" 2147483648 1
check_run 1 "" 1x 1
check_run 1 "" 1
