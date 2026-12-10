"""Lion boss character for style 01: reference stills (Gemini image model) and image-to-video clips (Gemini Omni).

Usage (from site/design/video, needs GEMINI_API_KEY, ffmpeg, Pillow):
  python3 tools/styles/boss_char.py img  <out.png> <aspect> "<prompt>" [ref.png ...]
  python3 tools/styles/boss_char.py vid  <out.mp4> <seconds> "<prompt>" [first_frame_or_refs.png ...]
  python3 tools/styles/boss_char.py sheet <clip.mp4> [frames]     -> <clip>-sheet.jpg (frames side by side)
One image passed to vid is the first frame; several are subject references (max 3 per character).
Prompts and picks are logged in public/assets/footage/01-sheru-boss/CHARACTER.md.
"""
import base64
import io
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

from PIL import Image

KEY = os.environ["GEMINI_API_KEY"]
API = "https://generativelanguage.googleapis.com/v1beta/"
IMAGE_MODEL = "gemini-3-pro-image"
VIDEO_MODEL = "gemini-omni-1.2-flash"


def post(path, body, timeout):
    req = urllib.request.Request(API + path, json.dumps(body).encode(),
                                 {"Content-Type": "application/json", "x-goog-api-key": KEY})
    for attempt in range(2):
        try:
            return json.load(urllib.request.urlopen(req, timeout=timeout))
        except urllib.error.HTTPError as e:
            msg = e.read()[:400].decode(errors="replace")
            print("HTTP", e.code, msg, file=sys.stderr)
            if e.code in (400, 403) or attempt == 1:
                raise SystemExit(f"FAIL {e.code}")
            time.sleep(10)


def b64(path):
    return base64.b64encode(open(path, "rb").read()).decode()


def img(out, aspect, prompt, refs):
    parts = [{"inlineData": {"mimeType": "image/png", "data": b64(r)}} for r in refs] + [{"text": prompt}]
    body = {"contents": [{"parts": parts}],
            "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": aspect, "imageSize": "1K"}}}
    r = post(f"models/{IMAGE_MODEL}:generateContent", body, 300)
    for c in r.get("candidates", []):
        for p in c.get("content", {}).get("parts", []):
            if "inlineData" in p:
                Image.open(io.BytesIO(base64.b64decode(p["inlineData"]["data"]))).save(out)
                print("OK", out)
                return
    raise SystemExit("NOIMAGE " + json.dumps(r)[:400])


def vid(out, seconds, prompt, images):
    content = [{"type": "image", "data": b64(i), "mime_type": "image/png"} for i in images] + [{"type": "text", "text": prompt}]
    body = {"model": VIDEO_MODEL, "input": content, "background": False, "store": False, "stream": False,
            "response_format": {"type": "video", "aspect_ratio": "9:16", "resolution": "1080p", "duration": f"{seconds}s"}}
    r = post("interactions", body, 900)
    for s in r.get("steps", []):
        for c in s.get("content", []):
            if c.get("type") == "video" and c.get("data"):
                open(out, "wb").write(base64.b64decode(c["data"]))
                print("OK", out)
                return
    raise SystemExit("NOVIDEO " + json.dumps(r)[:400])


def sheet(clip, n=6):
    dur = float(subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", clip]))
    out = clip.rsplit(".", 1)[0] + "-sheet.jpg"
    step = dur / n
    subprocess.run(["ffmpeg", "-y", "-v", "error", "-i", clip, "-vf",
                    f"fps=1/{step:.3f},scale=270:-2,tile={n}x1", "-frames:v", "1", "-q:v", "3", out], check=True)
    print(out)


if __name__ == "__main__":
    cmd, a = sys.argv[1], sys.argv[2:]
    if cmd == "img":
        img(a[0], a[1], a[2], a[3:])
    elif cmd == "vid":
        vid(a[0], int(a[1]), a[2], a[3:])
    elif cmd == "sheet":
        sheet(a[0], int(a[1]) if len(a) > 1 else 6)
