#!/usr/bin/env python3
"""Renders every store image in src/shots.js to design/play-store/<out> with Chromium headless.

    python3 -I design/play-store/tools/render.py [id ...]

Serves the repository root on 127.0.0.1 (Chromium will not load web fonts into a file:// page),
opens src/shot.html?id=<id> at the image's exact size, and checks the PNG it wrote is that size.
Entries marked "keep" in shots.js (the icon and the TV banner) are drawn only when named.
TV screenshots are not drawn here: they are the unaltered 1920x1080 captures, only their unused alpha
channel dropped losslessly
(see COPIES). Play's feature graphic and TV banner take no alpha, so those two are flattened to
8 bit RGB losslessly with ImageMagick. Global rule: Chromium, never Google Chrome.
"""
from __future__ import annotations

import http.server
import json
import re
import struct
import subprocess
import sys
import tempfile
import threading
from functools import partial
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
ROOT = HERE.parent.parent
NO_ALPHA = {"feature-graphic", "feature-graphic-tv", "tv-banner"}

# Unaltered TV captures: build/shots/tv/<name>.png -> tv/<file>.
COPIES = [
    ("home", "tv/01-home.png"),
    ("chat", "tv/02-chat.png"),
    # Not "series": its page credits the metadata source with that service's logo, and the art
    # shows no other brand's mark. The next-up card says the same thing: episodes play in order.
    ("nextup", "tv/03-next.png"),
    ("player", "tv/04-player.png"),
    ("picker", "tv/05-subtitles.png"),
    ("search", "tv/06-search.png"),
    # "detail" is left out until the demo file name stops looking like a release name (review.md).
]


def shots() -> list[dict]:
    text = (HERE / "src" / "shots.js").read_text()
    body = text[text.index("[", text.index("window.SHOTS")) : text.rindex("]") + 1]
    # shots.js is plain JSON inside `window.SHOTS = ...;` apart from comments and trailing commas.
    body = re.sub(r"^\s*//.*$", "", body, flags=re.M)
    body = re.sub(r",(\s*[\]}])", r"\1", body)
    return json.loads(body)


def png_size(path: Path) -> tuple[int, int]:
    data = path.read_bytes()[:24]
    return struct.unpack(">II", data[16:24])


def main() -> int:
    wanted = set(sys.argv[1:])
    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *args):  # noqa: D401 - no request log
            pass

    handler = partial(Quiet, directory=str(ROOT))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    port = server.server_address[1]
    failed = 0
    try:
        with tempfile.TemporaryDirectory() as profile:
            for spec in shots():
                if (wanted and spec["id"] not in wanted) or (not wanted and spec.get("keep")):
                    continue
                w, h = spec["size"]
                out = HERE / spec["out"]
                out.parent.mkdir(parents=True, exist_ok=True)
                url = f"http://127.0.0.1:{port}/design/play-store/src/shot.html?id={spec['id']}"
                subprocess.run([
                    "chromium-browser", "--headless=new", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    f"--user-data-dir={profile}", "--force-device-scale-factor=1", f"--window-size={w},{h}",
                    f"--screenshot={out}", "--virtual-time-budget=8000", url,
                ], capture_output=True, check=True)
                if spec["id"] in NO_ALPHA:
                    subprocess.run(["magick", str(out), "-alpha", "off", "-depth", "8", "-type", "TrueColor", f"PNG24:{out}"], check=True)
                got = png_size(out)
                ok = got == (w, h)
                failed += not ok
                print(f"{'ok  ' if ok else 'SIZE'} {spec['out']}  {got[0]}x{got[1]}")
    finally:
        server.shutdown()
    if not wanted or "tv" in wanted:
        for name, target in COPIES:
            source = ROOT / "build" / "shots" / "tv" / f"{name}.png"
            if source.exists():
                (HERE / target).parent.mkdir(parents=True, exist_ok=True)
                # Same pixels, alpha channel dropped losslessly: Play wants 24 bit PNG for TV shots.
                subprocess.run(["magick", str(source), "-alpha", "off", "-depth", "8", "-type", "TrueColor", f"PNG24:{HERE / target}"], check=True)
                print(f"copy {target}  {'x'.join(map(str, png_size(HERE / target)))}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
