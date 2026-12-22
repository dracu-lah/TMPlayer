#!/usr/bin/env python3
"""Frame profile of every screen on a debug build, over adb, in rounds.

    python3 -I scripts/perf/profile_screens.py --serial d3f7da23 --kind phone --rounds 3 --out /tmp/perf/poco
    python3 -I scripts/perf/profile_screens.py --serial 192.168.1.2:5555 --kind tv --rounds 3 --out /tmp/perf/tv

Needs a DEBUG build installed (`com.tmplayer`, the in-app ScreenProfiler in app/src/dev). Each round:
reset the profiler (`am broadcast -a com.tmplayer.DUMP_PERF --ez reset true`), walk the screens with taps
and swipes (phone) or D-pad key events (tv), dump, pull perf.json. Writes <out>/round-N.json, then
<out>/summary.json and <out>/summary.csv with the median per screen over the rounds.
Reads labels like scripts/devicepass; installs, clears and deletes nothing. A step that cannot run
(label missing, another app in front) is logged and skipped, never fatal.
"""
from __future__ import annotations

import argparse
import csv
import json
import statistics
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "devicepass"))
from adb_flow import Device, Skip, Strings  # noqa: E402

S = Strings()
FIELDS = ["frames", "over", "slow", "jankPct", "p50", "p90", "p99", "worst", "framesPer5s", "activeMs", "cpuPct"]
FIELDS += [
    "hitchMsPerS", "motionMs", "missed", "longestGapMs", "frozen", "delayMs", "inputMs", "animMs", "layoutMs", "drawMs",
    "syncMs", "commandMs", "swapMs", "gpuMs", "overrunMs", "visits", "gcCount", "gcMs", "rebuffers", "rebufferMs", "droppedFrames",
]
# 0 means not measured in that round, so it stays out of the median.
MEASURED = ["heapMb", "nativeMb", "pssMb", "openMs", "readyMs", "threads", "hz", "batteryC"]
FIELDS += MEASURED
REMOTE = "/sdcard/Android/data/com.tmplayer/files/perf.json"


def merge_rounds(rounds: list[dict]) -> dict:
    """Median of each field per screen over the rounds that saw it. Garbage (missing keys, non numbers) is skipped."""
    out: dict[str, dict] = {}
    names: list[str] = []
    for r in rounds:
        scr = r.get("screens") if isinstance(r, dict) else None
        if isinstance(scr, dict):
            names += [n for n in scr if n not in names]
    for n in names:
        row: dict[str, float] = {"rounds": 0}
        for f in FIELDS:
            vals = []
            for r in rounds:
                v = (r.get("screens") or {}).get(n, {}).get(f) if isinstance(r, dict) and isinstance(r.get("screens"), dict) else None
                if isinstance(v, (int, float)) and not isinstance(v, bool) and v == v and abs(v) != float("inf") and not (f in MEASURED and v <= 0):
                    vals.append(float(v))
            row[f] = round(statistics.median(vals), 2) if vals else 0.0
            row["rounds"] = max(row["rounds"], len(vals))
        out[n] = row
    return out


def walk_phone(d: Device) -> None:
    home, chats = S("browse.tab_home", "Home"), S("browse.tab_chats", "Chats")
    steps = [
        ("home", lambda: d.tap_label(home, required=False, exact=True)),
        ("home scroll", lambda: d.scroll("down", 4, fast=True)),
        ("home back to top", lambda: d.scroll("up", 4, fast=True)),
        ("history", lambda: d.tap_label(S("browse.tab_history", "History"), required=False, exact=True)),
        ("favourites", lambda: d.tap_label(S("browse.tab_favourites", "Favourites"), required=False, exact=True)),
        ("chats", lambda: d.tap_label(chats, required=False, exact=True)),
        ("chats scroll", lambda: d.scroll("down", 4, fast=True)),
        ("search", lambda: d.tap_label(S("common.search", "Search"), required=False, exact=True)),
        ("profile popover", lambda: d.tap_label(S("nav.profile", "Your account, Favourites, Downloads and Settings"), required=False, exact=True)),
        ("settings", lambda: d.tap_label(S("nav.settings", "Settings"), required=False, exact=True)),
        ("settings scroll", lambda: d.scroll("down", 3)),
        ("back", lambda: d.back()),
        ("downloads", lambda: (d.tap_label(S("nav.profile", "Your account"), required=False, exact=True), d.tap_label(S("nav.downloads", "Downloads"), required=False, exact=True))),
        ("back2", lambda: d.back(2)),
    ]
    run_steps(d, steps)


