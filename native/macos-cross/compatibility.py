"""Compare the local compiler, target payload and measured C queries before image analysis."""

from collections import Counter
from hashlib import sha256
import os
from pathlib import Path
import platform
import re
import sys
from zipfile import ZipFile


# The extracted kit puts the list next to native-build.sh, one level above cross/.
HERE = Path(__file__).resolve().parent
INPUTS = frozenset(((HERE.parent if HERE.name == "cross" else HERE) / "target-files.txt").read_text().splitlines())
# The original Mac export predates target and C source manifests. Identify its
# measurements independently of ZIP timestamps, compression and member order.
LEGACY_MEASUREMENTS = "6679909ac1172d4c1ebd3400109729876279ec9fd99eb6797096047dd398dffd"


def linux_host_arch():
    """Select the compiler's Linux architecture independently of the Darwin target."""
    machine = platform.machine().lower()
    if platform.system() != "Linux" or machine not in ("x86_64", "aarch64"):
        raise ValueError("Use a Linux x64 or ARM64 host")
    return machine


def identity(release, system, arch):
    """Compare source revisions used by the patches. Archive versions are diagnostic."""
    fields = dict(re.findall(r'^([A-Z_]+)="([^"\n]+)"$', release, re.MULTILINE))
    if (fields.get("IMPLEMENTOR") != "GraalVM Community" or fields.get("OS_NAME") != system
            or fields.get("OS_ARCH") != arch or fields.get("JAVA_VERSION", "").split(".")[0] != "25"
            or not re.fullmatch(r"\d+(?:\.\d+)+", fields.get("GRAALVM_VERSION", ""))):
        raise ValueError(f"Expected GraalVM Community JDK 25 for {system} {arch}")
    revisions = {}
    for label, prefix in (("jdk", ".:git:"), ("compiler", "compiler:"), ("substratevm", "substratevm:")):
        values = [v[len(prefix):] for v in fields.get("SOURCE", "").split() if v.startswith(prefix)]
        if len(values) != 1 or not re.fullmatch(r"[0-9a-f]{7,40}\+?", values[0]):
            raise ValueError(f"Missing or ambiguous {label} revision in {system} JDK release")
        revisions[label] = values[0]
    return {"os": system, "arch": arch, "graalvm": fields["GRAALVM_VERSION"],
            "java": fields["JAVA_VERSION"], "sources": revisions}


def pair(host, target):
    mismatches = [key for key, value in host["sources"].items() if value != target["sources"][key]]
    return {"host": host, "target": target, "source_differences": mismatches,
            "blockers": ["Different source revisions: " + ", ".join(mismatches)] if mismatches else []}


def target_manifest(archive, *, supplemental=None):
    """Read the Mac's local input measurements. Trust in the export comes from its supplier."""
    with ZipFile(archive) as source:
        if sum(f.file_size for f in source.infolist()) > 1024 * 1024:
            raise ValueError("Oversized ABI archive")
        if "TARGET.sha256" not in source.namelist():
            if "SHA256SUMS" not in source.namelist() or "QUERIES.sha256" in source.namelist():
                raise ValueError("Incomplete ABI export. Run native-build.sh --export-abi on the Mac.")
            lines = sorted(source.read("SHA256SUMS").splitlines())
            if sha256(b"\n".join(lines) + b"\n").hexdigest() != LEGACY_MEASUREMENTS:
                raise ValueError("Unknown legacy measurements. Run native-build.sh --export-abi on the Mac.")
            return None
        if source.namelist().count("TARGET.sha256") != 1:
            raise ValueError("Duplicate target manifest")
        result = {}
        for line in source.read("TARGET.sha256").decode("ascii").splitlines():
            digest, _, name = line.partition("  ")
            if name in result or not re.fullmatch("[0-9a-f]{64}", digest) or name not in INPUTS:
                raise ValueError(f"Invalid target fingerprint for {name}")
            result[name] = digest
        if supplemental:
            for name, digest in supplemental.items():
                if name in result:
                    raise ValueError(f"Duplicate target fingerprint for {name}")
                result[name] = digest
        if result.keys() != INPUTS:
            raise ValueError(f"Missing target inputs: {sorted(INPUTS - result.keys())}")
        if "QUERIES.sha256" not in source.namelist():
            raise ValueError("Missing C query fingerprints. Run native-build.sh --export-abi on the Mac.")
        return result


