"""Link the Apple Silicon object with LLVM using the measured Mac JDK."""

import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import shutil
from struct import unpack_from
import subprocess
import tarfile
import tempfile

from compatibility import linux_host_arch
from cross import DIGEST, JDK_LIBRARIES, TARGET, checksum
from image_drift import inspect_runtime_code
from linked import commands, inspect_executable, symbols
from macho import MACOS_VERSION, PAGE_SIZE, inspect_image, require_arm64


# Only these clients from the measured CE distribution supply import evidence.
# A name absent from their two-level imports stays unresolved at link time.
CLIENTS = {"lib/svm/bin/native-image", "lib/libjava.dylib", "lib/libnio.dylib",
           "lib/server/libjvm.dylib", "lib/libnative-image-agent.dylib", "lib/libnet.dylib",
           "lib/libmanagement_ext.dylib"}
LIBRARIES = ("/usr/lib/libSystem.B.dylib", "/usr/lib/libobjc.A.dylib",
             "/System/Library/Frameworks/CoreFoundation.framework/Versions/A/CoreFoundation",
             "/System/Library/Frameworks/Foundation.framework/Versions/C/Foundation",
             "/System/Library/Frameworks/CFNetwork.framework/Versions/A/CFNetwork")
ARCHIVES = (tuple(f"lib/static/{TARGET}/lib{name}.a" for name in JDK_LIBRARIES)
            + tuple(f"lib/svm/clibraries/{TARGET}/lib{name}.a" for name in ("jvm", "libchelper", "darwin")))
LINK_FLAGS = ("-Z", "-ignore_auto_link", "-fatal_warnings", "-S", "-dead_strip",
              "-dead_strip_dylibs", "-fixup_chains", "-adhoc_codesign")


def observe(data, providers, versions):
    """Map undefined symbols to the library ordinals recorded by a JDK client."""
    if unpack_from("<I", data, 12)[0] not in (2, 6) or not unpack_from("<I", data, 24)[0] & 0x80:
        raise ValueError("Expected a two-level JDK client")
    dependencies = [None]  # Mach-O library ordinals start at one.
    table = None
    for cmd, pos, size in commands(data):
        if cmd == 2:
            table = unpack_from("<4I", data, pos + 8)
        elif cmd in (0xC, 0x80000018, 0x8000001F, 0x20, 0x80000023):
            offset, _, current, compat = unpack_from("<4I", data, pos + 8)
            start = pos + offset
            lib = data[start:data.index(0, start, pos + size)].decode("ascii")
            dependencies.append(lib)
            if lib in LIBRARIES:
                old, required = versions.setdefault(lib, (current, compat))
                if required != compat:
                    raise ValueError(f"Conflicting compatibility versions for {lib}")
                versions[lib] = (min(old, current), compat)
    if table is None:
        raise ValueError("Missing JDK client symbol table")
    for name, kind, _, desc, value in symbols(data, table, 0, len(data)):
        if kind != 1 or value or desc & 0x40:  # Exclude common definitions and weak imports.
            continue
        ordinal = desc >> 8
        if ordinal in (0, 0xFE, 0xFF):  # Self, dynamic lookup and main have no library attribution.
            continue
        if not 0 < ordinal < len(dependencies):
            raise ValueError("Unexpected JDK library ordinal")
        lib = dependencies[ordinal]
        if lib in LIBRARIES:
            symbol = name.decode("ascii")
            if providers.setdefault(symbol, lib) != lib:
                raise ValueError(f"Conflicting system providers for {symbol}")


def version(packed):
    return f"{packed >> 16}.{packed >> 8 & 255}.{packed & 255}"


def write_stubs(work, providers, versions):
    """Emit private TAPI v4 inputs. Never infer a provider from a missing symbol."""
    result = []
    for lib in LIBRARIES:
        names = sorted(name for name, owner in providers.items() if owner == lib)
        if not names:
            raise ValueError(f"No observed imports for {lib}")
        current, compat = versions[lib]
        stub = work / (Path(lib).name + ".tbd")
        stub.write_text("--- !tapi-tbd\ntbd-version: 4\ntargets: [ arm64-macos ]\n"
                        f"install-name: {lib}\ncurrent-version: {version(current)}\n"
                        f"compatibility-version: {version(compat)}\nexports:\n"
                        "  - targets: [ arm64-macos ]\n"
                        f"    symbols: {json.dumps(names)}\n...\n")
        result.append(stub)
    return result


