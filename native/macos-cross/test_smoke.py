from hashlib import sha256
import json
import os
from pathlib import Path
import shlex
import shutil
import subprocess
import tempfile
import unittest


class ObjectSmokeTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="counter smoke ")
        self.addCleanup(tmp.cleanup)
        self.kit = Path(tmp.name)
        self.script = shutil.copy2(Path(__file__).with_name("smoke-object.sh"), self.kit)
        self.linked = self.kit / "link-check"
        self.linked.mkdir()
        self.source = self.linked / "Counter"
        self.staged = self.linked / "run" / "Counter"
        self.calls = self.kit / "calls"
        self.launches = self.kit / "launches"
        self.env = dict(os.environ, PATH=str(self.kit) + os.pathsep + os.defpath,
                        TMPDIR=str(self.kit), PRIVATE_TEST="private-value",
                        JAVA_TOOL_OPTIONS="unwanted", GRAALVM_HOME="/missing")
        self.tool("uname", 'echo "Darwin arm64"')
        self.tool("ditto", 'test "$1" = "--qtn"; test ! -e "$3"; cp "$2" "$3"')
        self.tool("sw_vers", 'test "$1" = -productVersion; echo "${MACOS:-14.7.1}"')
        self.tool("codesign", 'test "$1 $2" = "--verify --strict" && test "${FAIL:-}" != signature')
        self.tool("xcrun", """
            case "$1" in
                python3)
                    shift
                    if [ "${FAIL:-}" = timeout ]; then
                        shift 3
                        exec python3 -I -B -c '
import subprocess, sys
original = subprocess.Popen.wait
def timeout(self, timeout=None):
    if timeout == 60:
        raise subprocess.TimeoutExpired(self.args, timeout)
    return original(self, timeout)
subprocess.Popen.wait = timeout
exec(sys.stdin.read())' "$@"
                    fi
                    exec python3 "$@" ;;
                lipo) test "$2" = -archs; echo "${ARCH:-arm64}" ;;
                otool) test "$2" = -L; echo "$3:"
                       echo "    ${LIB:-/usr/lib/libSystem.B.dylib} (compatibility version 1)" ;;
                *) exit 1 ;;
            esac
        """)
        self.fixture()

    def tool(self, name, script):
        path = self.kit / name
        path.write_text("#!/bin/sh\nset -eu\n" + script + "\n")
        path.chmod(0o755)

    def fixture(self, body='echo "Goldberry file smoke passed"\necho "Goldberry socket smoke passed"\n'
                           'echo "Goldberry counter smoke passed"'):
        self.source.write_text("""#!/bin/sh
set -eu
root=$(dirname "$HOME")
test "$root/work" = "$PWD"
test "$root/home" = "$HOME"
test "$HOME" = "$CFFIXED_USER_HOME"
test "$root/tmp/" = "$TMPDIR"
test "$1" = "-Duser.home=$HOME"
test "$2" = "-Djava.io.tmpdir=$root/tmp"
test -z "${PRIVATE_TEST:-}${JAVA_TOOL_OPTIONS:-}${GRAALVM_HOME:-}"
for d in "$PWD" "$HOME" "$TMPDIR" "$XDG_CACHE_HOME" "$XDG_STATE_HOME" "$XDG_DATA_HOME" "$XDG_CONFIG_HOME"; do
    test -d "$d"
    test -z "$(ls -A "$d")"
    touch "$d/check"
done
echo "$0" >> """ + shlex.quote(str(self.launches)) + """
echo "${3:-ui} $root" >> """ + shlex.quote(str(self.calls)) + "\n" + body + "\n")
        self.source.chmod(0o600)
        self.digest = sha256(self.source.read_bytes()).hexdigest()
        (self.linked / "Counter.sha256").write_text(self.digest + "  Counter\n")

    def probe(self, *args, **env):
        result = subprocess.run([self.script, *args], text=True, capture_output=True,
                                env={**self.env, **env}, timeout=15)
        self.assertFalse(list(self.kit.glob("goldberry-counter-*")))
        self.assertEqual(self.source.stat().st_mode & 0o777, 0o600)
        return result

    def reports(self):
        reports = []
        for path in self.linked.glob("smoke-*.json"):
            self.assertEqual(path.stat().st_mode & 0o777, 0o600)
            raw = path.read_text()
            self.assertNotIn("private", raw)
            self.assertNotIn(str(self.kit), raw)
            reports.append(json.loads(raw))
        return reports

    def test_smoke_is_relocated_and_captures_only_the_outcome(self):
        result = self.probe()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Goldberry counter smoke passed", result.stdout)
        self.assertEqual(self.calls.read_text().split()[0], "--smoke")
        report, = self.reports()
        self.assertTrue(report["passed"])
        self.assertEqual(report["sha256"], self.digest)
        self.assertEqual(report["macos"], "14.7.1")
        self.assertEqual(report["checks"], {"counter": True, "files": True, "sockets": True})

    def test_ui_reuses_the_verified_executable_but_has_a_fresh_home(self):
        result = self.probe("--ui")
        self.assertEqual(result.returncode, 0, result.stderr)
        smoke, ui = self.calls.read_text().splitlines()
        self.assertTrue(smoke.startswith("--smoke "))
        self.assertTrue(ui.startswith("ui "))
        self.assertNotEqual(smoke.split(" ", 1)[1], ui.split(" ", 1)[1])
        self.assertEqual(self.launches.read_text().splitlines(), [str(self.staged.resolve())] * 2)
        self.assertCountEqual([r["mode"] for r in self.reports()], ["smoke", "ui"])

    def test_failed_launch_keeps_the_same_file_and_rechecks_it_on_retry(self):
        self.fixture('kill -KILL $$')
        self.assertNotEqual(self.probe("--ui").returncode, 0)
        first = self.staged.stat()
        self.assertEqual(first.st_mode & 0o777, 0o500)
        self.assertNotEqual(self.probe(FAIL="signature").returncode, 0)
        self.assertEqual(len(self.reports()), 1)
        self.assertNotEqual(self.probe().returncode, 0)
        self.assertEqual(self.staged.stat().st_ino, first.st_ino)
        self.assertEqual(self.launches.read_text().splitlines(), [str(self.staged.resolve())] * 2)

    def test_refuses_to_replace_a_changed_copy_or_follow_links(self):
        self.assertEqual(self.probe().returncode, 0)
        self.staged.chmod(0o600)
        self.staged.write_bytes(self.source.read_bytes().replace(b"passed", b"failed"))
        self.assertNotEqual(self.probe().returncode, 0)
        self.staged.unlink()
        self.staged.symlink_to(self.source)
        self.assertNotEqual(self.probe().returncode, 0)
        self.staged.unlink()
        os.link(self.source, self.staged)
        self.assertNotEqual(self.probe().returncode, 0)
        self.staged.unlink()
        self.staged.parent.rmdir()
        self.staged.parent.symlink_to(self.linked, target_is_directory=True)
        self.assertNotEqual(self.probe().returncode, 0)
        self.assertEqual(len(self.reports()), 1)

    def test_bad_signature_architecture_or_libraries_block_execution(self):
        for env in [dict(FAIL="signature"), dict(MACOS="private"), dict(ARCH="x86_64"), dict(LIB="@rpath/helper.dylib"),
                    dict(LIB="/usr/lib/../../tmp/helper.dylib")]:
            with self.subTest(**env):
                self.assertNotEqual(self.probe(**env).returncode, 0)
                self.assertFalse(self.calls.exists())
        self.source.write_text(self.source.read_text() + "exit 0\n")
        self.assertNotEqual(self.probe().returncode, 0)
        self.assertFalse(self.calls.exists())

    def test_exact_stdout_lines_and_zero_exit_required_for_ui(self):
        files = "echo 'Goldberry file smoke passed'; "
        sockets = "echo 'Goldberry socket smoke passed'; "
        counter = "echo 'Goldberry counter smoke passed'"
        for failure in (sockets + counter, files + counter,
                        files + sockets + counter + " extra",
                        files + sockets + counter + " >&2",
                        files + sockets + counter + "; exit 2"):
            with self.subTest(failure=failure):
                self.fixture(failure)
                self.assertNotEqual(self.probe("--ui").returncode, 0)
                self.assertNotIn("ui ", self.calls.read_text())
                self.staged.unlink()
                self.staged.parent.rmdir()
        self.assertEqual(len(self.reports()), 5)
        self.assertTrue(all(not r["passed"] for r in self.reports()))

    def test_crash_diagnostics_stay_local(self):
        self.fixture('echo "private $HOME" >&2; kill -TERM $$')
        result = self.probe()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("private", result.stderr)
        report, = self.reports()
        self.assertEqual(report["signal"], "SIGTERM")

    def test_hang_guard_stops_the_copy_and_cleans_up(self):
        self.fixture("exec sleep 90")
        result = self.probe(FAIL="timeout")
        self.assertNotEqual(result.returncode, 0)
        report, = self.reports()
        self.assertTrue(report["timed_out"])
        self.assertFalse(report["passed"])


if __name__ == "__main__":
    unittest.main()
