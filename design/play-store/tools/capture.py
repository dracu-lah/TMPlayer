#!/usr/bin/env python3
"""Raw app captures for the Play Store art, from the promo build's demo library on an emulator.

    ./gradlew :app:assemblePromo -PpromoShots
    emulator -avd tmplayer_promo -port 5558 -no-window -no-audio -gpu host   # in the background
    python3 -I design/play-store/tools/capture.py --serial emulator-5558 [--apk app/build/outputs/apk/promo/app-promo.apk] [form ...]

Same method as scripts/ios-store-pictures.py: the promo build (com.tmplayer.promo, its own
package, demo videos and the build's own art, no account) draws the real shared screens with the
system bars hidden (`--ez nobars true`), on the Pixel profile emulator resized per form factor with
`wm size` and `wm density`. Television is the TV layout (`--ez tv true`) on the panel set to
1920x1080, as the site's TV shots are taken. System demo mode is switched on first so a bar that
shows for a moment is generic. Never touches another package, never signs anything in or out.
PNG as the emulator writes it into build/shots/<form>/ (outside git). Size and density go back
at the end.
"""
from __future__ import annotations

import argparse
import struct
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
PACKAGE = "com.tmplayer.promo"
CAPTURE = f"{PACKAGE}/com.tmplayer.PromoCaptureActivity"
PLAYER = f"{PACKAGE}/com.tmplayer.PromoPlayerActivity"

META = ["--ez", "meta", "true", "--ez", "poster_thumbs", "true"]
LAND = ["--es", "orient", "land"]

# Form factor: panel size, density, extras every shot gets.
FORMS = {
    "phone": ((1080, 2400), 420, []),
    "phone-land": ((2400, 1080), 420, LAND),
    "tablet-7": ((1920, 1200), 320, LAND),
    "tablet-10": ((2560, 1600), 320, LAND),
    "tv": ((1920, 1080), 320, ["--ez", "tv", "true"]),
    # The tablets' bare full-bleed shot is 16:9 like Play's tablet slot, so it needs no crop. The 7
    # inch one is at 280 dpi: at 320 the panel is 540 dp tall and the subtitle picker fills the screen
    # instead of opening as a sheet over the player.
    "tablet-7-wide": ((1920, 1080), 280, LAND),
    "tablet-10-wide": ((2560, 1440), 320, LAND),
}

# (name, activity, extras) per form factor.
SHOTS = {
    "phone": [
        ("home", CAPTURE, ["--es", "screen", "home", *META]),
        ("chats", CAPTURE, ["--es", "screen", "chats", *META]),
        ("chat", CAPTURE, ["--es", "screen", "media", *META]),
        ("search", CAPTURE, ["--es", "screen", "media", "--es", "variant", "search", *META]),
        ("detail", CAPTURE, ["--es", "screen", "media", "--es", "variant", "resume", *META]),
        ("series", CAPTURE, ["--es", "screen", "media", "--es", "variant", "series-open", *META]),
        ("downloads", CAPTURE, ["--es", "screen", "downloads", "--ez", "downloads_demo", "true"]),
        ("settings", CAPTURE, ["--es", "screen", "settings"]),
        ("settings-accounts", CAPTURE, ["--es", "screen", "settings", "--es", "page", "accounts"]),
        ("settings-privacy", CAPTURE, ["--es", "screen", "settings", "--es", "page", "privacy"]),
        ("settings-subtitles", CAPTURE, ["--es", "screen", "settings", "--es", "page", "subtitles"]),
        ("player", PLAYER, ["--ez", "playing", "true"]),
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
    ],
    "phone-land": [
        ("player", PLAYER, ["--ez", "playing", "true"]),
        ("player-sub", PLAYER, ["--ez", "subtitles", "true"]),
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
        ("episodes", PLAYER, ["--ez", "episodes", "true"]),
        ("loader", PLAYER, ["--ez", "loader", "true"]),
        ("home", CAPTURE, ["--es", "screen", "home", *META]),
    ],
    "tablet-7": [
        ("home", CAPTURE, ["--es", "screen", "home", *META]),
        ("chat", CAPTURE, ["--es", "screen", "media", *META]),
        ("series", CAPTURE, ["--es", "screen", "media", "--es", "variant", "series-open", *META]),
        ("search", CAPTURE, ["--es", "screen", "media", "--es", "variant", "search", *META]),
        ("player", PLAYER, ["--ez", "playing", "true"]),
        ("loader", PLAYER, ["--ez", "loader", "true"]),
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
        ("episodes", PLAYER, ["--ez", "episodes", "true"]),
        ("downloads", CAPTURE, ["--es", "screen", "downloads", "--ez", "downloads_demo", "true"]),
    ],
    "tablet-10": [
        ("home", CAPTURE, ["--es", "screen", "home", *META]),
        ("chat", CAPTURE, ["--es", "screen", "media", *META]),
        ("series", CAPTURE, ["--es", "screen", "media", "--es", "variant", "series-open", *META]),
        ("search", CAPTURE, ["--es", "screen", "media", "--es", "variant", "search", *META]),
        ("player", PLAYER, ["--ez", "playing", "true"]),
        ("loader", PLAYER, ["--ez", "loader", "true"]),
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
        ("episodes", PLAYER, ["--ez", "episodes", "true"]),
        ("downloads", CAPTURE, ["--es", "screen", "downloads", "--ez", "downloads_demo", "true"]),
    ],
    "tablet-7-wide": [
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
    ],
    "tablet-10-wide": [
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
    ],
    "tv": [
        ("home", CAPTURE, ["--es", "screen", "home", *META]),
        ("chats", CAPTURE, ["--es", "screen", "chats", *META]),
        ("nextup", PLAYER, ["--ez", "nextup", "true"]),
        ("chat", CAPTURE, ["--es", "screen", "media", *META]),
        ("series", CAPTURE, ["--es", "screen", "media", "--es", "variant", "series-open", *META]),
        ("detail", CAPTURE, ["--es", "screen", "media", "--es", "variant", "resume", *META]),
        ("search", CAPTURE, ["--es", "screen", "media", "--es", "variant", "search", *META]),
        ("player", PLAYER, ["--ez", "playing", "true"]),
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"]),
        ("loader", PLAYER, ["--ez", "loader", "true"]),
        ("downloads", CAPTURE, ["--es", "screen", "downloads", "--ez", "downloads_demo", "true"]),
        ("settings", CAPTURE, ["--es", "screen", "settings"]),
    ],
}

