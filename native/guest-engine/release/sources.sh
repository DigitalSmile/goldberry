#!/usr/bin/env bash
# Assemble the source asset on the Linux release runner.
set -euo pipefail

if [[ $# != 2 || ! -d $1 || ! -d $2 ]]; then
    echo "Usage: $0 <prepared-reims-dir> <existing-output-dir>" >&2
    exit 2
fi
unset GIT_DIR GIT_WORK_TREE GIT_COMMON_DIR GIT_INDEX_FILE GIT_OBJECT_DIRECTORY
engine=$(cd "$(dirname "$0")/.." && pwd -P)
repo=$(cd "$engine/../.." && pwd -P)
reims=$(cd "$1" && pwd -P)
out=$(cd "$2" && pwd -P)
asset="$out/sources.tar.gz"
if [[ -e $asset || -L $asset ]]; then
    echo "Refusing to replace $asset" >&2
    exit 1
fi

inputs=(LICENSE NOTICE native/guest-engine)
commit=$(git -C "$repo" rev-parse HEAD)
git -C "$repo" diff --exit-code --name-only "$commit" -- "${inputs[@]}"
python3 -B "$engine/prepare.py" --check "$reims"

scratch=$(mktemp -d "$out/.sources.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
root="$scratch/sources"
mkdir -p "$root/reims"
git -C "$repo" archive "$commit" -- "${inputs[@]}" | tar -xf - -C "$root"
# The verified port is staged. HEAD alone would archive unpatched Reims.
tree=$(git -C "$reims" write-tree)
git -C "$reims" archive "$tree" | tar -xf - -C "$root/reims"
for name in dtc keycodemapdb; do
    project="subprojects/$name"
    # keycodemapdb excludes tracked files from git archive with export-ignore.
    git -C "$reims/$project" checkout-index --all --prefix="$root/reims/$project/"
done

for file in LICENSE NOTICE native/guest-engine/release/{sources.sh,engine.properties} \
        reims/{LICENSE,COPYING,COPYING.LIB,pc-bios/README} \
        reims/subprojects/dtc/{README.license,BSD-2-Clause,GPL,libfdt/fdt.c} \
        reims/subprojects/keycodemapdb/{LICENSE.BSD,LICENSE.GPL2,data/keymaps.csv}; do
    if [[ ! -s $root/$file ]]; then
        echo "Missing tracked source or notice: $file" >&2
        exit 1
    fi
done

cat > "$root/README" <<EOF
Goldberry guest engine
Goldberry commit $commit
Patched Reims tree $tree

See native/guest-engine/README.md for prerequisites and build instructions.
The pinned source snapshot in reims/ already includes shared-engine.patch
and the dtc and keycodemapdb checkouts under reims/subprojects/.
See LICENSE and NOTICE for Goldberry, reims/LICENSE, reims/COPYING,
reims/COPYING.LIB, reims/pc-bios/README and each subproject's license files.
Reims includes prebuilt firmware and Python wheels. The snapshot preserves
those inputs. It excludes unpopulated submodules and host runtime packages.

The build script checks Git revisions and the patched index. To reproduce
the checkouts from the pins with network access, run from this directory
with a fresh work directory outside the archive, then build offline.

    work=\$(mktemp -d)
    python3 -B native/guest-engine/prepare.py "\$work/reims"
    native/guest-engine/build.sh "\$work/reims" "\$work/build"
EOF

timestamp=$(git -C "$repo" show -s --format=%ct "$commit")
tar -C "$scratch" --sort=name --mtime="@$timestamp" --owner=0 --group=0 --numeric-owner \
    -cf - sources | gzip -n > "$scratch/sources.tar.gz"
ln -T "$scratch/sources.tar.gz" "$asset"
