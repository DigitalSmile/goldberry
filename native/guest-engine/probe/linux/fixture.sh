#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 1 && ( $# != 2 || ( $2 != --native && $2 != --managed ) ) ]]; then
    echo "Usage: $0 <new-workspace> [--native|--managed]" >&2
    exit 2
fi
here=$(cd "$(dirname "$0")" && pwd -P)
repo=$(cd "$here/../../../.." && pwd -P)
version="$(sed -n 's/^goldberryVersion=//p' "$repo/gradle.properties")-SNAPSHOT"
mkdir -- "$1"
out=$(cd "$1" && pwd -P)
mkdir -p "$out/gradle/wrapper" "$out/app/src/main/java/dev/goldberry/counter"
cp "$repo/gradlew" "$out/"
cp "$repo"/gradle/wrapper/gradle-wrapper.{jar,properties} "$out/gradle/wrapper/"
cp "$here/fixture/settings.gradle" "$out/"
cp "$here/fixture/build.gradle" "$out/app/"
cp "$here/fixture/Counter.java" "$out/app/src/main/java/dev/goldberry/counter/"
if [[ $# == 2 ]]; then
    cp "$here/fixture"/{native.gradle,counter.c,support.c} "$out/app/"
    cp "$here/fixture/NativeCounter.java" "$out/app/src/main/java/dev/goldberry/counter/"
    metadata="$out/app/src/main/resources/META-INF/native-image/dev.goldberry/counter"
    mkdir -p "$metadata"
    cp "$here/fixture/reachability-metadata.json" "$metadata/"
    if [[ $2 == --managed ]]; then
        cat "$here/fixture/managed.gradle" >> "$out/app/build.gradle"
    fi
    echo "apply from: 'native.gradle'" >> "$out/app/build.gradle"
fi
cp "$repo/native/gradle-plugin/build/libs/gradle-plugin-$version.jar" "$out/plugin.jar"

repository="$out/repo/dev/goldberry"
mkdir -p "$repository"/goldberry-{weaver,core,bom}/"$version"
cp "$repo/native/weaver/build/libs/weaver-$version.jar" "$repository/goldberry-weaver/$version/goldberry-weaver-$version.jar"
cp "$repo/core/build/libs/goldberry-core-$version.jar" "$repository/goldberry-core/$version/"
cp "$repo/tooling/bom/build/publications/maven/pom-default.xml" "$repository/goldberry-bom/$version/goldberry-bom-$version.pom"