def stage_inputs(archive, work, expected=None):
    if expected is None and checksum(archive) != DIGEST:
        raise ValueError("Wrong SHA-256 for the Apple Silicon GraalVM 25i6 archive")
    remaining = CLIENTS.union(ARCHIVES)
    providers, versions = {}, {}
    with tarfile.open(archive, "r|gz") as tar:
        for member in tar:
            path = member.name.partition("/Contents/Home/")[2]
            if path not in remaining or not member.isfile():
                continue
            remaining.remove(path)
            with tar.extractfile(member) as reader:
                if member.size > 128 * 1024 * 1024:
                    raise ValueError(f"Unexpected Mac input size for {path}")
                data = reader.read()
                if expected is not None and expected.get(path) != sha256(data).hexdigest():
                    raise ValueError(f"Link input differs from the object build: {path}")
                if path in CLIENTS:
                    require_arm64(data, 2 if path == "lib/svm/bin/native-image" else 6)
                    observe(data, providers, versions)
                else:
                    with (work / Path(path).name).open("xb") as stream:
                        stream.write(data)
            if not remaining:
                break
    if remaining:
        raise ValueError(f"Missing Mac JDK inputs: {sorted(remaining)}")
    return [work / Path(name).name for name in ARCHIVES], write_stubs(work, providers, versions), providers


def stage_object(source, work, name="counter.o"):
    report = json.loads((source / "inspection.json").read_text())
    data = (source / name).read_bytes()
    if "target_files" in report:
        files = report["target_files"]
        if (not isinstance(files, dict) or not CLIENTS.union(ARCHIVES) <= files.keys()
                or not re.fullmatch(r"[0-9a-f]{64}", str(report.get("mac_archive_sha256")))):
            raise ValueError("Incomplete target files in object report")
    elif report.get("mac_archive_sha256") != DIGEST:
        raise ValueError("Legacy objects require the original verified Mac archive")
    expected = dict(sha256=sha256(data).hexdigest(),
                    jni="static", minimum_macos="14.0", page_size=PAGE_SIZE,
                    entry="_main", architecture="arm64", filetype="MH_OBJECT")
    if any(report.get(k) != v for k, v in expected.items()):
        raise ValueError("Expected the unchanged executable-mode application object")
    image = inspect_image(data, "_main")
    if image["heap_bytes"] != report.get("heap_bytes") or image["heap_bytes"] % PAGE_SIZE:
        raise ValueError("Application heap size mismatch")
    inputs = report.get("runtime_inputs")
    if inputs is None and report.get("mac_archive_sha256") == DIGEST:
        # The original 25i6 object report predates the bytecode audit.
        flags = {"O_APPEND": 8, "O_TRUNC": 1024}
    elif isinstance(inputs, dict) and isinstance(inputs.get("open_flags"), dict):
        flags = inputs["open_flags"]
    else:
        raise ValueError("Missing target file flags. Rebuild the object with the runtime audit.")
    report["runtime_code"] = inspect_runtime_code(data, flags)
    versions = []
    for cmd, pos, size in commands(data):
        if cmd == 0x32:
            versions.append(data[pos:pos + size])
        if cmd == 2:
            table = unpack_from("<4I", data, pos + 8)
    if versions != [MACOS_VERSION]:
        raise ValueError("Expected the macOS 14 object deployment command")
    exports = sorted(name for name, kind, *_ in symbols(data, table, 0, len(data)) if kind == 0xF)
    if b"_main" not in exports or any(not re.fullmatch(rb"_[A-Za-z0-9_]+", s) for s in exports):
        raise ValueError("Unexpected application export list")
    (work / "exports.txt").write_bytes(b"\n".join(exports) + b"\n")
    (work / name).write_bytes(data)
    return report


