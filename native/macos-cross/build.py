"""Build the macOS counter kit from a local Goldberry publication."""

import argparse
import json
import os
from pathlib import Path
import plistlib
import shutil
import subprocess
import tempfile
import zipfile

from compatibility import linux_host_arch
from emit import DARWIN, LINUX, emit
from macho import require_arm64

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SOURCE = ROOT / "native/gradle-plugin/src/test/fixtures/counter/src/main"
OUTPUT = ROOT / "build/macos-cross"
MAC = "macos-aarch64"
MODULE = "com.example.hello"
MAIN = MODULE + "/com.example.hello.Hello"
KIT = "Goldberry-Counter-macos-arm64"


def check_mac(kit):
    require_arm64((kit / "launcher.o").read_bytes(), 1)
    resources = kit / "Counter.app/Contents/Resources"
    with zipfile.ZipFile(resources / "platform.jar") as jar:
        lib = f"dev/goldberry/natives/{MAC}/libgoldberry.dylib"
        require_arm64(jar.read(lib), 6)
    with zipfile.ZipFile(resources / "modules/hello.jar") as jar:
        for name in ("Hello.class", "Counter.class", "DarwinCounter.class", "hello.kdl", "hello.css"):
            jar.getinfo("com/example/hello/" + name)


def dependency(cache, group, artifact, version):
    jars = list((cache / group / artifact / version).glob(f"*/{artifact}-{version}.jar"))
    if len(jars) != 1:
        raise FileNotFoundError(f"Need one cached {group}:{artifact}:{version} under {cache}")
    return jars[0]


def compile_app(modules, goldberry, cache):
    modules.mkdir()
    for name in ("common", "core", "widgets", "natives"):
        shutil.copy2(goldberry(name), modules)
    for coords in (("org.slf4j", "slf4j-api", "2.0.20"), ("org.jspecify", "jspecify", "1.0.1")):
        shutil.copy2(dependency(cache, *coords), modules)

    classes = modules.parent / "classes"
    subprocess.run(["javac", "--release", "25", "--module-path", modules, "-d", classes,
                    *sorted((SOURCE / "java").rglob("*.java")), HERE / "DarwinCounter.java"], check=True)
    cp = os.pathsep.join(map(str, (goldberry("weaver"), classes, modules / "*")))
    subprocess.run(["java", "-cp", cp, "dev.goldberry.weaver.WeaverMain", "--models", classes],
                   check=True)
    shutil.copytree(SOURCE / "resources", classes, dirs_exist_ok=True)
    shutil.copy2(HERE / "hello.css", classes / "com/example/hello")
    metadata = classes / "META-INF/native-image/com.example/hello/reachability-metadata.json"
    metadata.parent.mkdir(parents=True, exist_ok=True)
    resources = [{"module": MODULE, "glob": "com/example/hello/hello." + ext}
                 for ext in ("kdl", "css")]
    resources.append({"glob": "dev/goldberry/natives/**/libgoldberry.*"})
    metadata.write_text(json.dumps({"resources": resources}))
    subprocess.run(["jar", "--create", "--file", modules / "hello.jar", "-C", classes, "."],
                   check=True)


def stage(kit, modules, triple, classifier):
    contents = kit / "Counter.app/Contents"
    resources = contents / "Resources"
    (contents / "MacOS").mkdir(parents=True)
    shutil.copytree(modules, resources / "modules")
    shutil.copy2(classifier, resources / "platform.jar")
    shutil.copy2(HERE / "Counter", contents / "MacOS")
    shutil.copy2(HERE / "native-build.sh", kit)
    shutil.copy2(HERE / "target-files.txt", kit)
    (contents / "Info.plist").write_bytes(plistlib.dumps({
        "CFBundleExecutable": "Counter", "CFBundleName": "Counter",
        "CFBundleIdentifier": "dev.goldberry.prototype.counter",
        "CFBundleVersion": "1", "CFBundleShortVersionString": "0.1",
        "CFBundlePackageType": "APPL", "LSMinimumSystemVersion": "14.0",
        "NSHighResolutionCapable": True,
    }))
    emit(triple, kit / "launcher.o")
    return resources


def build(repository, version, cache, linux_control):
    def goldberry(name, classifier=""):
        base = repository / "dev/goldberry" / ("goldberry-" + name) / version
        return base / f"goldberry-{name}-{version}{classifier}.jar"

    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUTPUT) as tmp:
        work = Path(tmp)
        modules = work / "modules"
        compile_app(modules, goldberry, cache)
        kit = work / KIT
        stage(kit, modules, DARWIN, goldberry("natives", "-" + MAC))
        check_mac(kit)
        shutil.copy2(HERE / "README.md", kit)
        shutil.copy2(HERE / "launcher.ll", kit)
        (kit / "cross").mkdir()
        shutil.copy2(HERE.parent / "cross/UnixBuilder.java", kit / "cross")
        for name in ("cross.py", "compatibility.py", "macho.py", "linux_link.py", "linked.py", "image_drift.py",
                     "DarwinBuilder.java", "DarwinProviders.java",
                     "DarwinRuntimeAudit.java", "DarwinProviderAudit.java",
                     "link-object.sh", "smoke-object.sh"):
            shutil.copy2(HERE / name, kit / "cross")
        shutil.copytree(HERE / "host", kit / "cross/host")
        if linux_control:
            control = work / "Linux control"
            arch = linux_host_arch()
            classifier = "-linux-aarch64" if arch == "aarch64" else "-linux-x64"
            resources = stage(control, modules, LINUX[arch], goldberry("natives", classifier))
            subprocess.run(["java", "--enable-native-access=dev.goldberry.natives",
                            "--module-path", resources / "modules", "-cp", resources / "platform.jar",
                            "--module", MODULE + "/com.example.hello.DarwinCounter", "--smoke"], check=True)
            subprocess.run([control / "native-build.sh", "--linux-control"], check=True)
            # Moving the executable and library together must preserve runtime lookup.
            relocated = work / "Moved control.app"
            (control / "Counter Native.app").rename(relocated)
            subprocess.run([relocated / "Contents/MacOS/Counter", "--smoke"], check=True)
        archive = work / (KIT + ".zip")
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_STORED) as z:
            for path in sorted(kit.rglob("*")):
                if path.is_file():
                    z.write(path, path.relative_to(work))
        archive.replace(OUTPUT / archive.name)
        print(OUTPUT / archive.name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", required=True, type=Path, help="Local Maven repository root")
    parser.add_argument("--version", default="2026.4-SNAPSHOT")
    parser.add_argument("--cache", type=Path, default=Path.home() / ".gradle/caches/modules-2/files-2.1")
    parser.add_argument("--linux-control", action="store_true", help="Also build and run on Linux x64 or ARM64")
    args = parser.parse_args()
    build(args.repository.resolve(), args.version, args.cache, args.linux_control)
