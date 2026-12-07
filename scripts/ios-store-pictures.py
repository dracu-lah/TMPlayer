#!/usr/bin/env python3
"""Raw app captures for the iPhone and iPad pictures of the AltStore / SideStore source (docs/IOS.md,
"Pictures for the source").

These are NOT simulator captures. TMPlayer's screens are shared Compose, so this draws the real
ones from the Android promo build (`app/src/promo`, demo library only: invented videos, the build's
own art, no account) on an emulator whose display is set to an iPhone's or an iPad's size, with the
system bars hidden so the content alone is in the picture. design/ios-art/tools/render.py then puts
them in a drawn iPhone or iPad under a caption and writes iosApp/screenshots/iphone and /ipad. A real
simulator capture should replace the raw captures when a Mac is available (docs/IOS.md).

    ./gradlew :app:assemblePromo -PpromoShots
    emulator -avd tmplayer_promo -port 5558 -no-window -no-audio -gpu host -no-snapshot-load   # background
    python3 -I scripts/ios-store-pictures.py --serial emulator-5558 [--apk ...] [form ...] [--only name,...]

The promo build is its own package (com.tmplayer.promo), so no real install or login is touched. The
display size and density are put back at the end. PNG as the emulator writes it, never recompressed,
into build/ios-shots/<form>/<name>.png (outside git). Standard library only.
"""
from __future__ import annotations

import argparse
import struct
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKAGE = "com.tmplayer.promo"
CAPTURE = f"{PACKAGE}/com.tmplayer.PromoCaptureActivity"
PLAYER = f"{PACKAGE}/com.tmplayer.PromoPlayerActivity"

META = ["--ez", "meta", "true", "--ez", "poster_thumbs", "true"]
LAND = ["--es", "orient", "land"]

# Form: panel size in pixels, Android density, extras every shot gets. iPhone 6.9 inch (17 Pro Max):
# 1320x2868 at 3x, 440 x 956 points; Android density 480 is 3x, so the layout is 440 dp wide as on the
# phone. Its status bar takes the top 62 points (186 px): "iphone-full" is the whole screen (Home's
# picture runs under the status bar; the emulator's cutout inset puts the chat's header just below it;
# the subtitle page leaves that band empty), "iphone" the screen below it for the player, whose top row
# would sit under the drawn status bar. iPad Pro 13 inch: 2752x2064 landscape at 2x; density 320 is 2x;
# its status bar is 24 points (48 px).
FORMS = {
    "iphone": ((1320, 2682), 480, []),
    "iphone-full": ((1320, 2868), 480, []),
    "iphone-land": ((2868, 1320), 480, LAND),
    "ipad": ((2752, 2016), 320, LAND),
    "ipad-full": ((2752, 2064), 320, LAND),
}

# (name, activity, extras, swipe) per form. swipe, when set, is "x1 y1 x2 y2" in pixels, run after the
# screen settles, slowly so the list does not fling: iPad Home scrolled to its rows, the iPad series
# page to its episodes.
# The series page without `meta`: with it the page credits its metadata source with that service's
# logo, which no store picture shows, and no scroll takes the credit out of view on the iPad.
SERIES = ["--es", "screen", "media", "--es", "variant", "series-open", "--ez", "poster_thumbs", "true"]
SHOTS = {
    "iphone": [
        ("player", PLAYER, ["--ez", "playing", "true"], None),
    ],
    "iphone-full": [
        ("home", CAPTURE, ["--es", "screen", "home", *META], None),
        ("chat", CAPTURE, ["--es", "screen", "media", *META], None),
        ("player", PLAYER, ["--ez", "playing", "true"], None),
        ("picker", PLAYER, ["--ez", "subtitles", "true", "--es", "picker", "subtitles"], None),
    ],
    "iphone-land": [
        ("player-sub", PLAYER, ["--ez", "playing", "true", "--ez", "subtitles", "true"], None),
    ],
    "ipad": [
        ("home-rows", CAPTURE, ["--es", "screen", "home", *META], "1376 1800 1376 565"),
        ("series", CAPTURE, SERIES, "1376 1700 1376 1000"),
    ],
    "ipad-full": [
        ("home", CAPTURE, ["--es", "screen", "home", *META], None),
        ("player", PLAYER, ["--ez", "playing", "true"], None),
    ],
}


