#!/usr/bin/env bash
# Link scalar, QR and managed WALA objects to the native host.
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

compile() {
    ./gradlew --offline -Pgoldberry.skipNative=true :compiler:testClasses :compiler:walaOnlyCompile \
        --args="$target $1(II)I '$2' '$work/$3'${4:+ $4}"
}

build() {
    mkdir -p "$work/build"
    cp "$work/$1/kernel.o" "$work/build/kernel.o"
    shift
    cmake -S compiler/runtime -B "$work/build" -G Ninja -DCMAKE_BUILD_TYPE=Release "$@"
    cmake --build "$work/build" --parallel 2
    ctest --test-dir "$work/build" --no-tests=error --output-on-failure
}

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

classes=compiler/build/classes/java/test
compile 'dev.goldberry.compiler.wala.WalaMainTest$Example.run' "$classes" scalar
build scalar "$@"
check_run 0 7 5 4
check_run 0 5 -1 4
check_run 2 "" 1 0
grep -F 'java.lang.ArithmeticException' "$work/stderr"
grep -F 'WalaMainTest$Base.mix(WalaMainTest.java:' "$work/stderr"
grep -F 'WalaMainTest$Example.run(WalaMainTest.java:' "$work/stderr"
check_run 1 "" 2147483648 1
check_run 1 "" 1x 1
check_run 1 "" 1

compile dev.goldberry.image.qr.encoding.GaloisField.multiply \
    "$classes/dev/goldberry/image/qr/encoding/GaloisField.class" qr
zig cc -std=c17 -O2 -Wall -Wextra -Werror compiler/runtime/test/qr_test.c "$work/qr/kernel.o" -o "$work/qr_test"
"$work/qr_test"
build qr "$@"
check_run 0 29 128 2
check_run 0 0 0 256
check_run 3 "" 1 256
check_run 3 "" -1 1

compile dev.goldberry.compiler.runtime.KeepAlive.run "$classes" managed
object="$work/managed/kernel.o"
nm -u "$object" > "$work/imports"
grep -E '_?gb_rt_require_abi_1$' "$work/imports"
grep -E '_?gb_rt_alloc_array$' "$work/imports"
grep -E '_?gb_rt_data$' "$work/imports"
if [[ $target == *-linux-* ]]; then
    cc -shared -nostdlib -Wl,-z,defs "$work/scalar/kernel.o" -o "$work/scalar.so"
    cc -shared -nostdlib -Wl,-z,defs "$work/qr/kernel.o" -o "$work/qr.so"
    if cc -shared -nostdlib -Wl,-z,defs "$object" -o "$work/missing.so" 2>"$work/link.log"; then
        echo "Managed object linked without its runtime" >&2
        exit 1
    fi
    grep 'gb_rt_alloc_array' "$work/link.log"
fi
build managed "$@"
cmake --build "$work/build" --target keep_alive_test
"$work/build/keep_alive_test"
check_run 0 14 1 7
check_run 0 7 2 7
check_run 3 "" 0 7
check_run 4 "" -1 7
check_run 5 "" 2147483647 7

if [[ $target == *-linux-* ]]; then
    # Change only the required ABI. The same provider still supplies every service.
    objcopy --redefine-sym gb_rt_require_abi_1=gb_rt_require_abi_2 "$object" "$work/build/kernel.o"
    if cmake --build "$work/build" --target gb_run > "$work/abi.log" 2>&1; then
        echo "A managed object requiring ABI 2 linked against ABI 1" >&2
        exit 1
    fi
    grep -F 'gb_rt_require_abi_2' "$work/abi.log"
fi

# Allocate 32 MiB under the CLI's 16 MiB budget. Only the first array must survive the loop.
compile dev.goldberry.compiler.runtime.KeepAlive.loop "$classes" loop
build loop "$@"
check_run 0 44 32 12
check_run 6 "" 0 12

