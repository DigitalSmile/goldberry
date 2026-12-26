"""Create an experimental Apple Silicon Native Image object with the host JDK."""

import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from zipfile import BadZipFile, ZipFile

from compatibility import INPUTS, compare_queries, identity, linux_host_arch, pair, target_manifest
from image_drift import inspect_analysis, inspect_runtime_code
from macho import PAGE_SIZE, inspect_image, macos_object, require_arm64

HERE = Path(__file__).resolve().parent
ARCHIVE = "graalvm-community-jdk-25i6-25.0.5.1_macos-aarch64_bin.tar.gz"
URL = "https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.6.5.1/" + ARCHIVE
DIGEST = "19ef5175f18fe2a957a5ec4cc3dd263a164e88ae621cf80ee1c715ede72469f0"
TARGET = "darwin-aarch64"
# The Windows builder also reads the Unix security policy and the target SCTP module.
# These are covered by the pinned CE tarball, outside the original ABI manifest.
WINDOWS_INPUTS = {"conf/security/java.security", "jmods/jdk.sctp.jmod"}
# The operating system MXBean used by Showcase loads management_ext. Its
# Darwin symbol manifest depends on java and jvm, both already in the link.
JDK_LIBRARIES = ("java", "nio", "net", "extnet", "zip", "prefs", "management_ext")
# Supply only missing classes. Replacing the host's default filesystem would
# also redirect the compiler's own file access to macOS.
CLASSES = {
    "java.base": (
        "sun/util/locale/provider/HostLocaleProviderAdapterImpl", "apple/security/AppleProvider",
        "apple/security/KeychainStore", "sun/nio/fs/Bsd", "sun/nio/fs/MacOSX",
        "sun/nio/fs/UTIFileTypeDetector", "sun/nio/fs/PollingWatchService",
        "sun/nio/ch/BsdAsynchronousChannelProvider", "sun/nio/ch/KQueue",
    ),
    "java.prefs": ("java/util/prefs/MacOSXPreferences",),
    "jdk.net": ("jdk/net/MacOSXSocketOptions",),
}


def checksum(path):
    digest = sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


# Supplement only the exact earlier CE 25i6 exports. The verified Mac archive
# supplies the missing measurements. Any other ZIP must carry the full set.
FIRST_ABI = "06eec535f662676b667ec972c37db2fbad2845abcb46271010c261085c2c1cf0"
LIBNET_ABI = "605e6859ce9eabbfae3f6e8290e30ab0e636d3232e2bb975bc3647bbf70b6f76"
LIBNET = "ccb8a032d818ba7aad39a272bba5f55e761d65fd01bd625d5625ec393ad8abbf"
MANAGEMENT = {
    "lib/static/darwin-aarch64/libmanagement_ext.a": "244031570b5a018396def3f9c8788d3124757682700618d981144330958932de",
    "lib/static/darwin-aarch64/libmanagement_ext.a.symbols": "d46b2452e3a895f295adb23ffb0a8e3cb933c08c1d548552af4043403a3ccb71",
    "lib/libmanagement_ext.dylib": "59c7d35d1b5083ae3eae1dd5e24bbdfa869d4f1b7f4a3bbbb5e04714f2554e16",
}


def measured_target_inputs(abi):
    """Share fingerprint checks between the Gradle driver and the standalone linker kit."""
    extra = {
        FIRST_ABI: {**MANAGEMENT, "lib/libnet.dylib": LIBNET},
        LIBNET_ABI: MANAGEMENT,
    }.get(checksum(abi))
    return target_manifest(abi, supplemental=extra)


