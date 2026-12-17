#!/usr/bin/env bash
# Collect only the expected files from the three independent runner handoffs.
set -euo pipefail
if [[ $# != 2 || ! -d $1 ]]; then
    echo "Usage: $0 <runner-inputs> <new-release-directory>" >&2
    exit 2
fi
here=$(cd "$(dirname "$0")" && pwd -P)
inputs=$(cd "$1" && pwd -P)
tag=$("$here/tag.sh")
commit=$(git -C "$here" rev-parse HEAD)
mkdir "$2"
cd "$2"

collect() {
    local file=$1
    [[ -f $inputs/$file && ! -L $inputs/$file ]]
    cp "$inputs/$file" .
    if [[ $(sha256sum "$file") != "$(cat "$inputs/$file.sha256")" ]]; then
        echo "Checksum mismatch for $file" >&2
        exit 1
    fi
}

collect sources.tar.gz
tar -xOzf sources.tar.gz sources/README | grep -Fx "Goldberry commit $commit"
cp "$here/engine.properties" guest-engine.properties
for host in linux-x64 linux-arm64 macos-arm64; do
    file=goldberry-engine-$host.tar.gz
    collect "$file"
    launcher=GoldberryProbe/bin/GoldberryProbe
    if [[ $host == macos-arm64 ]]; then
        launcher=GoldberryProbe.app/Contents/MacOS/GoldberryProbe
    fi
    tar -xOzf "$file" engine.properties |
        diff -u <(cat "$here/engine.properties"; printf 'host=%s\nlauncher=%s\n' "$host" "$launcher") -
    digest=$(sha256sum "$file" | cut -d' ' -f1)
    printf 'sha256.%s=%s\n' "$host" "$digest" >> guest-engine.properties
    jq -n --arg host "$host" --arg name "$file" --arg sha256 "$digest" \
        --argjson bytes "$(stat -c '%s' "$file")" ' { $host, $name, $sha256, $bytes } '
done | jq -s --arg version "${tag#guest-engine-}" --arg commit "$commit" \
    --argjson abi "$(sed -n 's/^abi=//p' "$here/engine.properties")" \
    '{schemaVersion: 1, $version, $abi, $commit, archives: .}' > manifest.json
sha256sum *.tar.gz guest-engine.properties manifest.json > SHA256SUMS
sha256sum --check --strict SHA256SUMS
