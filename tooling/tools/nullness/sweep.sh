#!/usr/bin/env bash
# Adopts JSpecify one module at a time, driven by NullAway's own diagnostics.
#
# Each pass compiles, feeds what NullAway reported to `annotate.py`, and compiles
# again. It stops when the module is clean or when a pass changes nothing, which
# means what is left needs a person. See https://goldberry.dev/docs/contributing/testing.html#static-analysis.
set -uo pipefail
module="${1:?usage: sweep.sh <module directory> [max-passes]}"
if [[ ! -d "$module" && -d "optional/$module" ]]; then
    module="optional/$module"
elif [[ ! -d "$module" && -d "native/$module" ]]; then
    module="native/$module"
elif [[ ! -d "$module" && -d "tooling/$module" ]]; then
    module="tooling/$module"
fi
project_path="${module//\//:}"
if [[ "$project_path" == "tooling:build-logic" ]]; then
    project_path="build-logic"
fi
passes="${2:-8}"
log=$(mktemp)

for i in $(seq 1 "$passes"); do
    # `--rerun`: a warning is printed once, by the compile that finds it, and an
    # UP-TO-DATE task replays nothing, so an already-built module looked clean.
    ./gradlew ":${project_path}:compileJava" --rerun -Pgoldberry.lenient -Pgoldberry.nullaway=warn --no-daemon >"$log" 2>&1
    status=$?
    # `-Pgoldberry.nullaway=warn` makes javac print NullAway's findings as
    # warnings, and everything below reads `error:`. Without this a sweep saw
    # nothing and declared the module clean after one pass.
    sed -i 's/warning: \[NullAway\]/error: [NullAway]/' "$log"
    count=$(grep -c 'error: \[NullAway\]' "$log" || true)
    other=$(( $(grep -c 'error:' "$log" || true) - count ))
    echo "pass $i: $count NullAway, $other other errors"
    # Counting only NullAway made a syntax error this tool introduced look like
    # success. The build's own verdict is what "clean" means.
    if [ "$other" -gt 0 ]; then
        echo "the previous pass broke the build -- stopping so it can be read:"
        grep 'error:' "$log" | grep -v NullAway | sed 's|.*/goldberry/||' | sort -u | head -20
        rm -f "$log"; exit 2
    fi
    if [ "$status" -eq 0 ] && [ "$count" -eq 0 ]; then echo "clean"; rm -f "$log"; exit 0; fi
    before=$(git diff --stat -- "$module" | tail -1)
    python3 "$(dirname "$0")/annotate.py" "$log"
    after=$(git diff --stat -- "$module" | tail -1)
    [ "$before" = "$after" ] && { echo "no progress; the rest needs a person"; break; }
done
grep 'error: \[NullAway\]' "$log" | sed 's|.*/goldberry/||' | sort -u | head -30
rm -f "$log"
exit 1
