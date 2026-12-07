#!/usr/bin/env python3
"""Renders every iPhone and iPad picture in design/ios-art/src/shots.js into iosApp/screenshots.

    python3 -I scripts/ios-store-pictures.py ...            # the raw captures, build/ios-shots
    python3 -I design/ios-art/tools/render.py [id ...] [--out DIR]

Serves the repository root on 127.0.0.1 (Chromium will not load web fonts into a file:// page),
opens src/shot.html?id=<id> at the picture's exact size, checks the PNG it wrote is that size and
flattens it to 24 bit RGB losslessly (App Store Connect takes no alpha; AltStore reads PNG or JPEG).
The hooks draw the owner's photo (design/ios-art/out/hook-iphone.png, hook-ipad.png) when it is
there and their fallback layout when not; the line printed says which. Global rule: Chromium, never
Google Chrome. Same method as design/play-store/tools/render.py.
"""
from __future__ import annotations

import argparse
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


def shots() -> list[dict]:
    text = (HERE / "src" / "shots.js").read_text()
    body = text[text.index("[") : text.rindex("]") + 1]
    # shots.js is plain JSON inside `window.SHOTS = ...;` apart from comments and trailing commas.
    body = re.sub(r"^\s*//.*$", "", body, flags=re.M)
    body = re.sub(r",(\s*[\]}])", r"\1", body)
    return json.loads(body)


def png_size(path: Path) -> tuple[int, int]:
    return struct.unpack(">II", path.read_bytes()[16:24])


def main() -> int:
    parser = argparse.ArgumentParser(description="iPhone and iPad pictures for the AltStore source")
    parser.add_argument("ids", nargs="*")
    parser.add_argument("--out", default=str(ROOT / "iosApp" / "screenshots"), help="folder holding iphone/ and ipad/")
    args = parser.parse_args()

    class Quiet(http.server.SimpleHTTPRequestHandler):
        def log_message(self, *_):
            pass

    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), partial(Quiet, directory=str(ROOT)))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    port = server.server_address[1]
    failed = 0
    try:
        with tempfile.TemporaryDirectory() as profile:
            for spec in shots():
                if args.ids and spec["id"] not in args.ids:
                    continue
                w, h = spec["size"]
                out = Path(args.out) / spec["out"]
                out.parent.mkdir(parents=True, exist_ok=True)
                note = ""
                photo = "1"
                if "photo" in spec:
                    src = (HERE / "src" / spec["photo"]["src"]).resolve()
                    photo = "1" if src.exists() else "0"
                    note = f"  photo {src.relative_to(ROOT)}" if src.exists() else f"  fallback (waits for {src.relative_to(ROOT)})"
                url = f"http://127.0.0.1:{port}/design/ios-art/src/shot.html?id={spec['id']}&photo={photo}"
                subprocess.run([
                    "chromium-browser", "--headless=new", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    f"--user-data-dir={profile}", "--force-device-scale-factor=1", f"--window-size={w},{h}",
                    f"--screenshot={out}", "--virtual-time-budget=10000", url,
                ], capture_output=True, check=True)
                subprocess.run(["magick", str(out), "-alpha", "off", "-depth", "8", "-type", "TrueColor", f"PNG24:{out}"], check=True)
                got = png_size(out)
                ok = got == (w, h)
                failed += not ok
                print(f"{'ok  ' if ok else 'SIZE'} {out.relative_to(ROOT) if out.is_relative_to(ROOT) else out}  {got[0]}x{got[1]}{note}")
    finally:
        server.shutdown()
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
