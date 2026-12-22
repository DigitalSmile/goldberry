#!/bin/bash
# Finish on Apple Silicon. The Linux control uses the same layout and entry point.
set -euo pipefail

# Keep every tool in the same local JDK, including javac for the ABI probe.
# On macOS the supplied home may be the .jdk bundle or its Contents/Home.
local_native_image() {
    local home path link
    for home in "${GRAALVM_HOME:-}" "${JAVA_HOME:-}"; do
        [[ -n "$home" ]] || continue
        if [[ -x "$home/Contents/Home/bin/native-image" ]]; then home="$home/Contents/Home"; fi
        if [[ -x "$home/bin/native-image" ]]; then
            (cd "$home" && printf '%s/bin/native-image\n' "$PWD")
            return
        fi
    done
    path=$(type -P native-image) || return 1
    # A PATH entry can be a symlink into the JDK. Stop at the JDK's own
    # bin/native-image, which may itself be a link into lib/svm.
    while [[ -L "$path" && ! -f "$(dirname "$path")/../release" ]]; do
        link=$(readlink "$path") || return 1
        if [[ "$link" = /* ]]; then path="$link"; else path="$(dirname "$path")/$link"; fi
    done
    (cd "$(dirname "$path")" && printf '%s/native-image\n' "$PWD")
}

compiler=$(local_native_image || true)
cd "$(dirname "$0")"
kit=$PWD
resources="$kit/Counter.app/Contents/Resources"
# Listing every jar makes native-image read its META-INF/native-image entries.
modules=$(printf '%s:' "$resources/modules/"*.jar)
host=$(uname -sm)
main=Hello
if [[ $host == 'Darwin arm64' ]]; then main=DarwinCounter; fi
args=(--shared -Ob -J-Xmx4g --parallelism=4 --enable-native-access=dev.goldberry.natives
      --module-path "${modules%:}" -cp "$resources/platform.jar"
      --module com.example.hello/com.example.hello."$main")
case "$host:${1:-}" in
    *:--probe) target=probe ;;
    'Darwin arm64:'|'Darwin arm64:--use-ci-graalvm') target=macos ;;
    'Darwin arm64:--export-abi'|'Darwin arm64:--export-abi-local') target=abi ;;
    'Linux x86_64:--linux-control'|'Linux aarch64:--linux-control') target=linux ;;
    *) echo 'Run this kit on an Apple Silicon Mac.' >&2; exit 1 ;;
esac
if [[ $target != abi && $target != probe && -e 'Counter Native.app' ]]; then
    echo 'Move the previous Counter Native.app before building again.' >&2
    exit 1
fi
if [[ -z "$compiler" ]]; then
    echo 'No local native-image found. Set GRAALVM_HOME to an installed GraalVM JDK or add its bin directory to PATH.' >&2
    exit 1
fi
bin=$(dirname "$compiler")
graal=$(dirname "$bin")
export GRAALVM_HOME="$graal" JAVA_HOME="$graal" PATH="$bin:$PATH"
if [[ $target == abi ]]; then
    release="$graal/release"
    if [[ ! -f $release ]] || ! grep -Fqx 'IMPLEMENTOR="GraalVM Community"' "$release" ||
        ! grep -Fqx 'OS_ARCH="aarch64"' "$release" || ! grep -Fqx 'OS_NAME="Darwin"' "$release" ||
        ! grep -Eq '^JAVA_VERSION="25(\.[0-9]+)*"$' "$release"; then
        echo "Set GRAALVM_HOME to a GraalVM Community JDK 25 for Apple Silicon. Selected $graal" >&2
        exit 1
    fi
    version=$(sed -n 's/^GRAALVM_VERSION="\(.*\)"$/\1/p' "$release")
    if [[ ! $version =~ ^[0-9]+([.][0-9]+)+$ ]]; then
        echo "Invalid GRAALVM_VERSION in $release" >&2
        exit 1
    fi
    output=Darwin-arm64-$version.zip
    if [[ $version == 25.6.5.1 ]]; then output=Darwin-arm64-25i6.zip; fi
    if [[ -e "$output" || -L "$output" ]]; then
        echo "Move the previous $output before exporting again." >&2
        exit 1
    fi
elif [[ ${1:-} == --use-ci-graalvm ]]; then
    if [[ ! -f "$graal/release" ]] || ! grep -Fqx 'GRAALVM_VERSION="25.6.5.1"' "$graal/release"; then
        echo "Set GRAALVM_HOME to installed GraalVM Community 25.6.5.1 (25i6). Selected $graal" >&2
        exit 1
    fi
fi
if [[ $target == probe ]]; then
    mkdir -p "$kit/probe"
    exec "$compiler" --target=darwin-aarch64 -H:+UnlockExperimentalVMOptions \
        -H:+ExitAfterRelocatableImageWrite -H:TempDirectory="$kit/probe" \
        -H:-UnlockExperimentalVMOptions -o "$kit/probe/libcounter" "${args[@]}"
fi
work=$(mktemp -d "$kit/.native.XXXXXXXX")
trap 'rm -rf "$work"' EXIT
cd "$work"
if [[ $target == macos ]]; then
    xcrun lipo "$kit/launcher.o" -verify_arch arm64
fi
echo "Building with $compiler"
"$compiler" --version
if [[ $target == abi ]]; then
    # The probe uses only the JDK. NewCAPCache can clear an existing directory.
    # Always keep it inside this invocation's private temporary directory.
    if [[ ! -x "$bin/javac" ]]; then
        echo "Missing javac in $bin. Set GRAALVM_HOME to a complete GraalVM JDK." >&2
        exit 1
    fi
    echo 'class Probe { public static void main(String[] args) {} }' > Probe.java
    "$bin/javac" Probe.java
    mkdir queries
    if ! "$compiler" --shared -Ob -J-Xmx4g --parallelism=4 -H:+UnlockExperimentalVMOptions \
        -H:+NewCAPCache -H:CAPCacheDir="$work/cache" -H:QueryCodeDir="$work/queries" -H:+ExitAfterCAPCache \
        -H:-UnlockExperimentalVMOptions -cp . -o libprobe Probe >probe.log 2>&1 ||
        ! grep -Fq 'Exiting image generation because of -H:+ExitAfterCAPCache' probe.log; then
        cat probe.log >&2
        exit 1
    fi
    cd cache
    files=(*Directives.cap)
    [[ -f DarwinDirectives.cap ]] || { echo "Missing DarwinDirectives.cap" >&2; exit 1; }
    for file in "${files[@]}"; do
        [[ $file =~ ^[A-Za-z0-9_]+Directives[.]cap$ && -f $file && ( $file == DarwinDirectives.cap || -s $file ) ]] || {
            echo "Incomplete ABI cache at $file" >&2
            exit 1
        }
    done
    grep -Fq ':ConstantInfo:MAP_JIT:PropertyInfo:value=' PosixDirectives.cap
    grep -Fq ':StructInfo:struct___darwin_mcontext64:' PosixDirectives.cap
    shasum -a 256 "${files[@]}" > SHA256SUMS
    # Hash paths relative to the selected JDK so the Linux importer can
    # compare the measured installation with the downloaded target archive.
    targets=()
    while IFS= read -r path || [[ -n $path ]]; do
        targets+=("$path")
    done < "$kit/target-files.txt"
    [[ ${#targets[@]} -gt 0 ]] || { echo "Empty target-files.txt" >&2; exit 1; }
    (cd "$graal" && shasum -a 256 -- "${targets[@]}") > TARGET.sha256
    helper="$kit/cross/compatibility.py"
    if [[ ! -f "$helper" ]]; then helper="$kit/compatibility.py"; fi
    python3 -I -B "$helper" "$work/queries" "$graal" "$work/cache" > QUERIES.sha256
    zip -q -X "$work/$output" "${files[@]}" SHA256SUMS TARGET.sha256 QUERIES.sha256
    mv -n "$work/$output" "$kit/"
    echo "Saved $kit/$output"
    exit 0
fi
contents="$work/Counter Native.app/Contents"
mkdir -p "$contents/MacOS" "$contents/Frameworks"
cp "$kit/Counter.app/Contents/Info.plist" "$contents/"
exe="$contents/MacOS/Counter"
# JDK 25 LTS and Innovation can report the same Java version. Check the
# actual Graal compiler for the FFM dispatch case used by constant handles.
builder="$graal/lib/svm/builder/svm.jar"
if [[ -f "$builder" ]] && ! "$bin/javap" -c -p -classpath "$builder" \
    com.oracle.svm.hosted.substitute.PolymorphicSignatureWrapperMethod \
    | grep -F 'String linkToNative' >/dev/null; then
    echo 'Cannot verify linkToNative support for Goldberry FFM in this compiler.' >&2
    echo 'Set GRAALVM_HOME to an installed GraalVM Community 25.6.5.1 (25i6) JDK.' >&2
    exit 1
fi
if [[ $target == macos ]]; then
    /usr/libexec/PlistBuddy -c 'Set :CFBundleIdentifier dev.goldberry.prototype.counter.native' "$contents/Info.plist"
    /usr/libexec/PlistBuddy -c 'Set :CFBundleName Counter Native' "$contents/Info.plist"
    args=(-H:+UnlockExperimentalVMOptions -H:NativeLinkerOption=-Wl,-install_name,@rpath/libcounter.dylib
          -H:-UnlockExperimentalVMOptions "${args[@]}")
fi
"$compiler" -o libcounter "${args[@]}"
grep -q 'int run_main(' libcounter.h
if [[ $target == macos ]]; then
    dylib="$contents/Frameworks/libcounter.dylib"
    mv libcounter.dylib "$dylib"
    xcrun lipo "$dylib" -verify_arch arm64
    xcrun clang -arch arm64 -mmacosx-version-min=14.0 "$kit/launcher.o" "$dylib" \
        -Wl,-rpath,@executable_path/../Frameworks -o "$exe"
    otool -L "$exe" | grep '@rpath/libcounter.dylib'
    codesign --force --sign - "$dylib"
    codesign --force --sign - "$work/Counter Native.app"
    codesign --verify --deep --strict "$work/Counter Native.app"
else
    mv libcounter.so "$contents/Frameworks/"
    cc "$kit/launcher.o" -L"$contents/Frameworks" -lcounter \
        '-Wl,-rpath,$ORIGIN/../Frameworks' -o "$exe"
fi
cd "$kit"
"$exe" --smoke
mv "$work/Counter Native.app" .