def stage_target(archive, work, jdk, expected=None, *, windows=False):
    """Read only measured target files. Legacy exports require the original verified tarball."""
    archive_digest = checksum(archive)
    if (expected is None or windows) and archive_digest != DIGEST:
        raise ValueError("Unrecognized Mac archive SHA-256. Export its ABI with the current native-build.sh.")
    required = INPUTS | WINDOWS_INPUTS if windows else INPUTS
    libs = jdk / "lib/static" / TARGET
    svm = jdk / "lib/svm/clibraries" / TARGET
    if any(not path.resolve().is_relative_to(jdk.resolve()) for path in (libs, svm)):
        raise ValueError("Target library directories must stay inside the private JDK")
    (svm / "glibc").mkdir(parents=True)
    libs.mkdir(parents=True)
    found = {}
    with tarfile.open(archive, "r|gz") as tar:
        for entry in tar:
            name = entry.name.partition("/Contents/Home/")[2]
            if name not in required:
                continue
            if not entry.isfile() or name in found or entry.size > 128 * 1024 * 1024:
                raise ValueError(f"Invalid or duplicate Mac input: {name}")
            with tar.extractfile(entry) as source:
                data = source.read()
            found[name] = sha256(data).hexdigest()
            if name in INPUTS and expected is not None and expected.get(name) != found[name]:
                raise ValueError(f"Mac input differs from ABI export: {name}")
            if name == "release":
                mac_release = identity(data.decode(), "Darwin", "aarch64")
            elif windows and (name.startswith("jmods/") or name in WINDOWS_INPUTS):
                path = work / "target" / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
            elif name.startswith("jmods/"):
                (work / Path(name).name).write_bytes(data)
            elif name.endswith((".a", ".a.symbols")):
                with (jdk / name).open("xb") as output:
                    output.write(data)
    if found.keys() != required:
        raise ValueError(f"Missing target inputs: {sorted(required - found.keys())}")
    differences = {}
    # On Windows the shared patch builder selects target classes and merges shared ones.
    jmods = work / "target/jmods" if windows else work
    for module, prefixes in CLASSES.items():
        with ZipFile(jmods / (module + ".jmod")) as target, ZipFile(jdk / "jmods" / (module + ".jmod")) as host:
            # A byte difference is a review lead, not proof that a method is reachable.
            common = set(target.namelist()) & set(host.namelist())
            differences[module] = sorted(name[8:-6] for name in common
                                         if name.startswith("classes/") and name.endswith(".class")
                                         and target.read(name) != host.read(name))
            if windows:
                continue
            for name in set(target.namelist()) - common:
                path = name.removeprefix("classes/")
                if path.startswith(prefixes) and path.endswith(".class"):
                    dest = work / module / path
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    dest.write_bytes(target.read(name))
    return mac_release, found, archive_digest, differences


def stage_compiler(home, host, work, archive, abi, expected, *, windows=False):
    jdk = work / "jdk"
    shutil.copytree(home, jdk, symlinks=True)
    target, files, digest, differences = stage_target(archive, work, jdk, expected, windows=windows)
    checks = pair(host, target)
    checks.update(target_files=files, mac_archive_sha256=digest, abi_sha256=checksum(abi),
                  differing_shared_classes=differences)
    return jdk, checks


def import_abi(archive, queries, cache):
    result = compare_queries(archive, queries, cache)
    if not result["match"]:
        files = set(result["changed_queries"] + result["missing_files"] + result["extra_files"])
        files.update(row["file"] for row in result["missing_rows"] + result["extra_rows"])
        detail = " in " + ", ".join(sorted(files)) if files else ""
        raise ValueError("ABI keys or C sources differ" + detail)
    return result


def inspect_application(data, log, entry, *, counter=False):
    report = inspect_image(data, entry)
    if b"SelectorProvider.Holder.INSTANCE must be initialized during image generation" in data:
        raise ValueError("The image retains the host selector initialization failure")
    if counter and not all(m in data for m in (b"com.example.hello.Hello", b"Goldberry counter smoke passed")):
        raise ValueError("Counter module or resources missing from the object")
    if b"libgoldberry.dylib" not in data:
        raise ValueError("Missing embedded libgoldberry.dylib")
    if counter and entry == "_main":
        for check in ("file", "socket"):
            if f"Goldberry {check} smoke passed".encode() not in data:
                raise ValueError(f"Missing {check} smoke check in the executable object")
    registrations = re.search(r"(\d+) downcalls and (\d+) upcalls registered", log)
    if not registrations or min(map(int, registrations.groups())) == 0:
        raise ValueError("Missing FFM registrations")
    # Class-name matches are clues for the runtime audit. They cannot establish
    # which path will execute or rule out inlined host constants.
    markers = ("LinuxFileSystemProvider", "LinuxNativeDispatcher", "EPollSelectorProvider",
               "EPollPoller", "SysVx64Linker", "LinuxAArch64Linker", "LinuxSocketOptions", "MacOSXFileSystemProvider",
               "KQueueSelectorProvider", "KQueuePoller", "MacOsAArch64Linker")
    report.update(downcalls=int(registrations[1]), upcalls=int(registrations[2]),
                  linked=False, executed=False, bytes=len(data), sha256=sha256(data).hexdigest(),
                  class_names_present=[name for name in markers if name.encode() in data])
    return report


