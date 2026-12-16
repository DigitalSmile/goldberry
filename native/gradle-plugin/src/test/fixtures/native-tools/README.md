# Native compiler compatibility

Use this small Linux x64 project to test task ownership, model weaving,
Wrapper compatibility and configuration-cache reuse. The root application
keeps Goldberry's native tasks. The `app` project applies GraalVM Native
Build Tools first and selects its own executable name. Both projects load
the same Goldberry plugin JAR.

Set `JAVA_HOME` and `GRAALVM_HOME` to GraalVM Community 25.4.4.1.1.
Install the platform compiler and set `repository` to an absolute path to a
[local Maven repository](../../../../../../docs/releasing.md#rehearsing-locally)
with the matching Goldberry BOM and weaver. Run from the Goldberry root.

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:jar
version=$(sed -n 's/^goldberryVersion=//p' gradle.properties)
jar="$PWD/native/gradle-plugin/build/libs/gradle-plugin-$version-SNAPSHOT.jar"
work=$(mktemp -d)
cp -R native/gradle-plugin/src/test/fixtures/native-tools/. "$work/"
printf 'pluginJar=%s\ngoldberry.repository=%s\n' "$jar" "$repository" > "$work/gradle.properties"
./gradlew -p "$work" wrapper --gradle-version 9.1.0 \
    --gradle-distribution-sha256-sum a17ddd85a26b6a7f5ddb71ff8b05fc5104c0202c6e64782429790c933686c806
cd "$work"
./gradlew --configuration-cache :app:goldberryDoctor :app:nativeRun :app:nativeTest
./gradlew --configuration-cache :app:goldberryDoctor :app:nativeRun :app:nativeTest
```

For an offline run, supply a local Maven mirror with `-PtoolsRepository=<path>`
for the GraalVM plugin marker, implementation, metadata ZIP, JUnit and
transitive artifacts. Use a cached or local verified Wrapper distribution.

Expect `app/build/native/nativeCompile/qualified`, the message
`Native application on JDK 25` and a passing test in both JUnit runs.
Confirm the second build reuses the configuration and all four weaving
stamps exist under `app/build/tmp`. This project deliberately has no GUI,
native desktop libraries, remote builder or guest OS.