def adb(serial: str, *args: str, binary: bool = False, check: bool = True):
    done = subprocess.run(["adb", "-s", serial, *args], capture_output=True, check=check)
    return done.stdout if binary else done.stdout.decode("utf-8", "replace")


def png_size(data: bytes) -> tuple[int, int]:
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise SystemExit("the capture is not a PNG")
    return struct.unpack(">II", data[16:24])


def shoot(serial: str, form: str, name: str, activity: str, extras: list[str], swipe: str | None, theme: str, out: Path) -> None:
    size = FORMS[form][0]
    adb(serial, "shell", "am", "force-stop", PACKAGE)
    # `no_new`: the store art carries no "New" wording, so the show tiles' "New" badge is left off.
    adb(serial, "shell", "am", "start", "-W", "-n", activity, "--ez", "nobars", "true", "--ez", "no_new", "true",
        "--es", "theme", theme, *FORMS[form][2], *extras)
    # The first frame, the art and the bars hiding (the activity hides them once its window has focus).
    time.sleep(9.0)
    if swipe:
        adb(serial, "shell", "input", "swipe", *swipe.split(), "2500")
        time.sleep(2.5)
    data = adb(serial, "exec-out", "screencap", "-p", binary=True)
    got = png_size(data)
    if got != size:
        raise SystemExit(f"{form}/{name}: the capture is {got[0]}x{got[1]}, wanted {size[0]}x{size[1]}")
    path = out / f"{name}.png"
    path.write_bytes(data)
    print(f"{path.relative_to(ROOT)}  {got[0]}x{got[1]}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Raw captures for the iPhone and iPad pictures")
    parser.add_argument("--serial", default="emulator-5558")
    parser.add_argument("--theme", choices=["dark", "light"], default="dark")
    parser.add_argument("--apk", help="install this promo APK first (adb install -r)")
    parser.add_argument("--only", help="comma separated shot names")
    parser.add_argument("forms", nargs="*", default=list(FORMS), help=", ".join(FORMS))
    args = parser.parse_args()
    if unknown := [f for f in args.forms if f not in FORMS]:
        parser.error(f"unknown form {', '.join(unknown)}; known: {', '.join(FORMS)}")

    if args.apk:
        adb(args.serial, "install", "-r", "-g", args.apk)
    if PACKAGE not in adb(args.serial, "shell", "pm", "list", "packages", PACKAGE):
        raise SystemExit(f"{PACKAGE} is not installed on {args.serial}: build it with ./gradlew :app:assemblePromo -PpromoShots and pass --apk")
    only = set(args.only.split(",")) if args.only else None
    try:
        for form in args.forms:
            (width, height), density, _ = FORMS[form]
            adb(args.serial, "shell", "wm", "size", f"{width}x{height}")
            adb(args.serial, "shell", "wm", "density", str(density))
            time.sleep(2.0)
            out = ROOT / "build" / "ios-shots" / form
            out.mkdir(parents=True, exist_ok=True)
            for name, activity, extras, swipe in SHOTS[form]:
                if not only or name in only:
                    shoot(args.serial, form, name, activity, extras, swipe, args.theme, out)
    finally:
        adb(args.serial, "shell", "am", "force-stop", PACKAGE, check=False)
        adb(args.serial, "shell", "wm", "size", "reset", check=False)
        adb(args.serial, "shell", "wm", "density", "reset", check=False)
    return 0


if __name__ == "__main__":
    sys.exit(main())
