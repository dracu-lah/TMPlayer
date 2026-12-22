"""Contrast behind the words, and where each part's ink really starts and ends, read from the pixels at 1920 x 1080."""
import subprocess, sys, pathlib, json, numpy as np
from PIL import Image
here = pathlib.Path(__file__).resolve().parent; T = pathlib.Path(sys.argv[1]); stance = sys.argv[2] if len(sys.argv) > 2 else 'ambient'
L = lambda c: (lambda v: v @ [.2126, .7152, .0722])(np.where(c/255 <= .04045, c/255/12.92, ((c/255+.055)/1.055)**2.4))
hexl = lambda h: float(L(np.array([int(h[i:i+2], 16) for i in (0, 2, 4)], float)))
def shot(p, o):
    f = T/f'm_{stance}_{p}_{o}.png'; subprocess.run([here/'shot.sh', f'file://{here.parent}/shot.html?list={stance}.{p}.{o}', f]); return np.asarray(Image.open(f).convert('RGB')).astype(float)
C = dict(name='f2f4f5', facts='f2f4f5', desc='d3d8db', tab='aeb5bb') if stance != 'today' else dict(name='f2f4f5', facts='f2f4f5', desc='aeb5bb', tab='aeb5bb')
print('page       facts+name  desc  tabs | start ink dp: name facts desc play | dots end dp')
for p in sys.argv[3].split(','):
    a, b = shot(p, 'q'), shot(p, 'x'); rtl = p == 'ar'
    d = np.abs(a - b).max(2) > 60; l = L(b)
    def band(y0, y1, x0=0, x1=960): return (slice(int(y0*2), int(y1*2)), slice(int(x0*2), int(x1*2)))
    def con(k, y0, y1, x0, x1):
        m = d[band(y0, y1, x0, x1)]; v = l[band(y0, y1, x0, x1)]
        if not m.any(): return 99.
        cols = np.where(m.any(0))[0]; return (hexl(C[k])+.05) / (np.percentile(v[:, cols.min():cols.max()+1], 99.5)+.05)
    side = (460, 960) if rtl else (0, 600)
    rows = np.where(d[band(84, 290, *side)].any(1))[0]; runs = np.split(rows, np.where(np.diff(rows) > 9)[0]+1) if len(rows) else []
    runs = [(84+r[0]/2, 84+r[-1]/2) for r in runs]
    def edge(y0, y1, x0=0, x1=960):
        m = np.where(d[band(y0, y1, x0, x1)].sum(0) > 1)[0]; return (x0+m.max()/2+.5 if rtl else x0+m.min()/2) if len(m) else float('nan')
    btn = edge(300, 345); e = np.where(d[band(316, 328, 0 if rtl else 700, 200 if rtl else 960)].any(0))[0]
    end = (e.min()/2 if rtl else 700+e.max()/2+.5) if len(e) else float('nan')
    dt = con('desc', 236, 286, *side); print(f"{p:9} {con('facts',92,238,*side):6.1f} {dt:5.1f} {con('tab',38,64,120,570) if not rtl else con('tab',38,64,390,840):5.1f} | {' '.join(f'{edge(*r,*side):.1f}@{r[0]:.0f}-{r[1]:.0f}' for r in runs)} play {btn:.1f} | {end:.1f}")
