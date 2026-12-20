# Windows x64 objects from Linux x64

This experiment builds a Windows AMD64 COFF object for a [provider probe](probe/WindowsProbe.java)
or the [Counter](../gradle-plugin/src/test/fixtures/counter/README.md).
The output still needs a Windows link and a target run. The application
plugin continues to use a configured hosted runner for Windows builds.

## Build an object

Start at the repository root on Linux x64. Use JDK 25 for Gradle. Have
Bash, GNU tar, unzip and sha256sum on the path. Set `linux` and `windows`
to the original GraalVM CE 25i6 archives for
[Linux x64](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_linux-x64_bin.tar.gz)
and [Windows x64](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_windows-x64_bin.zip).
Set `catalog` to the [nine-release catalog ZIP](../../docs/verification.md#nightly-ce-manifests).
The script pins both archives and the Windows ABI member by SHA-256.

Choose a new directory for each invocation. The build unpacks a private
Linux JDK there. Only its tools run. The Windows archive supplies JMODs,
static libraries and symbol lists. There is no SDK or tool download in
the script.

```sh
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:classes
mkdir -p build/windows-cross
bash native/windows-cross/build-object.sh "$linux" "$windows" "$catalog" build/windows-cross/probe
```

For the Counter, set `modules` to a directory containing the woven
`hello.jar` from the standalone fixture and its runtime module JARs.
The tested set included Goldberry common, core, natives and widgets,
JSpecify and SLF4J API. Keep platform classifiers outside that directory.
Set `classifier` to the matching `goldberry-natives-<version>-windows-x64.jar`.

```sh
bash native/windows-cross/build-object.sh "$linux" "$windows" "$catalog" \
    build/windows-cross/counter "$modules" "$classifier"
```

The first compiler pass exits intentionally after writing the seven C
queries. Native Image prints `Failed generating` followed by
`ExitAfterQueryCodeGeneration`. The build checks the exit code, query
fingerprints, row order and pinned target files before enabling the
measured cache with local fallback disabled. The second pass stops
after object generation. Check the top-level `probe.obj` or `counter.obj`
and its adjacent `.sha256` file. Keep the build directories private.
They contain the compiler, local paths and application data.

## Windows handoff

Keep the two build directories together. From Linux, prepare a private
test ZIP using the same module directory and Windows classifier as the
Counter build. This also runs the PE tests and checks both input objects.

```sh
bash native/windows-cross/pack-check.sh build/windows-cross "$modules" "$classifier" \
    build/windows-cross/Goldberry-Windows-x64-check
```

The ZIP contains application code, its dependencies, the object files,
a checker JAR and reachability metadata. Keep its SHA-256 separately.
It contains no JDK or Microsoft build tools.

On Windows x64 use an **x64 Native Tools Command Prompt for VS 2022**
with the Windows SDK installed. Set `JAVA_HOME` and `PATH` to the exact
Windows CE 25i6 JDK above. Verify the ZIP digest before extracting into
an empty directory. In that directory run

```bat
java -jar check.jar
```

The [checker](WindowsCheck.java) validates the JDK release and objects,
builds a native control for each program, and invokes the x64 MSVC
linker on each Linux object. It inspects the four PE files and runs
the programs from a new directory with spaces and a non-ASCII name.
The probe checks Windows separators, a Unicode rename, WEPoll, asynchronous
I/O, a virtual-thread socket and a Win64 FFM callback through `qsort`.
The two Counter runs check the stylesheet, increment and Reset offscreen.

Keep the `windows-check-*` directory and console output for diagnosis.
It includes build and link logs, executable digests, import lists, unwind
counts and smoke logs. A missing success message or nonzero exit fails
the check. Compare on a clean Windows machine without developer tools
and check the visible Counter buttons separately.

[Verification and open checks](../../docs/verification.md#windows-link-and-control-kit) ·
[Plan](../../docs/cross-compilation.md#windows-x64)
