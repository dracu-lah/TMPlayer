"""Reads each logo as the app would: today's box (alpha over 8) and the proposed solid ink box with an optical start edge."""
import sys, json, pathlib, numpy as np
from PIL import Image
d = pathlib.Path(sys.argv[1]); out = {}
GROUND = .0044
for f in sorted(d.glob('*.png')):
    im = Image.open(f).convert('RGBA'); al = np.asarray(im)[..., 3]
    ys, xs = np.where(al > 0); im = im.crop((int(xs.min()), int(ys.min()), int(xs.max())+1, int(ys.max())+1)); im.save(f)
    a = np.asarray(im).astype(float); al = a[..., 3]
    def box(m):
        ys, xs = np.where(m); return [int(xs.min()), int(ys.min()), int(xs.max()+1-xs.min()), int(ys.max()+1-ys.min())]
    old = box(al > 8); solid = al > 127; ink = box(solid)
    x, y, w, h = ink; cols = solid[y:y+h, x:x+w].sum(0) / h
    left = int(np.argmax(cols >= .06)); right = int(np.argmax(cols[::-1] >= .06))
    c = a[..., :3][solid] / 255; lin = np.where(c <= .04045, c/12.92, ((c+.055)/1.055)**2.4); lum = lin @ [.2126, .7152, .0722]
    out[f.stem] = dict(w=im.width, h=im.height, old=old, ink=ink, optL=left, optR=right, mean=round(float(lum.mean()), 3), sunk=round(float(((lum+.05)/(GROUND+.05) < 3).mean()), 2))
(d/'logos.js').write_text('window.LOGOS=' + json.dumps(out) + '\n'); print(json.dumps(out))