def darwin_source(code, homes, *, windows):
    """Match the Mac export while preserving C expressions and unrelated quoted paths."""
    prefix = b'#include "$JAVA_HOME/'
    for home in homes:
        code = code.replace(b'#include "' + home.as_posix().encode() + b'/', prefix)
        if windows:
            code = code.replace(b'#include "' + str(home).encode() + b'\\', prefix)
    if windows:
        lines = code.replace(b"\r\n", b"\n").split(b"\n")
        for i, line in enumerate(lines):
            # CE's CSourceCodeWriter uses Paths.get even for <sys/file.h> and <mach/mach.h>.
            if ((line.startswith(prefix) and line.endswith(b'"'))
                    or (line.startswith(b"#include <") and line.endswith(b">"))):
                lines[i] = line.replace(b"\\", b"/")
        code = b"\n".join(lines)
    return code


def query_code(queries, jdk):
    result = {}
    for path in sorted(queries.glob("*.c")):
        result[path.stem + ".cap"] = darwin_source(path.read_bytes(), (jdk, jdk.resolve()), windows=os.name == "nt")
    return result


def query_manifest(queries, jdk, cache):
    files = query_code(queries, jdk)
    if not files or set(files) != {path.name for path in cache.glob("*Directives.cap")}:
        raise ValueError("Generated C queries do not match the measured cache files")
    return "".join(f"{sha256(code).hexdigest()}  {name}\n" for name, code in files.items())


def compare_queries(archive, queries, cache):
    """Describe row-level drift and stage verified values for a matching query set."""
    files = query_code(queries, queries.parent / "jdk")
    if not {"DarwinDirectives.cap", "PosixDirectives.cap"} <= files.keys():
        raise ValueError("Incomplete Darwin C queries")
    requested, measured = Counter(), Counter()
    values = {}
    with ZipFile(archive) as source:
        names = source.namelist()
        if (len(set(names)) != len(names) or "SHA256SUMS" not in names
                or any(name not in {"SHA256SUMS", "TARGET.sha256", "QUERIES.sha256"} and
                       not re.fullmatch(r"[A-Za-z0-9_]+Directives\.cap", name) for name in names)
                or sum(f.file_size for f in source.infolist()) > 1024 * 1024):
            raise ValueError("Unexpected ABI archive contents")
        digests = []
        for name in sorted(n for n in names if n.endswith(".cap")):
            data = source.read(name)
            digests.append(f"{sha256(data).hexdigest()}  {name}")
            values[name] = data
            seen = {}
            for row in data.splitlines():
                key, _, value = row.partition(b"=")
                if (not re.fullmatch(rb"[0-9A-F]{1,16}|\$(?:UN)?SIGNED\$", value)
                        or seen.setdefault(key, value) != value):
                    raise ValueError(f"Invalid ABI value in {name}")
                measured[name, key.decode("ascii")] += 1
        if sorted(source.read("SHA256SUMS").decode().splitlines()) != sorted(digests):
            raise ValueError("Incorrect ABI checksums")
        expected = {}
        if "QUERIES.sha256" in names:
            for line in source.read("QUERIES.sha256").decode("ascii").splitlines():
                digest, _, name = line.partition("  ")
                if name in expected or not re.fullmatch(r"[0-9a-f]{64}", digest):
                    raise ValueError("Invalid C query fingerprints")
                expected[name] = digest
            if not expected or expected.keys() != values.keys():
                raise ValueError("C query fingerprints must cover every measured file")
        elif "TARGET.sha256" in names:
            raise ValueError("Missing C query fingerprints")
    fingerprint = sha256()
    changed = []
    for name, code in files.items():
        digest = sha256(code)
        if name in expected and digest.hexdigest() != expected[name]:
            changed.append(name)
        fingerprint.update(name.encode() + b"\0" + digest.digest())
        requested.update((name, k.decode("ascii")) for k in re.findall(rb'printf\("(NativeCodeInfo:[^=]+)=', code))

    def difference(rows):
        return [{"file": name, "key": key, "copies": rows[name, key]} for name, key in sorted(rows)]

    result = {"requested": requested.total(), "measured": measured.total(),
              "query_sha256": fingerprint.hexdigest(),
              "measurements_sha256": sha256(("\n".join(sorted(digests)) + "\n").encode()).hexdigest(),
              "has_mac_query_fingerprints": bool(expected), "changed_queries": changed,
              "missing_files": sorted(files.keys() - values.keys()), "extra_files": sorted(values.keys() - files.keys()),
              "missing_rows": difference(requested - measured), "extra_rows": difference(measured - requested),
              "match": files.keys() == values.keys() and requested == measured and bool(requested) and not changed}
    if result["match"]:
        cache.mkdir()
        for name, data in values.items():
            (cache / name).write_bytes(data)
    return result


if __name__ == "__main__":
    # Used by the Apple Silicon exporter. Keep generated C and local paths out of the ZIP.
    sys.stdout.write(query_manifest(*map(Path, sys.argv[1:])))