# One 8 MiB array plus its header fits, two do not.
compile dev.goldberry.compiler.runtime.ArrayLifetime.replace "$classes" replace
build replace "$@"
check_run 0 10 3 7

compile dev.goldberry.compiler.runtime.ArrayLifetime.swap "$classes" swap
build swap "$@"
check_run 0 814 2 7
check_run 0 1608 3 7
check_run 6 "" 0 -1

# The static table must survive collection and count against the budget.
compile 'dev.goldberry.compiler.runtime.ArrayLifetime$Table.read' "$classes" table
build table "$@"
check_run 0 50 1048576 7
check_run 5 "" 3145728 7

compile dev.goldberry.compiler.runtime.ArrayCopies.run "$classes" copies
build copies "$@"
cmake --build "$work/build" --target array_copies_test
"$work/build/array_copies_test"
check_run 12 "" 12 1
grep -F 'java.lang.ArrayStoreException' "$work/stderr"

compile dev.goldberry.compiler.runtime.ClassMirrors.run "$classes" mirrors
build mirrors "$@"
cmake --build "$work/build" --target class_mirrors_test
"$work/build/class_mirrors_test"

compile dev.goldberry.compiler.runtime.NarrowValues.run "$classes" narrow
build narrow "$@"
cmake --build "$work/build" --target narrow_values_test
"$work/build/narrow_values_test"

compile dev.goldberry.compiler.runtime.FloatingValues.run "$classes" floating
build floating "$@"
cmake --build "$work/build" --target floating_values_test
"$work/build/floating_values_test"

compile dev.goldberry.compiler.runtime.WorkerState.run "$classes" state
build state "$@"
cmake --build "$work/build" --target state_test
"$work/build/state_test"
check_run 0 77 2 0
check_run 7 "" 6 0

compile dev.goldberry.compiler.runtime.ThrowableDetails.run "$classes" details
build details "$@"
cmake --build "$work/build" --target details_test
"$work/build/details_test"
check_run 12 "" 2 9
grep -F 'ThrowableDetails$Failure: invalid record' "$work/stderr"
grep -E 'ThrowableDetails\.fail\(ThrowableDetails.java:[1-9][0-9]*\)' "$work/stderr"
grep -F 'Suppressed: java.lang.IllegalStateException: cleanup failed' "$work/stderr"
grep -F 'Caused by: java.lang.IllegalArgumentException: invalid input' "$work/stderr"

foreign=dev.goldberry.compiler.runtime.ForeignCalls
compile "$foreign.run" "$classes" linked
driver=(cc -std=c17 -Wall -Wextra -Werror compiler/runtime/test/foreign_link_test.c
        "$work/linked/kernel.o" -o "$work/linked/driver")
if "${driver[@]}" >"$work/unresolved.log" 2>&1; then
    echo "Linked foreign calls without their required libraries" >&2
    exit 1
fi
# Binding also requires both ShimCalls exports that the fixture never invokes.
for symbol in goldberry_abi_version goldberry_layout_count goldberry_layout_table \
        goldberry_prefer_gtk_backend png_access_version_number; do
    grep -F "$symbol" "$work/unresolved.log"
done

shared=-shared
if [[ $target == *-macos ]]; then shared=-dynamiclib; fi
for library in goldberry png; do
    cc -std=c17 -fPIC "$shared" "compiler/runtime/test/${library}_fixture.c" -o "$work/$library.so"
done
libraries=("$work/goldberry.so" "$work/png.so")
"${driver[@]}" "${libraries[@]}"
"$work/linked/driver"

for method in run confined; do
    compile "$foreign.$method" "$classes" "$method" --runtime-lookup
    build "$method" "$@"
    cmake --build "$work/build" --target foreign_calls_test
    args=("${libraries[@]}" 71 3 50123)
    if [[ $method == confined ]]; then args+=(confined); fi
    "$work/build/foreign_calls_test" "${args[@]}"
done