DEMO = [
    ["clock", "-e", "hhmm", "0930"],
    ["battery", "-e", "level", "100", "-e", "plugged", "false"],
    ["network", "-e", "wifi", "show", "-e", "level", "4", "-e", "fully", "true"],
    ["network", "-e", "mobile", "show", "-e", "datatype", "none", "-e", "level", "4"],
    ["notifications", "-e", "visible", "false"],
    ["bars", "-e", "mode", "transparent"],
]


def adb(serial: str, *args: str, binary: bool = False, check: bool = True):
    done = subprocess.run(["adb", "-s", serial, *args], capture_output=True, check=check)
    return done.stdout if binary else done.stdout.decode("utf-8", "replace")


def demo_mode(serial: str, on: bool) -> None:
    if on:
        adb(serial, "shell", "settings", "put", "global", "sysui_demo_allowed", "1")
        adb(serial, "shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "enter")
        for command in DEMO:
            adb(serial, "shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", *command)
    else:
        adb(serial, "shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", "exit", check=False)


def shoot(serial: str, form: str, name: str, activity: str, extras: list[str], out: Path, size: tuple[int, int], theme: str = "dark") -> None:
    adb(serial, "shell", "am", "force-stop", PACKAGE)
    # `no_new`: the store art carries no "New" wording, so the show tiles' "New" badge is left off.
    adb(serial, "shell", "am", "start", "-W", "-n", activity, "--ez", "nobars", "true", "--ez", "no_new", "true",
        "--es", "theme", theme, *FORMS[form][2], *extras)
    time.sleep(9.0)
    data = adb(serial, "exec-out", "screencap", "-p", binary=True)
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise SystemExit(f"{form}/{name}: the capture is not a PNG")
    got = struct.unpack(">II", data[16:24])
    if got != size:
        print(f"{form}/{name}: the capture is {got[0]}x{got[1]}, wanted {size[0]}x{size[1]}", file=sys.stderr)
    path = out / f"{name}.png"
    path.write_bytes(data)
    print(f"{path.relative_to(ROOT)}  {got[0]}x{got[1]}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Raw captures for the Play Store art")
    parser.add_argument("--serial", default="emulator-5558")
    parser.add_argument("--apk", help="install this promo APK first (adb install -r)")
    parser.add_argument("--theme", default="dark", choices=["dark", "light"], help="light writes to build/shots-light/")
    parser.add_argument("--only", help="comma separated shot names")
    parser.add_argument("forms", nargs="*", default=list(FORMS))
    args = parser.parse_args()
    if args.apk:
        adb(args.serial, "install", "-r", "-g", args.apk)
    if PACKAGE not in adb(args.serial, "shell", "pm", "list", "packages", PACKAGE):
        raise SystemExit(f"{PACKAGE} is not installed on {args.serial}")
    only = set(args.only.split(",")) if args.only else None
    demo_mode(args.serial, True)
    try:
        for form in args.forms:
            (width, height), density, _ = FORMS[form]
            adb(args.serial, "shell", "wm", "size", f"{width}x{height}")
            adb(args.serial, "shell", "wm", "density", str(density))
            time.sleep(2.0)
            out = ROOT / "build" / ("shots" if args.theme == "dark" else "shots-light") / form
            out.mkdir(parents=True, exist_ok=True)
            for name, activity, extras in SHOTS[form]:
                if only and name not in only:
                    continue
                shoot(args.serial, form, name, activity, extras, out, (width, height), args.theme)
    finally:
        adb(args.serial, "shell", "am", "force-stop", PACKAGE, check=False)
        adb(args.serial, "shell", "wm", "size", "reset", check=False)
        adb(args.serial, "shell", "wm", "density", "reset", check=False)
        demo_mode(args.serial, False)
    return 0


if __name__ == "__main__":
    sys.exit(main())
