#!/usr/bin/env bash
# Stage a trusted worker image. Verify the actual archive before publishing it to the output directory.
set -euo pipefail
export LC_ALL=C COPYFILE_DISABLE=1
umask 022
if [[ $# != 2 || ! -d $1 || -L ${1%/} || ! -d $2 ]]; then
    echo "Usage: REIMS_SOURCE=<pinned-checkout> $0 <GoldberryProbe[.app]> <empty-output-dir>" >&2
    exit 2
fi
: "${REIMS_SOURCE:?Set REIMS_SOURCE to the pinned Reims checkout used for the build}"
case "$(uname -s)-$(uname -m)" in
    Linux-x86_64) host=linux-x64 ;;
    Linux-aarch64) host=linux-arm64 ;;
    Darwin-arm64) host=macos-arm64 ;;
    *) echo "Unsupported guest engine host" >&2; exit 1 ;;
esac
name=GoldberryProbe
launcher=$name/bin/$name
if [[ $host == macos-arm64 ]]; then
    name=GoldberryProbe.app
    launcher=$name/Contents/MacOS/GoldberryProbe
fi
here=$(cd "$(dirname "$0")" && pwd -P)
image=$(cd "$1" && pwd -P)
out=$(cd "$2" && pwd -P)
if [[ ${image##*/} != "$name" || $out/ == "$image/"* || -n $(ls -A "$out") ]]; then
    echo "Expected $name and a separate empty output directory" >&2
    exit 1
fi
if [[ -n $(find "$image" -type f -links +1 -print) ]]; then
    echo "Unsupported hard links inside the worker image" >&2
    exit 1
fi
scratch=$(mktemp -d "$out/.package.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
stage=$scratch/stage
mkdir -p "$stage/licenses"/{dtc,keycodemapdb} "$scratch/verify"
cp "$here/../../../LICENSE" "$here/../../../NOTICE" "$here/../"{shared-engine.patch,sources.ini} "$stage/"
cp "$REIMS_SOURCE"/{LICENSE,COPYING,COPYING.LIB,pc-bios/README} "$stage/licenses/"
cp "$REIMS_SOURCE/subprojects/dtc"/{BSD-2-Clause,GPL,README.license} "$stage/licenses/dtc/"
cp "$REIMS_SOURCE/subprojects/keycodemapdb"/{LICENSE.BSD,LICENSE.GPL2} "$stage/licenses/keycodemapdb/"
cp -R "$image" "$stage/"
asset=goldberry-engine-$host.tar.gz
(
    cd "$stage"
    cat "$here/engine.properties" > engine.properties
    printf 'host=%s\nlauncher=%s\n' "$host" "$launcher" >> engine.properties
    find "$name" -print0 | while IFS= read -r -d '' path; do
        if [[ ! $path =~ ^[A-Za-z0-9_./+-]+$ || -L $path || ! ( -d $path || -f $path ) ]]; then
            echo "Unsupported worker entry $path" >&2
            exit 1
        fi
    done
    if [[ $host == linux-* ]]; then
        ldd "$launcher" "$name/lib/runtime/lib/server/libjvm.so" "$name"/lib/app/libqemu-*.so |
            awk '$2 == "=>" { print $1; if ($3 == "not") exit 1 }' | sort -u > linux-libraries.txt
    fi
    owner=(--owner=0 --group=0)
    if [[ $(tar --version) == bsdtar* ]]; then owner=(--uid 0 --gid 0); fi
    tar --format=ustar --numeric-owner "${owner[@]}" -czf "$scratch/$asset" *
)
tar -xzf "$scratch/$asset" -C "$scratch/verify"
"$here/../probe/verify.sh" "$scratch/verify/$name" tcg
ln "$scratch/$asset" "$out/$asset"
