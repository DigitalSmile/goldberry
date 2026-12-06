#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 2 || ( $# -gt 2 && $3 != --view ) ]]; then
    printf 'Usage: %s <Goldberry and dependency module path> <path to the core renderer> [--view [application args]]\n' "$0" >&2
    exit 2
fi

os=$(uname -s)
arch=$(uname -m)
path_separator=:
case "$os:$arch" in
    Linux:x86_64) target=linux-x64; library=libgoldberry_litehtml_probe.so ;;
    Linux:aarch64) target=linux-aarch64; library=libgoldberry_litehtml_probe.so ;;
    Darwin:arm64) target=macos-aarch64; library=libgoldberry_litehtml_probe.dylib ;;
    MINGW*:x86_64 | MSYS*:x86_64)
        target=windows-x64
        library=goldberry_litehtml_probe.dll
        path_separator=';'
        ;;
    *)
        printf 'No litehtml probe classifier rehearsal for %s %s.\n' "$os" "$arch" >&2
        exit 2
        ;;
esac

modules=$1
renderer=$2
shift 2
view=false
if [[ ${1:-} == --view ]]; then
    view=true
    shift
fi
if [[ ! -f "$renderer" ]]; then
    printf 'Missing Goldberry renderer: %s\n' "$renderer" >&2
    exit 2
fi

jdk=${JAVA_HOME:?Set JAVA_HOME to JDK 25}
probe_tools=$(cd -- "$(dirname -- "$0")" && pwd)
repo=$(cd -- "$probe_tools/../../.." && pwd)
build=${GOLDBERRY_LITEHTML_PROBE_BUILD:-"$repo/build/litehtml-probe"}
if [[ ! -f "$build/CMakeCache.txt" ]]; then
    printf 'Configure the litehtml probe with CMake in %s first.\n' "$build" >&2
    exit 2
fi
build=$(cd -- "$build" && pwd)
cmake --build "$build" --config Release --parallel 3
source_dir=$(sed -n 's/^litehtml_SOURCE_DIR:STATIC=//p' "$build/CMakeCache.txt" | tr -d '\r')

work=$(mktemp -d "$build/classifier.XXXXXX")
resource="dev/goldberry/html/natives/$target"
staging="$work/staging"
mkdir -p "$staging/$resource" "$staging/META-INF" "$work/classes" "$work/without-classifier"
cmake --install "$build" --config Release --component litehtml_probe --prefix "$staging/$resource"
if [[ ! -f "$staging/$resource/$library" ]]; then
    printf 'The configured build did not install the %s library %s.\n' "$target" "$library" >&2
    exit 1
fi
cp -- "$repo/LICENSE" "$staging/META-INF/LICENSE"
cp -- "$repo/NOTICE" "$staging/META-INF/NOTICE"
cp -- "$source_dir/LICENSE" "$staging/META-INF/litehtml-LICENSE.txt"
cp -- "$source_dir/src/gumbo/LICENSE" "$staging/META-INF/gumbo-LICENSE.txt"
cat > "$staging/META-INF/litehtml-probe-NOTICE.txt" <<'EOF'
This local probe classifier contains litehtml v0.10 and its bundled Gumbo parser.
See litehtml-LICENSE.txt and gumbo-LICENSE.txt in this directory.
EOF

classifier="$work/goldberry-html-probe-0-local-natives-$target.jar"
consumer="$work/litehtml-classifier-consumer.jar"
consumer_module='dev.goldberry.rehearsal.litehtml'
entry="$consumer_module/dev.goldberry.rehearsal.litehtml.ClassifierProbe"
consumer_source="$probe_tools/classifier-consumer"
application_source="$consumer_source/dev/goldberry/rehearsal/litehtml"
sources=("$consumer_source/module-info.java" "$application_source/ClassifierProbe.java")
java_options=(--enable-native-access="$consumer_module,dev.goldberry.natives")
javac_options=()
if $view; then
    package_export="dev.goldberry.html/dev.goldberry.html.litehtml=$consumer_module"
    javac_options+=(--add-exports="$package_export")
    java_options=(--enable-native-access="$consumer_module,dev.goldberry.natives,dev.goldberry.html"
        --add-exports="$package_export")
    if [[ $target == macos-aarch64 ]]; then
        java_options+=(-XstartOnFirstThread)
    fi
    entry="$consumer_module/dev.goldberry.rehearsal.litehtml.RetainedViewApp"
    sources+=("$application_source/RetainedViewApp.java")
    fixture_source="$repo/optional/html/src/test/resources/dev/goldberry/html/litehtml"
    fixture_target="$work/classes/dev/goldberry/rehearsal/litehtml"
    mkdir -p "$fixture_target"
    cp -- "$fixture_source/links.html" "$fixture_source/links.css" "$fixture_target/"
fi
if [[ $target == windows-x64 ]]; then
    jdk=$(cygpath -u "$jdk")
    renderer=$(cygpath -m "$renderer")
    # The caller supplies the JVM's Windows module path.
    export MSYS2_ARG_CONV_EXCL="--module-path=;${MSYS2_ARG_CONV_EXCL:-}"
fi
"$jdk/bin/jar" --create --file "$classifier" -C "$staging" .
"$jdk/bin/javac" -Xlint:all -Werror "${javac_options[@]}" --module-path="$modules" -d "$work/classes" "${sources[@]}"
"$jdk/bin/jar" --create --file "$consumer" -C "$work/classes" .

if [[ $target == windows-x64 ]]; then
    consumer=$(cygpath -m "$consumer")
fi
launch() {
    local classpath=$1
    shift
    "$jdk/bin/java" "${java_options[@]}" --module-path="$consumer$path_separator$modules" --class-path "$classpath" \
        -Dgoldberry.native.library="$renderer" --module "$entry" "$@"
}

launch "$classifier" "$@"
if $view; then
    printf 'Classifier and view jars: %s\n' "$work"
    exit
fi
if launch "$work/without-classifier" > "$work/without-classifier.log" 2>&1; then
    printf 'The consumer unexpectedly loaded the absent classifier.\n' >&2
    exit 1
fi
if ! grep -Fq 'Goldberry HTML parsed an ordinary document on the module path.' "$work/without-classifier.log" ||
   ! grep -Fq "Add the litehtml probe natives-$target classifier JAR to the class path." "$work/without-classifier.log"; then
    cat "$work/without-classifier.log" >&2
    exit 1
fi
printf 'Absent classifier produced the expected hint.\nClassifier and consumer jars: %s\n' "$work"
