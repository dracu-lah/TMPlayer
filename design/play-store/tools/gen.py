#!/usr/bin/env python3
"""Generates the store art backdrops and lifestyle scenes with Gemini, from prompts.md only.

    python3 -I design/play-store/tools/gen.py [name ...]

Reads every "### name (ratio)" block in design/play-store/prompts.md, sends ONLY that generic
prompt text (never a screenshot, never user data) to the Gemini image model and writes
design/play-store/art/raw/<name>.png exactly as returned (no recompression). The key comes from
GEMINI_API_KEY in the environment and is never printed. Standard library only.
"""
from __future__ import annotations

import base64
import json
import os
import re
import sys
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
MODEL = os.environ.get("STORE_ART_MODEL", "gemini-3-pro-image")
URL = f"https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent"


def prompts() -> dict[str, tuple[str, str]]:
    text = (HERE / "prompts.md").read_text()
    found = {}
    for match in re.finditer(r"^### ([a-z0-9-]+) \(([0-9]+:[0-9]+)\)\n\n(.+?)(?=\n\n|\Z)", text, re.M | re.S):
        found[match.group(1)] = (match.group(2), " ".join(match.group(3).split()))
    return found


def generate(name: str, ratio: str, prompt: str) -> Path:
    body = json.dumps({
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": ratio, "imageSize": "2K"}},
    }).encode()
    request = urllib.request.Request(URL, data=body, headers={
        "Content-Type": "application/json",
        "x-goog-api-key": os.environ["GEMINI_API_KEY"],
    })
    with urllib.request.urlopen(request, timeout=300) as answer:
        data = json.load(answer)
    for candidate in data.get("candidates", []):
        for part in candidate.get("content", {}).get("parts", []):
            inline = part.get("inlineData") or part.get("inline_data")
            if inline and inline.get("mimeType", "").startswith("image/"):
                ext = "png" if inline["mimeType"] == "image/png" else "jpg"
                out = HERE / "art" / "raw" / f"{name}.{ext}"
                out.parent.mkdir(parents=True, exist_ok=True)
                out.write_bytes(base64.b64decode(inline["data"]))
                return out
    raise RuntimeError(f"{name}: no image in the answer ({str(data)[:300]})")


def main() -> int:
    every = prompts()
    wanted = sys.argv[1:] or list(every)
    failed = 0
    for name in wanted:
        ratio, prompt = every[name]
        try:
            print(generate(name, ratio, prompt))
        except Exception as error:  # noqa: BLE001 - report and go on with the next prompt
            failed += 1
            print(f"{name}: failed: {str(error)[:300]}", file=sys.stderr)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
