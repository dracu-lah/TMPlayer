#!/usr/bin/env python3
"""The site's and README's screenshots from the promo captures (T12c, 2026-12-05).

    python3 -I design/play-store/tools/capture.py --apk app/build/outputs/apk/promo/app-promo.apk tv phone
    python3 -I design/play-store/tools/capture.py --theme light --only home,chats,chat,search tv phone
    TMPLAYER_PROMO=$PWD/build/promo-desktop ./gradlew :desktop:cleanTest :desktop:test --tests '*PromoShots*' -Pshots=true -PdesktopVersion=<x.y.z>
    python3 -I design/play-store/tools/site-shots.py      # then: python3 scripts/site-shot-variants.py <names>

Crops and converts the raw PNGs in build/ (outside git) to the WebP the site names, quality 88 as
docs/agents/screenshots.md says, full size, no resize. The annotated ones (tv-rail, tv-search,
tv-next-episode, desktop-grid-badges, desktop-subtitles-online) come from scripts/annotate-shot.py
and its specs, fed by `stage_annotation_sources`. Prints the site names it wrote, for the
variants script.
"""
from __future__ import annotations

import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
BUILD = ROOT / "build"
SITE = ROOT / "site" / "public" / "screenshots"
README = ROOT / "docs" / "screenshots"

# site name -> (raw capture relative to build/, crop x y w h or None)
TV_TOP = (0, 0, 1920, 820)
TV_CONTINUE = (0, 620, 1920, 460)
PHONE_TOP = (0, 0, 1080, 1440)
DESK_TOP = (0, 0, 1920, 620)


def pair(name: str, dark: str, light: str | None, crop=None) -> dict:
    out = {name: (dark, crop)}
    if light:
        out[f"{name}-light"] = (light, crop)
    return out


SHOTS: dict[str, tuple[str, tuple | None]] = {}
SHOTS |= pair("tv-chats", "shots/tv/chats.png", "shots-light/tv/chats.png")
SHOTS |= pair("tv-continue", "shots/tv/home.png", "shots-light/tv/home.png", TV_CONTINUE)
SHOTS |= pair("tv-grid", "shots/tv/chat.png", "shots-light/tv/chat.png")
SHOTS |= pair("tv-grid-top", "shots/tv/chat.png", "shots-light/tv/chat.png", TV_TOP)
SHOTS |= pair("tv-home", "shots/tv/home.png", "shots-light/tv/home.png")
SHOTS |= pair("tv-player", "shots/tv/player.png", None)
SHOTS |= pair("phone-chats", "shots/phone/chats.png", "shots-light/phone/chats.png")
SHOTS |= pair("phone-grid", "shots/phone/chat.png", "shots-light/phone/chat.png")
SHOTS |= pair("phone-grid-top", "shots/phone/chat.png", "shots-light/phone/chat.png", PHONE_TOP)
SHOTS |= pair("desktop-grid", "promo-desktop/grid.png", "promo-desktop/grid-light.png")
SHOTS |= pair("desktop-grid-top", "promo-desktop/grid.png", "promo-desktop/grid-light.png", DESK_TOP)
SHOTS |= pair("desktop-player", "promo-desktop/player.png", None)

# The README's own copies.
README_SHOTS = {"tv-chats": "tv-chats", "desktop-grid": "desktop-grid", "desktop-player": "desktop-player"}

# Raw names scripts/annotations/*.json read from build/shots/.
ANNOTATION_SOURCES = {
    "tv-home-dark.png": "shots/tv/home.png",
    "tv-home-light.png": "shots-light/tv/home.png",
    "tv-search-dark.png": "shots/tv/search.png",
    "tv-search-light.png": "shots-light/tv/search.png",
    "tv-next-episode.png": "shots/tv/nextup.png",
    "desktop/grid.png": "promo-desktop/grid.png",
    "desktop/grid-light.png": "promo-desktop/grid-light.png",
    "desktop/player-subtitles-online.png": "promo-desktop/player-subtitles-online.png",
}


def webp(src: Path, dst: Path, crop) -> None:
    cmd = ["magick", str(src)]
    if crop:
        x, y, w, h = crop
        cmd += ["-crop", f"{w}x{h}+{x}+{y}", "+repage"]
    cmd += ["-define", "webp:method=6", "-define", "webp:sharp-yuv=true", "-quality", "88", str(dst)]
    subprocess.run(cmd, check=True)


def stage_annotation_sources() -> None:
    for name, src in ANNOTATION_SOURCES.items():
        target = BUILD / "shots" / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(BUILD / src, target)


def main() -> int:
    names = []
    for name, (raw, crop) in SHOTS.items():
        webp(BUILD / raw, SITE / f"{name}.webp", crop)
        names.append(name)
    for name, site in README_SHOTS.items():
        shutil.copyfile(SITE / f"{site}.webp", README / f"{name}.webp")
    stage_annotation_sources()
    print(" ".join(names))
    return 0


if __name__ == "__main__":
    sys.exit(main())
