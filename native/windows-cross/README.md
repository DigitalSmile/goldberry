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

On a Windows x64 runner with the matching CE 25i6 JDK, Visual Studio
x64 tools and Windows SDK, first build the native reference. In a
Developer Command Prompt with JDK tools on the path, run the following
from this directory.

```bat
javac -d classes probe\WindowsProbe.java
native-image -Ob --enable-native-access=ALL-UNNAMED -H:+UnlockExperimentalVMOptions -H:ConfigurationFileDirectories=probe -H:-UnlockExperimentalVMOptions -cp classes -o control dev.goldberry.prototype.windows.probe.WindowsProbe
control.exe
```

Record the compiler, SDK and library versions and the native link command.
Use the same JDK static libraries, SVM support libraries, runtime and
system imports when linking the Linux-generated object. Inspect the PE
machine, subsystem, imports and exception tables. Move the programs to
a clean Windows machine and compare `probe.exe` and `counter.exe --smoke`
with their native controls. Check the visible Counter buttons separately.
The probe checks Windows separators, a Unicode rename, WEPoll, asynchronous
I/O, a virtual-thread socket and a Win64 FFM callback through `qsort`.

[Verification and open checks](../../docs/verification.md#windows-x64-objects) ·
[Plan](../../docs/cross-compilation.md#windows-x64)
