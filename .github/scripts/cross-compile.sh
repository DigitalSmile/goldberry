#!/usr/bin/env bash
# Use the same selected inputs for preparation, compilation and cache replay.
set -euo pipefail

if [[ "$RUNNER_OS" == Windows ]]; then
    export PATH="$(cygpath -S):$PATH"
fi
IFS=',' read -r -a targets <<< "$TARGET_IDS"
gradle=(./gradlew -p "$E2E_PROJECT" --no-daemon --max-workers=1 --configuration-cache --console=plain
        "-Pgoldberry.targets=$TARGET_IDS" "-Pgoldberry.crossCatalogSha256=$CATALOG_SHA256")
for target in "${targets[@]}"; do
    tools="build/tools/$target"
    case "$target" in
        windows-x64) gradle+=("-Pgoldberry.windowsCrt=$tools/crt.vsix" "-Pgoldberry.windowsSdk=$tools/sdk.nupkg") ;;
        linux-x64|linux-aarch64)
            if [[ "$RUNNER_OS" != Linux ]]; then
                if [[ "$target" == linux-x64 ]]; then
                    gradle+=("-Pgoldberry.linuxX64Sysroot=$tools/sysroot")
                else
                    gradle+=("-Pgoldberry.linuxArm64Sysroot=$tools/sysroot")
                fi
            fi ;;
        macos-aarch64) ;;
        *) echo "Unknown target $target" >&2; exit 1 ;;
    esac
done

if [[ "$E2E_PROFILE" == counter-batch ]]; then
    # Resolve the dependencies and toolchain cache online, then require a complete offline build.
    "${gradle[@]}" goldberryCrossPrepare e2eInputs
    gradle+=(--offline --continue)
fi

result=0
"${gradle[@]}" goldberryCrossCompile e2eInputs || result=$?
if [[ "$result" != 0 ]]; then
    # GraalVM prints only the wrapper exception to output.log. Keep the nested
    # compiler cause without uploading the environment and JVM arguments.
    for report in "$E2E_PROJECT"/build/{tmp/goldberryCrossNativeImage*/*,native/goldberryCrossNativeImage*}/svm_err_*.md; do
        [[ -f "$report" ]] || continue
        awk '/^## Stack Trace/ { trace=1; next } /^## / { trace=0 } trace' "$report" | tee "${report%.md}.log"
    done
    if [[ "$E2E_PROFILE" != counter-batch ]]; then exit "$result"; fi
fi
for target in "${targets[@]}"; do
    # --continue can finish other distributions even when one compiler fails.
    if [[ "$result" != 0 && ! -f "$E2E_PROJECT/build/goldberry/cross/$target/result.json" ]]; then continue; fi
    python .github/scripts/cross_e2e.py stage "$HOST_ID" "$target" || result=1
done
if [[ "$result" != 0 ]]; then exit "$result"; fi

if [[ "$E2E_PROFILE" == counter-batch ]]; then
    # Foreign linking always rechecks the external tools. Replay just the saved task graph.
    replay="$E2E_PROJECT/build/configuration-replay.log"
    "${gradle[@]}" goldberryCrossCompile e2eInputs --dry-run | tee "$replay"
    grep -Fq 'Configuration cache entry reused.' "$replay" || {
        echo "Gradle did not reuse the offline multi-target configuration" >&2
        exit 1
    }
fi
