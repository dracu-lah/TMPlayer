#!/usr/bin/env python3
"""Shared pipeline for the Instagram posts: gen(), retint() to the fixed card colour, render()."""
import os, sys, json, base64, urllib.request, subprocess, tempfile, shutil
import numpy as np
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
CARD = (173, 225, 246)  # #ADE1F6
MODEL = "gemini-3.1-flash-image"
AD = ("Style: soft glossy 3D toy clay render, like a premium app illustration. One single object group, chunky rounded forms, thick bevels, smooth satin plastic and clay material with a gentle sheen, tiny fingerprint-free surface, no texture noise. Camera: eye level, slightly from above (about 15 degrees), object centred, three-quarter view. Light: one soft key light from the top left, soft fill from the right, gentle rim light, soft blurred contact shadow directly under the object. Background: one flat solid colour fill edge to edge (the colour is given in the prompt), no gradient, no pattern, no vignette. Canvas: square 1254 x 1254 px. Margin: the object fills about 62 percent of the canvas, at least 12 percent empty space on every side. Never: no text, no letters, no numbers, no logos, no brand marks, no people, no faces, no real titles, no watermark, no extra objects.")

def gen(subject, out):
    p = AD + "\n" + "Subject: " + subject + " Background flat #ADE1F6."
    body = {"contents": [{"parts": [{"text": p}]}], "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "1:1"}}}
    r = urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent", json.dumps(body).encode(), {"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]})
    d = json.load(urllib.request.urlopen(r, timeout=240))
    for pt in d["candidates"][0]["content"]["parts"]:
        if "inlineData" in pt:
            open(out, "wb").write(base64.b64decode(pt["inlineData"]["data"])); return True
    print("no image", json.dumps(d)[:300]); return False

def retint(src, dst):
    im = np.asarray(Image.open(src).convert("RGB")).astype(np.float32)
    h, w, _ = im.shape
    border = np.concatenate([im[:6].reshape(-1, 3), im[-6:].reshape(-1, 3), im[:, :6].reshape(-1, 3), im[:, -6:].reshape(-1, 3)])
    B = np.median(border, axis=0); T = np.array(CARD, np.float32)
    dist = np.abs(im - B).max(axis=2)
    w1 = np.clip((40 - dist) / 32, 0, 1)[..., None]
    w2 = np.clip((16 - dist) / 4, 0, 1)[..., None]
    out = im + w1 * (T - B)
    out = out * (1 - w2) + T * w2
    Image.fromarray(np.clip(np.rint(out), 0, 255).astype(np.uint8)).save(dst)
    return B

CSS = """@font-face{font-family:GSF;font-weight:400;src:url(../fonts/gsf1.ttf)}
@font-face{font-family:GSF;font-weight:600;src:url(../fonts/gsf2.ttf)}
@font-face{font-family:GSF;font-weight:700;src:url(../fonts/gsf3.ttf)}
*{margin:0;box-sizing:border-box}
body{background:#ADE1F6;font-family:GSF,sans-serif;color:#001F28;position:relative;overflow:hidden}
.brand{position:absolute;left:72px;display:flex;align-items:center;gap:16px;font-weight:700;font-size:34px;color:#00677F}
.brand img{width:56px;height:56px;border-radius:14px}
.count{position:absolute;right:72px;font-weight:600;font-size:30px;color:#00677F;opacity:.85}
h1{z-index:2;position:absolute;left:72px;width:936px;line-height:1.02;font-weight:700;letter-spacing:-1.5px}
h1 span{color:#00677F}
.sub{z-index:2;position:absolute;left:72px;width:936px;line-height:1.3;font-weight:400}
.sub b{font-weight:700;color:#00677F}
.art{position:absolute;z-index:0}
.url{position:absolute;left:72px;background:#00677F;color:#fff;font-weight:600;font-size:32px;padding:18px 36px;border-radius:999px;z-index:2}
"""
def render(folder, name, h1, sub, art, art_top, art_size, h=1350, brand_top=64, h1_top=170, h1_size=92, sub_top=400,
           sub_size=32, counter=None, pill="tmplayer.org", pill_bottom=64, h1_html=None):
    d = os.path.join(HERE, folder)
    left = (1080 - art_size) // 2
    f = 80
    mask = (f"-webkit-mask-image:linear-gradient(to right,transparent,#000 {f}px,#000 calc({art_size}px - {f}px),transparent),"
            f"linear-gradient(to bottom,transparent,#000 {f}px,#000 calc({art_size}px - {f}px),transparent);-webkit-mask-composite:source-in;mask-composite:intersect")
    cnt = f'<div class="count" style="top:{brand_top + 8}px">{counter}</div>' if counter else ""
    html = f"""<!doctype html><meta charset="utf-8"><style>{CSS}
body{{width:1080px;height:{h}px}}
.brand{{top:{brand_top}px}} h1{{top:{h1_top}px;font-size:{h1_size}px}} .sub{{top:{sub_top}px;font-size:{sub_size}px}}
.art{{left:{left}px;top:{art_top}px;width:{art_size}px;height:{art_size}px;{mask}}} .url{{bottom:{pill_bottom}px}}
</style><div class="brand"><img src="../../../public/icon-512.png" alt="">TMPlayer</div>{cnt}
<h1>{h1}</h1><div class="sub">{sub}</div><img class="art" src="{art}" alt=""><div class="url">{pill}</div>"""
    open(os.path.join(d, name + ".html"), "w").write(html)
    out = os.path.join(d, name + ".png")
    prof = tempfile.mkdtemp()
    p = subprocess.Popen(["chromium-browser", "--headless=new", "--disable-gpu", "--no-sandbox", "--hide-scrollbars", f"--user-data-dir={prof}",
                          f"--window-size=1080,{h}", f"--screenshot={out}", "--virtual-time-budget=6000", "file://" + os.path.join(d, name + ".html")],
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    try: p.wait(timeout=90)
    except subprocess.TimeoutExpired:
        os.killpg(p.pid, 9)
    shutil.rmtree(prof, ignore_errors=True)
    return out

def seam(png, art_left, art_top, art_size):
    im = Image.open(png).convert("RGB"); mx = 0
    pts = []
    for t in (0.2, 0.5, 0.8):
        x = art_left + int(art_size * t); y = art_top + int(art_size * t)
        pts += [((x, art_top - 3), (x, art_top + 3)), ((x, art_top + art_size - 3), (x, art_top + art_size + 3)),
                ((art_left - 3, y), (art_left + 3, y)), ((art_left + art_size - 3, y), (art_left + art_size + 3, y))]
    for a, b in pts:
        pa, pb = im.getpixel(a), im.getpixel(b)
        mx = max(mx, max(abs(i - j) for i, j in zip(pa, pb)))
    return mx