def check_static_jni(imports, jdk):
    """Match Mach-O JNI references to the pinned Darwin library manifests."""
    required = {name[1:] for name in imports if name.startswith(("_Java_", "_JNI_OnLoad_"))}
    if not any(name.startswith("Java_") for name in required):
        raise ValueError("No static JNI method references")
    counts = {}
    for directory, names in ((jdk / "lib/static" / TARGET, JDK_LIBRARIES),
                             (jdk / "lib/svm/clibraries" / TARGET, ("jvm",))):
        for name in names:
            manifest = directory / f"lib{name}.a.symbols"
            symbols = set(manifest.read_text().splitlines())
            matches = required & symbols
            if matches:
                counts[manifest.name.removesuffix(".symbols")] = len(matches)
                required -= matches
    if required:
        raise ValueError("Missing Darwin JNI definitions: " + ", ".join(sorted(required)))
    return counts


def windows_builder(run, work):
    """Build the Unix runtime overrides with the private Windows JDK and check its JVM first."""
    sources = HERE.parent / "cross"
    classes = work / "tools"
    overrides = work / "overrides"
    target = work / "target"
    run("javac", "-d", classes, sources / "UnixBuilder.java", sources / "WindowsHostBuilder.java",
        sources / "WindowsHostBuilderTest.java", HERE / "DarwinRuntimeAudit.java", HERE / "DarwinProviderAudit.java")
    run("java", "-cp", classes, "dev.goldberry.prototype.WindowsHostBuilder", overrides,
        target / "jmods", "macos-aarch64")
    patches = {module: overrides / module for module in (*CLASSES, "jdk.sctp")}
    providers = "-Djava.security.properties=" + (overrides / "providers.properties").absolute().as_uri()
    run("java", "-Xverify:all", providers, *[f"--patch-module={m}={path}" for m, path in patches.items()],
        "-cp", classes, "dev.goldberry.prototype.WindowsHostBuilderTest", overrides, "macos-aarch64")
    run("javac", "--add-modules", "org.graalvm.nativeimage", "-d", work / "substitutions",
        sources / "WindowsHostProviders.java", sources / "UnixFeature.java")
    options = ["-J" + providers, "-J--add-opens=java.base/jdk.internal.module=ALL-UNNAMED",
               f"-J-Dgoldberry.unix.security={target / 'conf/security/java.security'}",
               "--features=dev.goldberry.prototype.unix.UnixFeature",
               # JCE retains the provider and its service descriptors in the image heap. KeychainStore stays lazy.
               "--initialize-at-build-time=apple.security.AppleProvider,apple.security.AppleProvider$ProviderService",
               # A null TCP provider from Windows makes bind fail before the image can reach kqueue.
               "--initialize-at-run-time=sun.net.NetHooks",
               "--initialize-at-run-time=java.net.DefaultInterface,sun.nio.ch.UnixDomainSockets,"
               "sun.nio.fs.UnixNativeDispatcher,dev.goldberry.prototype.unix.WindowsHostProviders"]
    return patches, options


