#!/usr/bin/env bash
# Build a Windows x64 object in a private Linux x64 or ARM64 CE 25i6 installation.
set -euo pipefail
if [[ $# != 4 && $# != 6 ]]; then
    echo "Usage: $0 linux.tar.gz windows.zip catalog.zip new-directory [counter-modules windows-classifier.jar]" >&2
    exit 2
fi

src=$(cd "$(dirname "$0")" && pwd)
plugin="$src/../gradle-plugin/build/classes/java/main"
linux=$(realpath "$1")
windows=$(realpath "$2")
catalog=$(realpath "$3")
if [[ $# == 6 ]]; then
    modules=$(realpath "$5")
    classifier=$(realpath "$6")
    unzip -tq "$classifier" dev/goldberry/natives/windows-x64/{goldberry,goldberry-webview}.dll
fi
if [[ ! -f "$plugin/dev/goldberry/gradle/application/cross/CapMeasurements.class" ]]; then
    echo 'Run ./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:classes first.' >&2
    exit 1
fi

umask 077
mkdir -- "$4"
cd -- "$4"
check() {
    [[ $(sha256sum < "$1") == "$2  -" ]] || { echo "Wrong SHA-256 for $1" >&2; exit 1; }
}
case $(uname -sm) in
    'Linux x86_64') check "$linux" d792848db26f1602f0a5cf2cd9279d9a652d32ab450d891ce616c9ca67e359d0 ;;
    'Linux aarch64') check "$linux" d8e6edf0009bb5d70c6a670eb030d36aa804795427306434c0f7f63c01435307 ;;
    *) echo 'Expected a Linux x64 or ARM64 compiler host' >&2; exit 1 ;;
esac
check "$windows" 1f534c46337f838880553c47f973a3d769b4058036288afcec930e2abddf06a1
abi=865b67692101f0f171ff1792eabfebc8a24466979d0a8b9e04f619ece758e0af
unzip -p "$catalog" "abi/$abi.zip" > abi.zip
check abi.zip "$abi"

mkdir host queries temp
tar -xzf "$linux" --strip-components=1 -C host
target=graalvm-community-25.6.5.1+2.1
unzip -q "$windows" "$target/release" "$target/jmods/java.base.jmod" "$target/jmods/java.prefs.jmod" \
    "$target/jmods/jdk.net.jmod" "$target/jmods/jdk.crypto.mscapi.jmod" "$target/conf/security/java.security" \
    "$target/lib/static/windows-amd64/*" "$target/lib/svm/clibraries/windows-amd64/*"
export JAVA_HOME="$PWD/host" GRAALVM_HOME="$PWD/host" PATH="$PWD/host/bin:$PATH"
# The Linux driver always scans this directory, even for object-only Windows builds.
mkdir -p host/lib/svm/clibraries/windows-amd64/glibc
javac -Xlint:all -Werror -cp "$plugin" -d tools "$src/../cross/UnixBuilder.java" \
    "$src/WindowsBuilder.java" "$src/WindowsBuilderTest.java" "$src/WindowsObject.java" \
    "$src/CounterJar.java"
if [[ $# == 6 ]]; then
    java -cp tools dev.goldberry.prototype.CounterJar "$modules/hello.jar"
fi
javac -Xlint:all -Werror --add-modules org.graalvm.nativeimage -d subs \
    "$src/WindowsProviders.java" "$src/WindowsFeature.java"
jmod extract --dir patch/mscapi "$target/jmods/jdk.crypto.mscapi.jmod"
java -cp tools dev.goldberry.prototype.WindowsBuilder patch "$target"
provider=host/lib/svm/builder/jdk.crypto.mscapi.jar
jar --create --file "$provider" -C patch/mscapi/classes .
# Bring the Windows service ordering into the builder without selecting a Windows RNG for Linux.
grep '^security\.provider\.[0-9]*=' "$target/conf/security/java.security" > patch/providers.properties
provider_args=(--add-modules=jdk.crypto.mscapi "-Djava.security.properties=$PWD/patch/providers.properties"
    --add-exports=java.base/{jdk.internal.util,sun.security.util,sun.security.internal.spec,sun.security.rsa}=jdk.crypto.mscapi)
java -Xverify:all --patch-module=java.base=patch/java.base --patch-module=java.prefs=patch/java.prefs \
    --patch-module=jdk.net=patch/jdk.net --module-path "$provider" "${provider_args[@]}" \
    -cp tools dev.goldberry.prototype.WindowsBuilderTest patch/objectfile

if [[ $# == 4 ]]; then
    name=probe
    javac -Xlint:all,-restricted -Werror -d classes "$src/probe/WindowsProbe.java"
    app=(--enable-native-access=ALL-UNNAMED -H:ConfigurationFileDirectories="$src/probe"
        -cp classes:subs dev.goldberry.prototype.windows.probe.WindowsProbe)
else
    name=counter
    # Native Image reads per-jar reachability metadata only with explicit module path entries.
    printf -v module_path '%s:' "$modules"/*.jar
    app=(--enable-native-access=dev.goldberry.natives -H:ConfigurationFileDirectories="$src/counter"
        --exclude-config '.*goldberry-natives-.*[.]jar' '.*native-image[.]properties'
        --initialize-at-run-time=dev.goldberry.natives -cp "$classifier:subs"
        --module-path "${module_path%:}" --module com.example.hello/com.example.hello.Hello)
fi

image=(native-image --target=windows-amd64 -J-Dsvm.targetArch=amd64 -march=compatibility -Ob -J-Xmx5g --parallelism=6
    "${provider_args[@]/#/-J}" -J-Dgoldberry.windows.security="$PWD/$target/conf/security/java.security"
    --future-defaults=run-time-initialize-file-system-providers
    --initialize-at-run-time=sun.nio.ch.WEPoll,sun.nio.ch.PipeImpl,sun.nio.ch.UnixDomainSockets
    -J--add-opens=java.base/jdk.internal.module=ALL-UNNAMED --features=dev.goldberry.prototype.windows.WindowsFeature
    -J--add-exports=java.base/jdk.internal.foreign.abi.x64.windows=org.graalvm.nativeimage.foreign
    -J--patch-module=java.base="$PWD/patch/java.base" -J--patch-module=java.prefs="$PWD/patch/java.prefs"
    -J--patch-module=jdk.net="$PWD/patch/jdk.net"
    -J--patch-module=org.graalvm.nativeimage.objectfile="$PWD/patch/objectfile"
    -J--patch-module=org.graalvm.nativeimage.foreign="$PWD/patch/foreign"
    -o "$name" -H:+UnlockExperimentalVMOptions
    -H:CLibraryPath="$PWD/$target/lib/static/windows-amd64,$PWD/$target/lib/svm/clibraries/windows-amd64")
"${image[@]}" -H:+ExitAfterQueryCodeGeneration -H:QueryCodeDir="$PWD/queries" -H:-UnlockExperimentalVMOptions "${app[@]}"
java -cp "tools:$plugin" dev.goldberry.gradle.application.cross.WindowsMeasurements abi.zip queries host "$target" cache
"${image[@]}" -H:+UseCAPCache -H:CAPCacheDir="$PWD/cache" -H:-QueryIfNotInCAPCache \
    -H:+GenerateEmbeddedResourcesFile -H:+ExitAfterRelocatableImageWrite -H:TempDirectory="$PWD/temp" \
    -H:-UnlockExperimentalVMOptions "${app[@]}" | tee compile.log
object=(temp/SVM-*/"$name.obj")
java -cp tools dev.goldberry.prototype.WindowsObject "${object[@]}" "$target"
grep -Eq '[1-9][0-9]* downcalls and [1-9][0-9]* upcalls registered' compile.log || {
    echo 'Missing foreign call metadata' >&2
    exit 1
}
if [[ $name == counter ]]; then
    for resource in com/example/hello/hello.{kdl,css} dev/goldberry/natives/windows-x64/{goldberry,goldberry-webview}.dll; do
        grep -Fq "\"name\":\"$resource\"," embedded-resources.json || { echo "Missing $resource" >&2; exit 1; }
        if grep -Fq "\"name\":\"$resource\",\"is_missing\":true" embedded-resources.json; then
            echo "Missing $resource" >&2
            exit 1
        fi
    done
fi
cp "${object[0]}" "$name.obj"
sha256sum "$name.obj" | tee "$name.obj.sha256"
