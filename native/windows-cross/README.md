# Windows x64 applications from Linux and Apple Silicon

[Run the executables on Windows](#run-on-windows) or
[build them on Linux without Docker](#build-on-linux-without-docker).
This standalone experiment builds a [provider probe](probe/WindowsProbe.java)
and the [Counter](../gradle-plugin/src/test/fixtures/counter/README.md).
For an application project, use the [Gradle Windows target](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-windows-x64)
on Linux x64, Linux ARM64 or Apple Silicon. The plugin shares the builder
and object checks below.

## Build on Linux ARM64

Set `GRAALVM_HOME` to the Linux AArch64 GraalVM CE 25i6 installation.
Put LLVM's COFF linker `lld-link` on `PATH`. Use the same pinned
[Windows x64 import archives](#prepare-the-inputs) as on Linux x64.
In the application project, set `CATALOG_SHA256` to the digest of the
trusted catalog ZIP and run

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=windows-x64 \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
./gradlew goldberryCrossCompile -Pgoldberry.targets=windows-x64 \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The AArch64 compiler runs on Linux and reads the Windows JDK as data.
The host check verifies the Linux ARM64 foreign linker and the Win64
image calling convention separately. The object check rejects Linux
ARM64 provider symbols and requires AMD64 COFF. Transfer only
`build/goldberry/cross/windows-x64/distribution/` and the adjacent
`result.json` to Windows. Check the hash and [run the application](#run-on-windows)
there. For the standalone probe use the Linux procedure below.

## Build on Apple Silicon

Use the Mac GraalVM CE 25i6 JDK, Apple Command Line Tools and LLVM's
`lld-link` on `PATH`. Set `CRT` and `SDK` to the [pinned Microsoft
archives](#prepare-the-inputs) and `CATALOG_SHA256` to the digest of
a trusted candidate ZIP. In a project using the application plugin run

```sh
./gradlew goldberryCrossCheck -Pgoldberry.targets=windows-x64 \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK"
./gradlew goldberryCrossCompile -Pgoldberry.targets=windows-x64 \
    -Pgoldberry.windowsCrt="$CRT" -Pgoldberry.windowsSdk="$SDK" \
    -Pgoldberry.crossCatalogSha256="$CATALOG_SHA256"
```

The Mac checks the C link, builds the application's AMD64 COFF object
and links a PE32+ console executable. Only the Mac JDK runs during
compilation. A case-insensitive build directory works with the plugin.
Keep the CRT, SDK and compiler files local. Move
`build/goldberry/cross/windows-x64/distribution/` to Windows with
the adjacent `result.json`. Check the executable hash against the
report. For the Gradle Counter, run `.\hello.exe --smoke`, then
`.\hello.exe` to check the visible buttons.
[Mac verification](../../docs/verification.md#apple-silicon-to-windows-x64)

To exercise the Windows providers through Gradle, use a separate copy
of the [Counter project](../gradle-plugin/src/test/fixtures/counter/README.md).
Copy [WindowsProbe.java](probe/WindowsProbe.java) into
`src/main/java/dev/goldberry/prototype/windows/probe/` and
[reachability-metadata.json](probe/reachability-metadata.json) into a new
`probe/` directory at the project root. Keep the module name
`com.example.hello`. In the Groovy build script set

```groovy
application.mainClass = 'dev.goldberry.prototype.windows.probe.WindowsProbe'
goldberry.nativeImageArgs = [
    '--enable-native-access=com.example.hello',
    "-H:ConfigurationFileDirectories=${file('probe').absolutePath}".toString()
]
```

Repeat the Windows build. In a Windows terminal run the staged
`.\hello.exe` without arguments. Look for `Windows x64 probe passed`.
The probe checks Win64 FFM and callbacks, Windows random number
generation, Unicode file operations and asynchronous loopback I/O.

## Run on Windows

Extract `Goldberry-Counter-windows-x64.zip` to a fresh folder or copy
the two executables from the Linux build below. Use Windows x64 with
the x64 Microsoft Visual C++ runtime installed. The applications
include their Java code and the Counter embeds its Goldberry DLLs.
Open a terminal in the folder containing the two executables.

```powershell
.\probe.exe
.\counter.exe --smoke
.\counter.exe
```

The first two commands should print `Windows x64 probe passed` and
`Goldberry counter smoke passed`. In the visible window, **Press me**
increments the label and **Reset** returns it to zero.

## Build on Linux without Docker

Run the following blocks in order from the repository root in the
same Bash session on Linux x64 or ARM64. Native Image produces Windows COFF
objects and LLVM's `lld-link` produces the executables. Wine is
optional for running the executables on Linux. The build needs no
Windows installation, Windows JDK execution or running container.

Use JDK 25 for Gradle, `java` and `javac`. Install GNU tar, unzip,
sha256sum and LLVM LLD (tested with 21.1.8). Set `lld` to the COFF
driver on your path, for example `lld-link-21` on Ubuntu. Use a
case-sensitive working directory for the library aliases.

### Prepare the inputs

Set these variables to absolute file or directory paths. Keep the
toolchain private and use Microsoft packages under their applicable
terms. The link uses just the two Microsoft archives below.

| Variable | Input |
|---|---|
| `linux` | Original CE 25i6 tarball for the host CPU, [Linux x64](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_linux-x64_bin.tar.gz) or [Linux ARM64](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_linux-aarch64_bin.tar.gz) |
| `windows` | Original [matching Windows x64 JDK ZIP](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_windows-x64_bin.zip) |
| `crt` | [Microsoft Visual C++ x64 CRT import libraries](https://download.visualstudio.microsoft.com/download/pr/67cf767c-5e71-47c2-a54a-cd5631e28942/9135b03c0df53c7a0aa9bef7230a1c2ff4263a0ee7baa7e419d034f484f6bb56/Microsoft.VC.14.44.17.14.CRT.x64.Store.base.vsix) from Visual Studio 2022, as a VSIX |
| `sdk` | [Microsoft.Windows.SDK.CPP.x64 10.0.26100.9457](https://api.nuget.org/v3-flatcontainer/microsoft.windows.sdk.cpp.x64/10.0.26100.9457/microsoft.windows.sdk.cpp.x64.10.0.26100.9457.nupkg) as a NuGet archive |
| `repo` | A [local Maven rehearsal repository](../../docs/releasing.md#rehearsing-locally) with the application plugin, weaver, toolkit and Windows classifier for the same version |
| `GRAALVM_HOME` | Extracted Linux CE 25i6 JDK home for catalog preparation |

Create a fresh output directory. The example uses the development snapshot.
Adjust `version` to match the artifacts in `repo`.

```bash
set -euo pipefail
umask 077
src=native/windows-cross
lld=${lld:-lld-link-21}
version=2026.4-SNAPSHOT
mkdir -p build/windows-cross
out=$(mktemp -d "$PWD/build/windows-cross/local.XXXXXXXX")
echo "$out"
./gradlew -Pgoldberry.skipNative=true :native:gradle-plugin:classes
mkdir "$out/app"
cp -r native/gradle-plugin/src/test/fixtures/counter/{gradle.properties,build.gradle,settings.gradle,src} "$out/app/"
fixture=(./gradlew -p "$out/app" -Pgoldberry.version="$version" -Pgoldberry.repository="$repo")
```

If you already have the [nine-release catalog](../../docs/verification.md#nightly-ce-manifests),
set `catalog` to that ZIP and skip the next block. Otherwise prepare
the Linux host to cache the entire pinned catalog without fetching a
second Windows JDK. Gradle can use `--offline` with populated caches.

```bash
pin=ec8fa5cd8e1f09d3df8a28d09566dd272f52fbde5e60741958ad7a988d69b6bb
case $(uname -m) in
    x86_64) host=linux-x64 ;;
    aarch64) host=linux-aarch64 ;;
esac
"${fixture[@]}" goldberryCrossPrepare -Pgoldberry.targets="$host" -Pgoldberry.crossCatalogSha256="$pin"
catalog="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/goldberry/toolchains/$pin/goldberry-toolchains.zip"
```

### Build an object

The script verifies the two JDK archive digests and the Windows ABI
member before preparing a private Linux JDK for each application.
The Windows archive supplies JMODs, security settings, static libraries
and symbol lists. The builder keeps the Windows DLL load for runtime.

```bash
apps=(probe)
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$out/probe"
```

For just the probe, skip to [Link with LLD](#link-with-lld). To build
the Counter too, use `goldberryNativeApplicationJar` for the woven
application and `installDist` for the dependencies. The ordinary
`build/libs/hello.jar` can pass JVM tests while leaving `counter.label`
unbound in Native Image. The builder checks both `Counter` and
`Counter$Commands` for the `BoundModel` interface. Keep the Windows
classifier separate from the module path.

```bash
"${fixture[@]}" -Pgoldberry.targets=windows-x64 installDist goldberryNativeApplicationJar
lib="$out/app/build/install/hello/lib"
modules="$out/modules"
classifier="$lib/goldberry-natives-$version-windows-x64.jar"
mkdir "$modules"
cp "$out/app/build/goldberry/native-application/hello.jar" \
    "$lib"/goldberry-{common,core,natives,widgets}-"$version".jar \
    "$lib"/jspecify-*.jar "$lib"/slf4j-api-*.jar "$modules/"
bash "$src/build-object.sh" "$linux" "$windows" "$catalog" "$out/counter" "$modules" "$classifier"
apps+=(counter)
```

The first compiler pass exits intentionally after writing seven C
queries. Native Image prints `Failed generating` followed by
`ExitAfterQueryCodeGeneration`. The script checks fingerprints, row
order and target files before enabling the measured cache with host
fallback disabled. The second pass produces the checked object and
a checksum. Keep the work tree private.

### Link with LLD

Use the exact archive versions above. The SDK filenames have mixed
case. Extract each import library under the name LLD will look up
and provide both case spellings requested by the object directives.
The Visual C++ runtime DLLs used to **run** a Windows program do
not supply the `.lib` files needed to **link** it.

```bash
echo "9135b03c0df53c7a0aa9bef7230a1c2ff4263a0ee7baa7e419d034f484f6bb56  $crt" | sha256sum -c -
echo "52bd17c63d3b6d268f385c358f34d0eb595b9c1deb3273855abd2ec5c095d132  $sdk" | sha256sum -c -
libs="$out/lib"
mkdir "$libs"
for file in msvcrt msvcprt vcruntime oldnames; do
    unzip -p "$crt" "Contents/VC/Tools/MSVC/14.44.35207/lib/x64/$file.lib" > "$libs/$file.lib"
done
ln -s msvcrt.lib "$libs/MSVCRT.lib"
ln -s oldnames.lib "$libs/OLDNAMES.lib"
unzip -p "$sdk" c/ucrt/x64/ucrt.lib > "$libs/ucrt.lib"
for file in kernel32 user32 uuid advapi32 ws2_32 secur32 iphlpapi userenv mswsock version ncrypt crypt32 winhttp psapi; do
    unzip -pC "$sdk" "c/um/x64/$file.lib" > "$libs/$file.lib"
done
```

Run the linker in the repository root. The two `LIBCMT` exclusions
cover case-sensitive library lookup. The probe also needs WinHTTP.
The Showcase reaches OS management beans, which require the target
JDK management archives and the Windows SDK's PSAPI import library.
The final check inspects each PE32+ image without executing it.

```bash
javac -d "$out/tools" "$src/WindowsImage.java"
for name in "${apps[@]}"; do
    dir="$out/$name"
    jdk="$dir/graalvm-community-25.6.5.1+2.1"
    (cd "$dir" && sha256sum -c "$name.obj.sha256")
    "$dir/host/bin/java" -cp "$dir/tools" dev.goldberry.prototype.WindowsObject "$dir/$name.obj" "$jdk"
    extra=()
    if [[ $name == probe ]]; then extra+=(winhttp.lib); fi
    "$lld" /machine:x64 /subsystem:console /incremental:no /filealign:4096 /timestamp:0 \
        /nodefaultlib:libcmt /nodefaultlib:LIBCMT /libpath:"$libs" /out:"$out/$name.exe" \
        "$dir/$name.obj" "$jdk"/lib/svm/clibraries/windows-amd64/{jvm,libchelper}.lib \
        "$jdk"/lib/static/windows-amd64/{java,net,nio,extnet,zip,prefs,sunmscapi,management,management_ext}.lib \
        msvcrt.lib kernel32.lib advapi32.lib ws2_32.lib secur32.lib iphlpapi.lib psapi.lib \
        userenv.lib mswsock.lib version.lib ncrypt.lib crypt32.lib "${extra[@]}"
    java -cp "$out/tools" dev.goldberry.prototype.WindowsImage "$out/$name.exe"
done
```

The executables are `$out/probe.exe` and, if built, `$out/counter.exe`.
Copy just the executables to Windows and follow [Run on Windows](#run-on-windows).
For an optional local smoke test on Linux x64 with Wine and the x64 runtime available,
set `wine` to the Wine launcher on your system and run

```bash
"$wine" "$out/probe.exe"
if [[ -f $out/counter.exe ]]; then "$wine" "$out/counter.exe" --smoke; fi
```

[Direct Linux verification](../../docs/verification.md#windows-link-without-docker)

## Windows handoff

For a separate MSVC comparison, use both object directories from
the same build. From Linux, install `zip` and prepare the private
test ZIP using the same modules and Windows classifier. This also
runs the PE tests and checks both input objects.

```sh
bash "$src/pack-check.sh" "$out" "$modules" "$classifier" "$out/Goldberry-Windows-x64-check"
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
The probe checks that the strong random source is SunMSCAPI's
`Windows-PRNG` and requests bytes from it. It checks the Win64 error
layout, Windows separators, a Unicode rename, WEPoll, asynchronous
I/O, a virtual-thread socket and a Win64 FFM callback through `qsort`.
The two Counter runs check the stylesheet, increment and Reset offscreen.

Keep the `windows-check-*` directory and console output for diagnosis.
It includes build and link logs, executable digests, import lists, unwind
counts and smoke logs. A missing success message or nonzero exit fails
the check. Compare on a clean Windows machine without developer tools
and check the visible Counter buttons separately.

## Local Docker check

The local `goldberry-msvc-local:14.44` image contains x64 MSVC, Windows
SDK libraries and Wine. Keep this image private. The Windows JDK and
application stay outside it. Set `jdk` to the extracted Windows CE 25i6
JDK home and `kit` to a fresh extraction of the verified test ZIP.
Use absolute paths and grant the container user write access only to
that kit directory. The example uses the local image's UID and GID.

```sh
docker run --rm --pull=never --user 1000:1000 --network none --read-only \
    --cap-drop ALL --security-opt no-new-privileges \
    --tmpfs /tmp:rw,exec,nosuid,nodev,size=3g,mode=1777,uid=1000,gid=1000 \
    --tmpfs /run/user/1000:rw,nosuid,nodev,size=16m,mode=0700,uid=1000,gid=1000 \
    --mount "type=bind,src=$jdk,dst=/jdk,readonly" \
    --mount "type=bind,src=$kit,dst=/work" \
    -e 'NATIVE_IMAGE_OPTIONS=-J-XX:ActiveProcessorCount=4 -J-Xmx4g --parallelism=4 -J-XX:-UsePerfData' \
    goldberry-msvc-local:14.44 wine64 /jdk/bin/java.exe -XX:-UsePerfData -XX:ActiveProcessorCount=4 -jar check.jar
```

Wine exercises Windows code on Linux. A clean Windows installation and
the visible desktop still need separate checks.

[Verification and open checks](../../docs/verification.md#windows-msvc-link-under-wine) ·
[Plan](../../docs/cross-compilation.md#windows-x64)
