# Showcase cross-build fixture

This standalone build compiles the checkout's Showcase module with the
application plugin, published Java modules and native classifiers for
the selected destination. The plugin selects the desktop, Media and
Vector classifiers. This application also requests the LiteHTML engine.
Use a snapshot containing the portable Media metadata. A Media JAR
generated with only the Unix width of C `long` fails to register the
Windows VPX decoder calls. The hosted workflow waits for a matching
Snapshot run. For local builds, check that publication has finished
before resolving the libraries.

Use the same GraalVM CE 25i6 and target tools as the
[Counter workflow](../e2e/README.md). From the repository root, build the
plugin and prepare the Showcase resources, including its generated
catalogues and dictionary.

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:jar :example:processResources
```

For a native control on Apple Silicon, run

```sh
./gradlew -p native/cross/showcase --configuration-cache --max-workers=1 \
    test nativeDistribution e2eInputs -Pgoldberry.targets=macos-aarch64
native/cross/showcase/build/native/nativeDistribution/macos-aarch64/showcase \
    --smoke macos-aarch64 cpu
```

For a foreign image, run `goldberryCrossCompile e2eInputs` with
`-Pgoldberry.targets=<destination>`, the trusted catalog digest and
the [tool settings for that destination](../../../docs/snapshot/goldberry-gradle-plugin.md#build-several-targets-together).
The executable is in `build/goldberry/cross/<destination>/distribution/`.
Compare `build/e2e-inputs/<destination>.sha256` with the native
control before running it. Each manifest contains shared Java and
weaver dependencies plus only the destination's native classifiers.

Use a desktop session for `--smoke <destination> cpu` or
`--smoke <destination> gpu`. The GPU check requires a real composite and
fails on CPU fallback. When using `-Pgoldberry.repository=<path>`, use a
repository containing all Showcase modules and the four classifiers for
each requested target.
