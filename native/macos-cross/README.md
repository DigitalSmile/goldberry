# Goldberry Counter on Apple Silicon

For an application project on Linux x64, Linux ARM64 or Windows x64, use the
[Gradle Apple Silicon target](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-for-macos-arm64).
The plugin shares this kit's Mach-O inspection and LLVM linker checks.

On Linux ARM64, use the Linux AArch64 CE JDK, Python 3.10+ and an
ARM64 build of LLVM's `ld64.lld`. Select `macos-aarch64` as the target.
The Linux and Mac JDKs share a CPU architecture but differ in object
format, calling convention, file flags and network providers. The
compiler keeps Linux HotSpot and the Linux runtime during the build.
The application uses the Mac AArch64 foreign linker and kqueue.
The image uses UTF-8 for paths even when the Linux compiler runs in the
C locale. The file smoke test exercises Cyrillic and Chinese filenames.

The [Windows host adapter](../../docs/snapshot/goldberry-gradle-plugin.md#cross-compile-on-windows-x64)
is experimental. Use x64 Developer PowerShell with GraalVM CE 25i6,
`cl.exe`, Python 3.10 or later as `python.exe` and LLVM's `ld64.lld.exe`
on `PATH`. Gradle passes application arguments to Python
as UTF-8 JSON. The private Windows Native Image driver reads its own
argument files so long module paths and spaces survive both launches.
The builder reads the Darwin modules and security configuration from the
pinned Mac archive. It checks the copied classes against those modules
and inspects the generated code, reachable methods, heap and signature.
Verification on a real Windows host and an Apple Silicon target is pending.
The standalone shell commands below cover the Mac controls and Linux host.

This prototype targets macOS 14 or newer on an ARM64 Mac. Extract the ZIP
and open a terminal in the extracted folder. The counter uses Goldberry's
Nord Dark theme, a KDL layout, CSS and a Java model. Press **Press me** to
increment the count and **Reset** to clear it.

## Run with a Mac JDK 25

Use an installed ARM64 JDK 25. The launcher reads `JAVA_HOME` or asks
`/usr/libexec/java_home` for a matching JDK. It starts the JVM on the
first thread. The first command checks the background pixel and clicks
**Press me** and **Reset** offscreen. The second opens the window.

```sh
./Counter.app/Contents/MacOS/Counter --smoke
./Counter.app/Contents/MacOS/Counter
```

## Build a native app on the Mac

Use Xcode Command Line Tools and an installed Apple Silicon GraalVM JDK.
`native-build.sh` never downloads GraalVM. It looks for `native-image` in
`GRAALVM_HOME`, then `JAVA_HOME`, then `PATH`. Either home can point to
the macOS `.jdk` bundle or its `Contents/Home` directory. All Java tools
come from the selected JDK. If none is found, the script stops with a
setup hint.

```sh
./native-build.sh
open "Counter Native.app"
```

The optional `--use-ci-graalvm` flag checks that the installed compiler
matches GraalVM Community 25.6.5.1 (25i6). The JDK version by itself
can be misleading. The GraalVM 25.0 LTS compiler fails during analysis
with `unexpected input could not be handled: linkToNative`. Goldberry's
FFM bindings use [build-time downcall support](https://github.com/oracle/graal/pull/13309).
The build prints the selected compiler and checks for this handler when
the builder JAR is available. The JVM launcher above can still use JDK 25.

The script builds the woven application into a shared library with
`native-image --shared`. It links the supplied LLVM object to the library's
`run_main` entry point with Apple Clang. The object forwards arguments and
the exit code on the original thread. The script checks the architecture,
relative library path and local signature. It runs the same file, socket
and offscreen checks as the Linux-built Mac executable before keeping
the bundle. This bundle needs no installed JVM. Both bundles are local
prototypes without Developer ID signing or notarization.

## Which parts have run

For the shared-image bundle, Linux produces the Java modules and the
ARM64 launcher from `launcher.ll`. The Mac builds the application image
and links the executable. The Linux control runs `DarwinCounter`
on the JVM and uses `Hello` for both native runs. The native Linux tests
cover the launcher, relocation and offscreen buttons. The macOS Goldberry
dylib comes from the `macos-aarch64` classifier.

For the single executable, Linux x64 generated the ARM64 application
object using the measured Apple Silicon ABI. The Mac linked and signed
the executable. A relocated copy passed the file and offscreen counter
checks on Apple Silicon. The interactive copy exited successfully.

Linux also linked the same object with LLVM and produced an ad hoc
signature. The exact Linux output passed signature verification, file
operations and the offscreen click on Apple Silicon. The user confirmed
that the visible counter responded to a click. This route needs no Mac
link step. Both routes use ABI measurements collected on Apple Silicon.

## Experimental application object on Linux

The Linux cross-build uses Native Image executable mode. The counter,
Java runtime and `_main` are in one ARM64 Mach-O object. The Mac link
check needs neither the LLVM launcher nor a separate `libcounter.dylib`.
Goldberry's own platform library remains embedded as a resource.
Keep this experiment separate from the working bundle above. An object
file is an input to the linker and cannot run on its own.

### Collect the target ABI once

On an Apple Silicon Mac with Xcode Command Line Tools and Python 3,
select an installed GraalVM Community JDK 25 using the same lookup order
as the app build. Use the Mac and Linux builds from the same sources.
Only 25.6.5.1 (25i6) has run the full Counter on Apple Silicon so far.
Run the following from the extracted counter kit.

```sh
bash native-build.sh --export-abi
```

`--export-abi-local` remains an alias for `--export-abi`. The export runs
Native Image's C annotation processor on an empty Java main and stops
before application analysis. Copy the resulting `Darwin-arm64-*.zip` to
Linux. Set `ABI` to its path and `MAC_ARCHIVE` to the corresponding
Mac JDK tarball. The ZIP contains C measurements, their checksums and
fingerprints of the C queries and 25 selected target files. Only accept
an export from a trusted producer. Checksums cannot identify the sender.

### Check a toolchain change

On Linux x64 or ARM64 with Python 3.10+, set `GRAALVM_HOME` to the
matching GraalVM Community JDK 25 for
[x64](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_linux-x64_bin.tar.gz)
or [ARM64](https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/graalvm-community-jdk-25i6-25.0.5.1_linux-aarch64_bin.tar.gz).
Run this in the extracted kit before trying a new pair.

```sh
python3 -B cross/cross.py --abi "$ABI" --mac-archive "$MAC_ARCHIVE" \
    --check-only > compatibility.json
```

The command patches a temporary builder, audits the compiled Java
methods and generates the Counter's C queries without creating an object.
A successful comparison exits 0 with `ready-for-object-build`. Check
`runtime_inputs` for the file flags, method descriptors and providers.
The heap and machine-code checks require a full object build.
Source or query mismatches exit 1 with `incompatible`. Inspect
`source_differences`, `abi.changed_queries`, `abi.missing_rows` and
`abi.extra_rows`. Bad inputs and compiler failures can instead print
an error to stderr. Check the exit code before using the report.

Choose a pair with matching JDK, compiler and SubstrateVM source
revisions. For changed target files, regenerate the export on the Mac.
If a fresh export still differs, check the generated C and application
dependencies. An application that adds queries may need a matching Mac
probe. Never fill gaps with Linux measurements. Review `target_methods`
and `differing_shared_classes` for changes to platform behavior.

### Generate the object

The build performs the same checks automatically. The preflight report
is optional.

```sh
python3 -B cross/cross.py --abi "$ABI" --mac-archive "$MAC_ARCHIVE"
```

Only the separate Linux script supports requesting a download explicitly
with `--download` (requires curl) in place of `--mac-archive` and its path.
That option still fetches only the digest-verified 25i6 archive.
For local archives the script verifies the files it uses against the
export, so repacking the same files is fine. The original 25i6 export
has no target or query manifests. Only its known measurements and the
original Mac archive are accepted on that path. Its report sets
`has_mac_query_fingerprints` to false.

The output directory `darwin-object/` contains `counter.o`,
`inspection.json`, `undefined-symbols.txt`, `link-object.sh` and
`smoke-object.sh`. Inspection
checks the CPU, object type, section and relocation bounds, public
`_main`, counter markers and FFM registrations. The builder checks JNI
references against the target archives' symbol lists. Other references
need the platform linker. The report records the digests and the JDK
methods that select target constants.

### Inspect runtime drift on Linux

The object build automatically checks for host behavior before producing
the handoff directory. No Mac connection or target execution is involved.
Look in `darwin-object/inspection.json` for three results.

| Field | Local check |
|---|---|
| `runtime_inputs` | Compare both branches of the patched Unix filesystem, socket and poller methods with the original JDK bodies. Verify the compiled platform and provider substitutions. |
| `runtime_analysis` | Inspect the current Native Image call tree and heap histogram. Require the target file, kqueue and FFM methods and an Apple Silicon FFM linker in the image heap. Reject known host implementation classes, including the Linux AArch64 linker. |
| `runtime_code` | Verify the actual ARM64 instructions applying append and truncate flags and setting the two poller defaults. The Linux link script repeats this check on the object it receives. |

The original Mac-tested object still used the Linux CPU-based read poller
policy. Rebuild it with this kit. The corrected image uses the Mac JDK's
inherited defaults. A mismatch or an unrecognized required instruction
pattern stops the build. These checks cover the Counter profile. A new
compiler may emit equivalent instructions that need a new check. Keep
the Apple Silicon smoke test for runtime paths outside these checks.

### Link on Linux

From the extracted kit on Linux x64 or ARM64, use the same Mac JDK inputs again.
Supply the path to LLVM's Darwin driver. The script checks the options
it needs and inspects the linked output. LLVM 21.1.8 was tested. Keep the
`ld64.lld` symlink alongside its `lld` binary. Choose a fresh output directory.

```sh
python3 -B cross/linux_link.py --object-dir darwin-object \
    --mac-archive "$MAC_ARCHIVE" --lld "$LLD" --output linux-linked
```

The script reads ten static archives and seven Mach-O clients from the
digest-checked Mac JDK. It uses the clients' recorded imports to write
temporary text stubs for five system libraries. The socket check needs
the CFNetwork imports recorded in `libnet.dylib`. Showcase uses the
operating system MXBean, which needs `libmanagement_ext.a`, its symbol
list and the system import evidence in `libmanagement_ext.dylib`.
The importer recognizes two earlier CE 25i6 exports by exact ZIP digest
and checks the missing inputs against pinned hashes. For other incomplete
manifests, repeat the ABI export before building. Unknown references fail
at link time. The script uses no Apple SDK and never runs the Mac binaries.

It checks the entry, deployment target, heap, symbol providers, chained
imports and ad hoc signature page hashes. It leaves the verified binary
without execute permissions in `linux-linked/link-check/`, with its
checksum and `inspection.json`. Copy the whole `linux-linked/` directory
to Apple Silicon. On the Mac, open a terminal in that copy and run

```sh
bash smoke-object.sh --ui
```

This path uses Xcode Command Line Tools for inspection and Python. It
needs no GraalVM installation or new link on the Mac. The script stages
one copy in the private directory `link-check/run/` using `ditto --qtn`
to preserve quarantine information. It verifies the digest, architecture,
signature and dependencies on every launch. It keeps that file in place
across retries and the interactive check. The original stays non-executable.

The ad hoc signature provides no publisher identity or notarization.
If macOS cannot verify the developer, check the ZIP digest against the
sender's value and see [Apple's guidance on security alerts](https://support.apple.com/en-us/102445).
If you trust the kit and approve Counter, repeat the command in the
same extracted folder. If the alert returns, record the exact message,
macOS version and Terminal output.
Stop if a checksum or signature check fails or macOS reports damage or
malware. Keep the executable and its original signature intact. The
Apple linker control below tests a separate executable.

### Link and test on Apple Silicon

For the Apple linker control, copy the whole `darwin-object/` output
directory to an Apple Silicon Mac. From that
directory, set `GRAALVM_HOME` or `JAVA_HOME` to the installed Apple Silicon
GraalVM Community JDK used for the export. The script checks the release
file and nine archives against the object report. Older reports require
25i6. Run with Xcode Command Line Tools installed.

```sh
bash link-object.sh
bash smoke-object.sh
```

The first command checks the object and links one executable. It checks
the ARM64 architecture, 16 KiB heap alignment, system dependencies and
ad hoc signature, then records a checksum in `link-check/`. Leave this
copy without execute permissions. Start in a new directory if you have
results from the earlier link-only kit.

The second command verifies a relocated copy and gives it fresh working,
home and temporary directories. It checks the filesystem, selector and
foreign linker, then tests exclusive create, append, symlinks, transfer,
flush and truncation. It checks the loopback interface and exchanges
bytes over a local socket with a virtual thread. The offscreen Counter
checks the background and verifies that **Press me** changes the count
to one and **Reset** restores zero. Both the native Mac control and the
cross-built executable should print all three lines.

```text
Goldberry file smoke passed
Goldberry socket smoke passed
Goldberry counter smoke passed
```

The smoke script gives the executable 60 seconds. A private JSON report
in `link-check/` records the macOS version, status and executable digest.
Terminal output can contain local paths.

For an interactive check run `bash smoke-object.sh --ui`. It repeats the
smoke check and starts the same executable with fresh directories only
after success. Test
**Press me** and **Reset**, then close the window. Check the displayed
count yourself. The UI report records only the process outcome.
Temporary directories keep test data separate. The process runs with
the current user's permissions.

### How the cross-build differs from a Mac build

The experimental builder redirects the object writer, FFM and NIO providers.
It uses a 16 KiB Native Image page size for Apple Silicon. The 25i6 object
writer leaves the target version unspecified. The kit adds the macOS 14
build-version command in verified empty header padding before hashing.
The JDK inlines file flags and socket options into Java bytecode. For
example, the Linux append bit requests truncation on Darwin. The builder
keeps the Linux method bodies for HotSpot and selects the Mac JMOD bodies
for the application where these integer constants differ. Earlier
diagnostic objects with dynamic JNI must stay unlinked.
It initializes Goldberry's foreign handles at runtime to keep Linux HotSpot
from generating ARM64 stubs. No performance results from a normal native
build apply here. The original `./native-build.sh --probe` still exercises
the stock Linux builder, which stops at the Darwin locale substitution.

## Rebuild from the Goldberry checkout

Use Linux x64 or ARM64 with Python 3.10+, GraalVM 25 on PATH, Clang 17+ or
libLLVM 21, and GCC with zlib development headers for the Linux control.
Set `LIBLLVM` to its shared library if the loader cannot locate it.
Use a matching local Maven publication with the weaver, common, core,
widgets, natives and the Mac ARM64 and Linux host classifiers. The default is
`2026.4-SNAPSHOT`. The script uses cached SLF4J API 2.0.20 and JSpecify
1.0.1. Pass `--cache` for a different Gradle `files-2.1` directory.

```sh
python3 -B native/macos-cross/build.py --repository "$GOLDBERRY_REPOSITORY" --linux-control
```

The output is `build/macos-cross/Goldberry-Counter-macos-arm64.zip`.
The build reuses the Gradle plugin's counter fixture without changing it.