def walk_tv(d: Device) -> None:
    k = d.key
    steps = [
        ("rail left", lambda: k("left", 3)),
        ("rail down", lambda: k("down", 5)),
        ("rail up", lambda: k("up", 5)),
        ("enter home", lambda: k("right", 1)),
        ("home rows down", lambda: k("down", 8, pause=0.25)),
        ("home row right", lambda: k("right", 10, pause=0.2)),
        ("home row left", lambda: k("left", 10, pause=0.2)),
        ("home rows up", lambda: k("up", 8, pause=0.25)),
        ("open detail", lambda: k("center", 1, pause=1.5)),
        ("detail down", lambda: k("down", 4)),
        ("detail up", lambda: k("up", 4)),
        ("detail back", lambda: k("back", 1, pause=1.0)),
        ("rail chats", lambda: (k("left", 3), k("down", 3), k("center", 1, pause=1.5))),
        ("chats grid", lambda: k("down", 6, pause=0.25)),
        ("idle 6s", lambda: time.sleep(6)),
    ]
    run_steps(d, steps)


def run_steps(d: Device, steps: list) -> None:
    for name, fn in steps:
        try:
            fn()
        except Skip as e:
            d.log(f"skip {name}: {e}")
        except Exception as e:  # a failed step must not end the round
            d.log(f"step {name} failed: {e}")
        time.sleep(1.2)


def broadcast(d: Device, reset: bool) -> None:
    args = ["am", "broadcast", "-a", "com.tmplayer.DUMP_PERF", "-p", d.package]
    if reset:
        args += ["--ez", "reset", "true"]
    d.shell(*args)


def pull(d: Device, dest: Path) -> dict:
    r = subprocess.run([d.adb, "-s", d.serial, "pull", REMOTE, str(dest)], capture_output=True, text=True, timeout=30)
    if r.returncode == 0:
        try:
            return json.loads(dest.read_text())
        except ValueError:
            pass
    # Fallback: the same JSON is logged under tm-perf-dump.
    log = d.shell("logcat", "-d", "-s", "tm-perf-dump:I", timeout=30)
    for line in reversed(log.splitlines()):
        i = line.find("{\"device\"")
        if i >= 0:
            try:
                return json.loads(line[i:])
            except ValueError:
                continue
    return {}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", required=True)
    ap.add_argument("--kind", choices=["phone", "tv"], required=True)
    ap.add_argument("--rounds", type=int, default=3)
    ap.add_argument("--out", required=True)
    ap.add_argument("--hud", action="store_true", help="show the on-screen HUD (fps, jank, screen, heap) while walking, for recordings")
    ap.add_argument("--package", default="com.tmplayer")
    a = ap.parse_args()
    out = Path(a.out)
    d = Device(a.serial, out_dir=out, package=a.package)
    d.launch(tv=a.kind == "tv", wait=6)
    if a.hud:
        d.shell("am", "broadcast", "-a", "com.tmplayer.DUMP_PERF", "-p", d.package, "--ez", "hud", "true")
    rounds = []
    for i in range(1, max(1, a.rounds) + 1):
        d.log(f"round {i}")
        broadcast(d, reset=True)
        time.sleep(1)
        (walk_tv if a.kind == "tv" else walk_phone)(d)
        broadcast(d, reset=False)
        time.sleep(1.5)
        r = pull(d, out / f"round-{i}.json")
        if not r:
            d.log("no profile pulled: is a debug build installed?")
        rounds.append(r)
    merged = merge_rounds(rounds)
    (out / "summary.json").write_text(json.dumps(merged, indent=2))
    with open(out / "summary.csv", "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["screen", "rounds"] + FIELDS)
        for n, row in merged.items():
            w.writerow([n, row["rounds"]] + [row[x] for x in FIELDS])
    print(f"{'screen':24} {'hitch':>6} {'frames':>6} {'jank%':>6} {'p50':>6} {'p90':>6} {'p99':>6} {'worst':>7} {'f/5s':>6}")
    for n, r in sorted(merged.items(), key=lambda kv: -kv[1]["hitchMsPerS"]):
        print(f"{n:24} {r['hitchMsPerS']:6.1f} {r['frames']:6.0f} {r['jankPct']:6.1f} {r['p50']:6.1f} {r['p90']:6.1f} {r['p99']:6.1f} {r['worst']:7.1f} {r['framesPer5s']:6.1f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