def native_command(jdk, argfile, options, *, windows):
    """Bypass cmd.exe and keep long module paths out of the Windows process command line."""
    if not windows:
        return [jdk / "bin/native-image", *options]
    # Native Image accepts double-quoted tokens with escaped quotes and backslashes.
    # Its argument file is UTF-8 even if the console uses a different code page.
    tokens = list(map(str, options))
    if any(re.search(r"[\x00-\x1f\x7f-\x9f]", token) for token in tokens):
        raise ValueError("Native Image arguments must not contain control characters")
    with argfile.open("x", encoding="utf-8", newline="\n") as stream:
        for token in tokens:
            stream.write(json.dumps(token, ensure_ascii=False) + "\n")
    return [jdk / "lib/svm/bin/native-image.exe", f"@{argfile}"]


def run_builder(kit, work, jdk, abi, dynamic_jni=False, *, checks=None, check_only=False, application=None,
                windows=False):
    env = dict(os.environ, JAVA_HOME=str(jdk), GRAALVM_HOME=str(jdk), PATH=f"{jdk / 'bin'}{os.pathsep}{os.environ['PATH']}")
    overrides = work / "overrides"
    subs = work / "substitutions"

    def run(tool, *arguments, check=True, **kwargs):
        # CreateProcess resolves bare commands before applying the child's PATH.
        executable = jdk / "bin" / (tool + ".exe" if windows else tool)
        return subprocess.run([executable, *arguments], cwd=work, env=env, check=check, **kwargs)

    if windows:
        base = work / "target/jmods/java.base.jmod"
        patches, options = windows_builder(run, work)
    else:
        run("javac", "-d", work / "tools", HERE.parent / "cross/UnixBuilder.java", HERE / "DarwinBuilder.java",
            HERE / "DarwinRuntimeAudit.java", HERE / "DarwinProviderAudit.java")
        base = work / "java.base.jmod"
        run("java", "-cp", work / "tools", "dev.goldberry.prototype.DarwinBuilder", overrides,
            *([] if dynamic_jni and not base.exists() else [base]))
        run("javac", "--patch-module", f"java.base={HERE}/host", "-d", overrides / "java.base",
            *sorted((HERE / "host").glob("*.java")))
        run("javac", "--add-modules", "org.graalvm.nativeimage", "-d", subs, HERE / "DarwinProviders.java")
        patches = {m: work / m for m in CLASSES}
        patches["java.base"] = f"{work}/java.base:{overrides}/java.base"
        options = ["--initialize-at-run-time=dev.goldberry.prototype.DarwinProviders",
                   "--features=dev.goldberry.prototype.DarwinProviders$FileNames"]
    if not dynamic_jni:
        if checks is None:
            raise ValueError("Missing compiler and target checks")
        # Read the actual overrides after javac has finished writing the host adapters.
        # Run independently of the patched JVM, with the original host classes visible.
        audit = run("java", "-cp", work / "tools", "dev.goldberry.prototype.DarwinRuntimeAudit",
                    base, overrides, subs, *(["windows-x64"] if windows else []), stderr=subprocess.PIPE,
                    text=True, check=False)
        if audit.returncode:
            reason = "Runtime input audit failed: " + audit.stderr.strip()
            if not check_only:
                raise ValueError(reason)
            checks["blockers"].append(reason)
            return checks
        else:
            flags = (overrides / "target-flags.txt").read_text().splitlines()
            checks["runtime_inputs"] = {
                "open_flags": {name: int(value) for name, value in (line.split("=") for line in flags)},
                "methods": sorted((overrides / "audited-methods.txt").read_text().splitlines()),
                "providers": sorted((overrides / "audited-providers.txt").read_text().splitlines()),
            }
    for name in ("objectfile", "foreign"):
        patches["org.graalvm.nativeimage." + name] = overrides / name
    command = [
        *options, *[f"-J--patch-module={m}={path}" for m, path in patches.items()],
        "-J--add-exports=java.base/jdk.internal.foreign.abi.aarch64.macos=org.graalvm.nativeimage.foreign",
        "-J-Dsvm.targetArch=aarch64", "-J-Dsvm.targetName=Mac OS X", "--target=" + TARGET,
        "-march=compatibility", "--future-defaults=run-time-initialize-file-system-providers",
        "--initialize-at-run-time=sun.nio.ch.KQueue,sun.nio.ch.SocketOptionRegistry$LazyInitialization,"
        "sun.nio.fs.MacOSXNativeDispatcher,sun.nio.fs.BsdNativeDispatcher",
        "-H:+UnlockExperimentalVMOptions", f"-H:PageSize={PAGE_SIZE}",
    ]
    if application is None:
        resources = kit / "Counter.app/Contents/Resources"
        modules = os.pathsep.join(map(str, sorted((resources / "modules").glob("*.jar"))))
        with ZipFile(resources / "platform.jar") as jar:
            require_arm64(jar.read("dev/goldberry/natives/macos-aarch64/libgoldberry.dylib"), 6)
        image = "libcounter" if dynamic_jni else "counter"
        main_class = "Hello" if dynamic_jni else "DarwinCounter"
        # Unbound handles must use the target JVM. Retain the module's reachability metadata.
        args = [*(["--shared"] if dynamic_jni else []), "-J-Xmx4g", "--parallelism=4",
                "--exclude-config", ".*goldberry-natives-.*[.]jar", ".*native-image[.]properties",
                "--initialize-at-run-time=dev.goldberry.natives",
                "--enable-native-access=dev.goldberry.natives", "--module-path", modules,
                "-cp", f"{resources}/platform.jar", "--module", "com.example.hello/com.example.hello." + main_class]
    else:
        image = "application"
        args = list(application)
    args[args.index("-cp") + 1] += os.pathsep + str(subs)
    args = ["-H:-UnlockExperimentalVMOptions", "-Ob", *args, "-o", work / image]

    def native_image(phase, *extra):
        argfile = work / f"{phase}.args"
        cmd = native_command(jdk, argfile, [*command, *extra, *args], windows=windows)
        try:
            with (work / f"{phase}.log").open("wb") as log:
                subprocess.run(cmd, cwd=kit if application is not None else work, env=env, check=True,
                               stdout=log, stderr=subprocess.STDOUT)
        finally:
            if windows:
                argfile.unlink(missing_ok=True)

    queries = work / "queries"
    queries.mkdir()
    native_image("queries", "-H:+ExitAfterQueryCodeGeneration", f"-H:QueryCodeDir={queries}")
    cache = work / "cache"
    if checks is not None and not windows:
        checks["target_methods"] = sorted((overrides / "target-methods.txt").read_text().splitlines())
    if check_only:
        checks["abi"] = compare_queries(abi, queries, cache)
        if not checks["abi"]["match"]:
            checks["blockers"].append("ABI keys or C sources differ. Check the target and regenerate its export.")
        return checks
    comparison = import_abi(abi, queries, cache)
    temp = work / "temporary"
    temp.mkdir()
    if dynamic_jni:
        command.append("-H:JNILibraryLinkage=java:dynamic?,nio:dynamic?,net:dynamic?,zip:dynamic?,extnet:dynamic?,prefs:dynamic?")
    else:
        command.extend(["-H:+PrintHeapHistogram", "-H:+PrintAnalysisCallTree", "-H:PrintAnalysisCallTreeType=CSV"])
    native_image("image", "-H:+UseCAPCache", f"-H:CAPCacheDir={cache}", "-H:-QueryIfNotInCAPCache",
                 "-H:+ExitAfterRelocatableImageWrite", f"-H:TempDirectory={temp}")
    obj, = temp.glob(f"*/{image}.o")
    if not dynamic_jni:
        obj.write_bytes(macos_object(obj.read_bytes()))
    data = obj.read_bytes()
    report = inspect_application(data, (work / "image.log").read_text(encoding="utf-8", errors="replace"),
                                 "_run_main" if dynamic_jni else "_main", counter=application is None)
    report.update(abi_sha256=checksum(abi), jni="dynamic" if dynamic_jni else "static",
                  status="diagnostic only" if dynamic_jni else "unlinked, runtime checks pending")
    methods = overrides / "target-methods.txt"
    if methods.exists():
        report["target_methods"] = sorted(methods.read_text().splitlines())
    if not dynamic_jni:
        report["runtime_inputs"] = checks["runtime_inputs"]
        report["runtime_analysis"] = inspect_analysis(work / "reports")
        report["runtime_code"] = inspect_runtime_code(data, checks["runtime_inputs"]["open_flags"])
        report.update(mac_archive_sha256=checks["mac_archive_sha256"], target_files=checks["target_files"],
                      host=checks["host"], target=checks["target"], query_sha256=comparison["query_sha256"],
                      measurements_sha256=comparison["measurements_sha256"],
                      has_mac_query_fingerprints=comparison["has_mac_query_fingerprints"],
                      differing_shared_classes=checks["differing_shared_classes"])
        report.update(minimum_macos="14.0", page_size=PAGE_SIZE)
        report["jni_references"] = check_static_jni(report["imports"], jdk)
    out = work / "object"
    out.mkdir()
    obj.rename(out / obj.name)
    if dynamic_jni:
        for name in ("graal_isolate.h", "libcounter.h"):
            shutil.copy2(work / name, out)
    elif application is None:
        shutil.copy2(HERE / "link-object.sh", out)
        shutil.copy2(HERE / "smoke-object.sh", out)
    imports = report.pop("imports")
    report["undefined_symbols"] = len(imports)
    (out / "undefined-symbols.txt").write_text("".join(name + "\n" for name in imports))
    (out / "inspection.json").write_text(json.dumps(report, indent=2) + "\n")
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kit", type=Path, default=HERE.parent, help="Extracted counter kit")
    parser.add_argument("--abi", type=Path, required=True, help="Trusted ABI export from Apple Silicon")
    inputs = parser.add_mutually_exclusive_group(required=True)
    inputs.add_argument("--mac-archive", type=Path, help=ARCHIVE)
    inputs.add_argument("--download", action="store_true", help="Fetch the pinned Mac JDK for its classes and libraries")
    parser.add_argument("--output", type=Path, default=Path("darwin-object"))
    parser.add_argument("--check-only", action="store_true",
                        help="Check runtime bytecode, compiler sources and C queries. No machine code is generated.")
    args = parser.parse_args()
    arch = linux_host_arch()
    home = Path(os.getenv("GRAALVM_HOME") or os.environ.get("JAVA_HOME", "")).resolve()
    if not (home / "bin/native-image").is_file():
        parser.error(f"Set GRAALVM_HOME to GraalVM Community JDK 25 for Linux {arch}")
    host = identity((home / "release").read_text(), "Linux", arch)
    if not args.abi.is_file():
        parser.error("Missing ABI archive. Run bash native-build.sh --export-abi on Apple Silicon.")
    output = args.output.absolute()
    if output.resolve().is_relative_to(home):
        parser.error("Choose an output directory outside the host JDK")
    if not args.check_only and (output.exists() or output.is_symlink()):
        parser.error("Output already exists. Choose a new --output directory.")
    expected = measured_target_inputs(args.abi)
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent, prefix=".darwin-") as tmp:
        work = Path(tmp)
        archive = args.mac_archive
        if args.download:
            archive = work / ARCHIVE
            subprocess.run(["curl", "-fL", "--proto", "=https", "--proto-redir", "=https",
                            "-o", archive, URL], check=True)
            if checksum(archive) != DIGEST:
                parser.error("Downloaded Mac archive SHA-256 mismatch")
        print("Preparing a private GraalVM builder", file=sys.stderr, flush=True)
        jdk, checks = stage_compiler(home, host, work, archive, args.abi, expected)
        if checks["blockers"] and not args.check_only:
            parser.error(f"{checks['blockers'][0]}. Select the matching CE pair or diagnose with --check-only.")
        try:
            result = run_builder(args.kit.resolve(), work, jdk, args.abi, checks=checks, check_only=args.check_only)
        except subprocess.CalledProcessError:
            for log in ("image.log", "queries.log"):
                if (work / log).is_file():
                    print((work / log).read_text(), file=sys.stderr)
                    break
            raise
        if args.check_only:
            checks["status"] = "incompatible" if checks["blockers"] else "ready-for-object-build"
            print(json.dumps(checks, indent=2, sort_keys=True))
            return 1 if checks["blockers"] else 0
        result.rename(output)
        print((output / "inspection.json").read_text())
        print(f"Experimental unlinked object in {output}")


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, BadZipFile, tarfile.TarError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
