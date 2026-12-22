#!/bin/bash
# Link and inspect the Linux-built object. Never launch the experimental image.
set -euo pipefail
umask 077

fail() { echo "$*" >&2; exit 1; }
[[ $(uname -sm) == "Darwin arm64" ]] || fail 'Use an Apple Silicon Mac with Xcode Command Line Tools.'
graal=${GRAALVM_HOME:-${JAVA_HOME:-}}
[[ -n $graal ]] || fail 'Set GRAALVM_HOME to the Apple Silicon GraalVM Community JDK used for ABI export.'
if [[ -d "$graal/Contents/Home" ]]; then graal="$graal/Contents/Home"; fi
graal=$(cd "$graal" && pwd)
for value in 'IMPLEMENTOR="GraalVM Community"' 'OS_ARCH="aarch64"' 'OS_NAME="Darwin"'; do
    grep -Fqx "$value" "$graal/release" || fail "Expected $value in $graal/release"
done

cd "$(dirname "$0")"
[[ ! -e link-check && ! -L link-check ]] || fail 'Move the previous link-check before linking again.'
libs="$graal/lib/static/darwin-aarch64"
svm="$graal/lib/svm/clibraries/darwin-aarch64"
archives=("$libs"/lib{java,nio,net,extnet,zip,prefs,management_ext}.a "$svm"/lib{jvm,libchelper,darwin}.a)
xcrun python3 -I -B - "$graal" "${archives[@]}" <<'PY'
from hashlib import sha256
import json
from pathlib import Path
import sys

report = json.loads(Path("inspection.json").read_text())
if (report["jni"] != "static" or report["architecture"] != "arm64"
        or report["filetype"] != "MH_OBJECT" or report["entry"] != "_main"):
    raise SystemExit("Expected an arm64 executable object built with static JNI")
if sha256(Path("counter.o").read_bytes()).hexdigest() != report["sha256"]:
    raise SystemExit("Digest mismatch for counter.o")

graal = Path(sys.argv[1])
release = graal / "release"
if "target_files" in report:
    expected = report["target_files"]
    if not isinstance(expected, dict):
        raise SystemExit("Invalid target file manifest")
    for path in [release, *map(Path, sys.argv[2:])]:
        name = path.relative_to(graal).as_posix()
        if not path.is_file() or expected.get(name) != sha256(path.read_bytes()).hexdigest():
            raise SystemExit(f"Missing or mismatched target file {name}")
elif 'GRAALVM_VERSION="25.6.5.1"' not in release.read_text().splitlines():
    raise SystemExit("Legacy objects require GraalVM Community 25.6.5.1 (25i6)")
PY
for input in counter.o "${archives[@]}"; do
    [[ -s $input ]] || fail "Missing $input"
    xcrun lipo "$input" -verify_arch arm64
done

work=$(mktemp -d .link.XXXXXXXX)
trap 'rm -rf "$work"' EXIT
exe="$work/Counter"
xcrun nm -gjU counter.o > "$work/exports"
grep -Fxq _main "$work/exports" || fail 'Missing _main in counter.o'

# Use the executable linker's default error on unresolved references.
xcrun clang -arch arm64 -mmacosx-version-min=14.0 \
    -Wl,-no_compact_unwind -Wl,-dead_strip -Wl,-exported_symbols_list,"$work/exports" \
    counter.o "${archives[@]}" -framework Foundation -framework CoreFoundation \
    -framework SystemConfiguration -framework CoreServices -framework CFNetwork \
    -lobjc -ldl -lpthread -lz -o "$exe"
chmod 600 "$exe"
xcrun lipo "$exe" -verify_arch arm64
xcrun nm -gjU "$exe" | grep -Fx _main >/dev/null || fail 'Missing _main in Counter'
xcrun python3 -I -B - "$exe" <<'PY'
import subprocess
import sys

commands = subprocess.check_output(["xcrun", "otool", "-l", sys.argv[1]], text=True)
heaps = []
for section in commands.split("Section")[1:]:
    fields = {}
    for line in section.splitlines():
        parts = line.split()
        if parts and parts[0] == "Load":
            break
        if len(parts) >= 2:
            fields[parts[0]] = parts[1]
    if fields.get("sectname") == "__svm_heap":
        heaps.append(tuple(int(fields[k], 0) for k in ("addr", "offset", "size")))
if len(heaps) != 1 or any(v <= 0 or v % 16384 for v in heaps[0]):
    sys.exit("Expected one 16 KiB-aligned Native Image heap")
print("Verified 16 KiB heap alignment,", heaps[0][2], "bytes")
PY
(cd "$work" && xcrun otool -L Counter) > "$work/dependencies.txt"
cat "$work/dependencies.txt"
awk 'NR > 1 && $1 !~ /^\/(usr\/lib|System\/Library)\// { bad = 1 }
     END { exit (NR < 2 || bad) }' "$work/dependencies.txt" || fail 'Expected only macOS system libraries'
codesign --force --sign - "$exe"
codesign --verify --strict "$exe"
(cd "$work" && shasum -a 256 Counter > Counter.sha256)
mkdir link-check
mv "$exe" "$work/dependencies.txt" "$work/Counter.sha256" link-check/
echo 'Link check passed. Use bash smoke-object.sh to test a verified copy.'
