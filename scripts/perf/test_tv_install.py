"""python3 -I scripts/perf/test_tv_install.py : tv-install.sh against a fake adb, no device."""
import os
import stat
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "tv-install.sh"

FAKE = r'''#!/usr/bin/env python3
import os, sys
from pathlib import Path
here = Path(__file__).parent
args = sys.argv[3:]
with open(here / "calls", "a") as log:
    log.write(" ".join(args) + "\n")
mode = os.environ.get("FAKE", "ok")
size = here / "size"
def put(n): size.write_text(str(n))
line = " ".join(args[1:]) if args[0] == "shell" else ""
if args[0] == "install":
    put(5000); print("Success")
elif args[0] == "install-multiple":
    if mode in ("refused", "refused-nothing"):
        print("Failure [INSTALL_FAILED_BAD_DEX_METADATA]"); sys.exit(1)
    put(5000 if mode == "nothing" else 900000); print("Success")
elif line.startswith("getprop"):
    print("garbage\x00" if mode == "garbage" else "28")
elif line.startswith("pm path"):
    print("package:/data/app/x-1/base.apk\r")
elif line.startswith("dumpsys"):
    print("Dexopt state:\r\n  [x]\r\n      arm: [status=speed-profile] [reason=install-dm]\r")
elif line.startswith("stat"):
    if mode == "unreadable":
        print("stat: Permission denied", file=sys.stderr); sys.exit(1)
    if line.endswith("base.vdex"):
        print(os.environ.get("VDEX", "17500000"))
    else:
        print(os.environ.get("ODEX") if "ODEX" in os.environ else size.read_text())
elif line.startswith("cmd package compile --reset") and mode == "no-reset":
    print("SecurityException: Only the system can clear all profile data", file=sys.stderr); sys.exit(255)
elif line.startswith("cmd package compile -m"):
    if (here / "ran").exists() and mode == "refused": put(900000)
elif line.startswith("am start"):
    (here / "ran").write_text("")
'''


class TvInstallTest(unittest.TestCase):
    def run_it(self, mode, dm=True):
        self.dir = Path(tempfile.mkdtemp())
        adb = self.dir / "adb"
        adb.write_text(FAKE)
        adb.chmod(adb.stat().st_mode | stat.S_IEXEC)
        apk = self.dir / "app.apk"
        with zipfile.ZipFile(apk, "w") as z:
            z.writestr("classes.dex", "x")
            if dm:
                z.writestr("assets/updates/base-28.dm", "dm")
        env = dict(os.environ, ADB=str(adb), PKG="com.tmplayer.test", FAKE=mode, TV_WARMUP="0")
        return subprocess.run([str(SCRIPT), "tv", str(apk)], env=env, capture_output=True, text=True, timeout=60)

    def calls(self):
        p = self.dir / "calls"
        return p.read_text() if p.exists() else ""

    def check(self, mode="ok", **sizes):
        self.dir = Path(tempfile.mkdtemp())
        adb = self.dir / "adb"
        adb.write_text(FAKE)
        adb.chmod(adb.stat().st_mode | stat.S_IEXEC)
        env = dict(os.environ, ADB=str(adb), PKG="com.tmplayer.test", FAKE=mode, **sizes)
        return subprocess.run([str(SCRIPT), "--check", "tv"], env=env, capture_output=True, text=True, timeout=60)

    def assert_read_only(self):
        for line in self.calls().splitlines():
            self.assertRegex(line, r"^shell (pm path|dumpsys package|stat) ")

    def test_check_passes_compiled_code_and_changes_nothing(self):
        r = self.check(ODEX="58412464")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("odex 58412464 bytes, vdex 17500000 bytes", r.stdout)
        self.assertIn("status=speed-profile", r.stdout)
        self.assert_read_only()

    def test_check_fails_uncompiled_code_although_status_says_speed_profile(self):
        r = self.check(ODEX="370432", VDEX="19500000")
        self.assertEqual(1, r.returncode)
        self.assertIn("not compiled", r.stderr)
        self.assert_read_only()

    def test_check_never_takes_a_size_it_cannot_read_for_compiled(self):
        self.assertEqual(1, self.check("unreadable").returncode)
        for bad in ("", "garbage", "-1", "9" * 40):
            for name in ("ODEX", "VDEX"):
                r = self.check(**{"ODEX": "58412464", name: bad})
                self.assertEqual(1, r.returncode, f"{name}={bad!r}: {r.stdout}")
                self.assert_read_only()

    def test_dex_metadata_compiles(self):
        r = self.run_it("ok")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("reason=install-dm", r.stdout)
        self.assertIn("odex 900000 bytes (5000 with no profile)", r.stdout)
        self.assertNotIn("uninstall", self.calls())
        self.assertNotIn("pm clear", self.calls())

    def test_a_device_that_keeps_its_profile_is_measured_against_no_compiled_code(self):
        r = self.run_it("no-reset")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("cmd package compile -m verify -f com.tmplayer.test", self.calls())
        self.assertIn("odex 900000 bytes", r.stdout)

    def test_refused_metadata_falls_back_to_a_run_and_a_compile(self):
        r = self.run_it("refused")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertIn("am force-stop com.tmplayer.test", self.calls())

    def test_fails_when_nothing_was_compiled_although_status_says_speed_profile(self):
        for mode in ("nothing", "refused-nothing"):
            r = self.run_it(mode)
            self.assertEqual(1, r.returncode)
            self.assertIn("nothing was compiled", r.stderr)

    def test_unreadable_odex_is_not_a_pass(self):
        r = self.run_it("unreadable")
        self.assertEqual(1, r.returncode)
        self.assertIn("cannot be proven", r.stderr)

    def test_garbage_from_the_device_and_an_apk_without_metadata(self):
        self.assertEqual(1, self.run_it("garbage").returncode)
        r = self.run_it("ok", dm=False)
        self.assertEqual(1, r.returncode)
        self.assertIn("holds no", r.stderr)


if __name__ == "__main__":
    unittest.main()
