"""python3 -I scripts/perf/test_speed_check.py : speed-check.sh against a fake adb, no device."""
import os
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "speed-check.sh"

FAKE = r'''#!/usr/bin/env python3
import os, sys
from pathlib import Path
here = Path(__file__).parent
line = " ".join(sys.argv[4:])
with open(here / "calls", "a") as log:
    log.write(line + "\n")
mode = os.environ.get("FAKE", "ok")
if line == "wm size":
    print("Physical size: 1080x2400\r")
elif line == "dumpsys window":
    calls = (here / "calls").read_text().count("dumpsys window")
    pkg = "com.android.launcher" if mode == "behind" or (mode == "leaves" and calls > 20) else "com.tmplayer.test"
    print("  mCurrentFocus=Window{1 u0 %s/com.tmplayer.MainActivity}" % pkg)
elif line.startswith("am start"):
    print("TotalTime: %s\r" % ("900" if mode == "slow" else "600"))
elif line.startswith("dumpsys gfxinfo") and not line.endswith("reset"):
    if mode == "garbage":
        print("nothing \x00 here")
    else:
        janky = "12.50" if mode == "slow" else "2.00"
        print("Total frames rendered: %d\nJanky frames: 3 (%s%%)\n90th percentile: 9ms\n99th percentile: 16ms"
              % (0 if mode == "still" else 100, janky))
elif line.startswith("dumpsys meminfo"):
    print("           TOTAL PSS:   200000            TOTAL RSS:   300000")
elif line.startswith("logcat"):
    if mode == "crash" and (here / "started").exists():
        print("E AndroidRuntime: Process: com.tmplayer.test, PID: 1")
if line.startswith("am start"):
    (here / "started").write_text("")
'''


class SpeedCheckTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        adb = self.dir / "adb"
        adb.write_text(FAKE)
        adb.chmod(adb.stat().st_mode | stat.S_IEXEC)
        self.results = self.dir / "now.txt"
        self.base = self.dir / "base.txt"

    def run_it(self, mode="ok", save=False, **extra):
        for name in ("calls", "started"):
            (self.dir / name).unlink(missing_ok=True)
        env = dict(os.environ, ADB=str(self.dir / "adb"), FAKE=mode, PAUSE="0", **extra)
        args = ["--save", "phone", str(self.results)] if save else ["phone", str(self.results), str(self.base)]
        return subprocess.run([str(SCRIPT), *args], env=env, capture_output=True, text=True, timeout=120)

    def calls(self):
        return (self.dir / "calls").read_text()

    def save_baseline(self):
        r = self.run_it(save=True)
        self.assertEqual(0, r.returncode, r.stderr)
        self.results.rename(self.base)

    def test_same_numbers_pass_and_nothing_is_removed(self):
        self.save_baseline()
        self.assertIn("cold_start_ms 600", self.base.read_text())
        self.assertIn("memory_pss_kb 200000", self.base.read_text())
        r = self.run_it()
        self.assertEqual(0, r.returncode, r.stdout + r.stderr)
        for word in ("uninstall", "pm clear", "install", "logcat -c"):
            self.assertNotIn(word, self.calls())

    def test_slower_build_fails(self):
        self.save_baseline()
        r = self.run_it("slow")
        self.assertEqual(1, r.returncode, r.stderr)
        self.assertIn("FAIL cold_start_ms", r.stdout)
        self.assertIn("FAIL home_scroll_janky_pct", r.stdout)

    def test_stops_when_the_app_is_not_in_front(self):
        self.save_baseline()
        for mode in ("behind", "leaves"):
            r = self.run_it(mode)
            self.assertEqual(3, r.returncode, r.stderr)
            self.assertFalse(self.results.exists())

    def test_nothing_is_swiped_once_the_app_left(self):
        self.save_baseline()
        self.run_it("behind")
        self.assertNotIn("input", self.calls())

    def test_a_crash_fails(self):
        self.save_baseline()
        r = self.run_it("crash")
        self.assertEqual(1, r.returncode, r.stderr)
        self.assertIn("crashed", r.stdout)

    def test_garbage_from_the_device_is_never_a_pass(self):
        self.save_baseline()
        for mode in ("garbage", "still"):
            self.assertEqual(2, self.run_it(mode).returncode)

    def test_bad_baselines(self):
        self.assertEqual(2, self.run_it().returncode)
        for text in ("cold_start_ms fast\n", "# nothing\n", "\x00\x01\n"):
            self.base.write_text(text)
            self.assertEqual(2, self.run_it().returncode, text)
        self.base.write_text("player_janky_pct 1\n")
        r = self.run_it()
        self.assertEqual(1, r.returncode)
        self.assertIn("not measured", r.stdout)


if __name__ == "__main__":
    unittest.main()