def check_linker(tool, env):
    """Identify the Darwin driver before extracting the JDK. Inspect the real link separately."""
    release = subprocess.check_output([tool, "--version"], text=True, env=env).strip()
    if not re.search(r"\bLLD\b", release):
        raise ValueError(f"Expected LLVM ld64.lld, got {release}")
    # The ELF and Darwin drivers can print the same LLD release number.
    usage = subprocess.check_output([tool, "--help"], text=True, env=env)
    options = set(re.findall(r"^\s*(-\S+)", usage, re.MULTILINE))
    missing = {"-arch", "-platform_version", "-exported_symbols_list", *LINK_FLAGS} - options
    if missing:
        raise ValueError(f"Expected Darwin ld64.lld. {release} lacks {', '.join(sorted(missing))}")
    return release


def link(source, archive, lld, output, *, application=False):
    if output.exists() or output.is_symlink():
        raise ValueError(f"Choose a new output directory. Preserving {output}")
    tool = shutil.which(str(lld))
    if not tool:
        raise ValueError("Supply the path to LLVM's Darwin driver ld64.lld with --lld")
    # The name of the symlink selects the Darwin driver. Keep it intact.
    tool = os.path.abspath(tool)
    env = {"PATH": os.defpath, "LC_ALL": "C"}
    # Windows needs SystemRoot to locate system DLLs. Keep linker and SDK search paths private.
    if os.name == "nt":
        env["SystemRoot"] = os.environ["SystemRoot"]
    release = check_linker(tool, env)
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent, prefix=".lld-") as temp:
        work = Path(temp).absolute()
        obj = "application.o" if application else "counter.o"
        executable = "application" if application else "Counter"
        image = stage_object(source, work, obj)
        archives, stubs, providers = stage_inputs(archive, work, image.get("target_files"))
        # Disable default searches and implicit libraries. Strip the debug map
        # so paths to temporary archive members do not affect the UUID or signature.
        subprocess.run([tool, "-arch", "arm64", "-platform_version", "macos", "14.0", "14.0",
                        *LINK_FLAGS, "-exported_symbols_list", "exports.txt",
                        "-o", executable, obj, *archives, *stubs], cwd=work, env=env, check=True)
        binary = work / executable
        binary.chmod(0o600)
        result = inspect_executable(binary.read_bytes(), image["heap_bytes"], providers)
        result.update(linker=release, linker_sha256=checksum(Path(tool)), object_sha256=image["sha256"],
                      mac_archive_sha256=checksum(archive), abi_sha256=image["abi_sha256"],
                      observed_clients=sorted(CLIENTS), observed_symbols=len(providers),
                      runtime_code=image["runtime_code"])
        if image.get("mac_archive_sha256") != result["mac_archive_sha256"]:
            result["object_mac_archive_sha256"] = image["mac_archive_sha256"]
        if application:
            output.mkdir()
            (output / "inspection.json").write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
            binary.chmod(0o755)
            binary.rename(output / executable)
            return result
        kit = work / "kit"
        check = kit / "link-check"
        check.mkdir(parents=True)
        binary.rename(check / "Counter")
        (check / "Counter.sha256").write_text(result["sha256"] + "  Counter\n")
        (check / "inspection.json").write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
        shutil.copyfile(Path(__file__).with_name("smoke-object.sh"), kit / "smoke-object.sh")
        kit.rename(output)
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--object-dir", type=Path, default=Path("darwin-object"))
    parser.add_argument("--mac-archive", type=Path, required=True)
    parser.add_argument("--lld", default="ld64.lld")
    parser.add_argument("--output", type=Path, default=Path("linux-linked"))
    args = parser.parse_args()
    try:
        linux_host_arch()
        result = link(args.object_dir, args.mac_archive, args.lld, args.output)
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        parser.error(str(exc))
    print(f"Linked {result['bytes']} bytes, SHA-256 {result['sha256']}")
    print(f"Apple Silicon runtime check pending. Copy {args.output} to the Mac and run bash smoke-object.sh")


if __name__ == "__main__":
    main()
