#!/usr/bin/env bash
# Package just the inputs used by both programs and their Windows controls.
set -euo pipefail
if [[ $# != 4 ]]; then
    echo "Usage: $0 builds-directory counter-modules windows-classifier.jar new-kit-directory" >&2
    exit 2
fi
umask 077
src=$(cd "$(dirname "$0")" && pwd)
builds=$(realpath "$1")
modules=$(realpath "$2")
classifier=$(realpath "$3")
kit=$(realpath -m "$4")
target="$builds/probe/graalvm-community-25.6.5.1+2.1"
if [[ -e "$kit.zip" ]]; then echo "Already exists: $kit.zip" >&2; exit 1; fi
mkdir -- "$kit"
cd "$kit"
for app in probe counter; do
    cp "$builds/$app/$app.obj" "$builds/$app/$app.obj.sha256" .
    sha256sum -c "$app.obj.sha256"
    mkdir "$app"
    cp "$src/$app/reachability-metadata.json" "$app/"
done
mkdir modules
cp "$modules"/*.jar modules/
cp "$classifier" windows-x64.jar
unzip -tq windows-x64.jar dev/goldberry/natives/windows-x64/{goldberry,goldberry-webview}.dll
tools="$builds/probe/host/bin"
"$tools/javac" -Xlint:all,-restricted -Werror -d classes "$src"/Windows{Check,Image,Object}.java \
    "$src/CounterJar.java" "$src/probe/WindowsProbe.java"
"$tools/javac" -Xlint:all -Werror -cp classes -d tests "$src"/Windows{Check,Image,Object}Test.java
"$tools/java" -cp classes:tests dev.goldberry.prototype.WindowsObjectTest
"$tools/java" -cp classes:tests dev.goldberry.prototype.WindowsImageTest
"$tools/java" -cp classes:tests dev.goldberry.prototype.WindowsCheckTest "$target"
"$tools/jar" --create --file check.jar --main-class dev.goldberry.prototype.WindowsCheck -C classes .
printf '%s\r\n' 'Private Windows x64 check. Extract the complete kit to a new folder.' \
    'Use an x64 Developer Command Prompt with Visual Studio 2022, Windows SDK and GraalVM CE 25i6.' \
    'From this folder run java -jar check.jar' \
    'Keep the windows-check-* directory containing build, link, inspection and smoke reports.' > README.txt
zip -q "$kit.zip" README.txt check.jar *.obj *.obj.sha256 modules/*.jar windows-x64.jar {counter,probe}/reachability-metadata.json
unzip -tq "$kit.zip"
cd ..
sha256sum "$(basename "$kit").zip" | tee "$kit.zip.sha256"
