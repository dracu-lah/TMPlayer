# Variations of the user's pick (play + progress bar + knob, no screen), TMPlayer blue first.
# Usage: python3 build.py   (writes <variant>--<colourway>.svg and index.html next to this file)
import os
HERE = os.path.dirname(os.path.abspath(__file__))
# T tile, G glyph, A brand blue (site --primary), L light blue (site dark mode --primary), M unplayed bar.
COLOURS = {
 "ink":   dict(T="#161618", G="#FFFFFF", A="#1B64DA", L="#9DC4FF", M="#3A3A3C"),
 "blue":  dict(T="#1B64DA", G="#FFFFFF", A="#FFFFFF", L="#9DC4FF", M="#12489E"),
 "light": dict(T="#F2F2F6", G="#161618", A="#1B64DA", L="#9DC4FF", M="#D1D1D6"),
}
def play(cx, cy, s, c, r=.14, fill=True, w=0):
    pts = " ".join(f"{x:.1f},{y:.1f}" for x, y in [(cx - s*.42, cy - s/2), (cx - s*.42, cy + s/2), (cx + s*.58, cy)])
    if fill: return f'<polygon points="{pts}" fill="{c}" stroke="{c}" stroke-width="{s*r:.1f}" stroke-linejoin="round"/>'
    return f'<polygon points="{pts}" fill="none" stroke="{c}" stroke-width="{w}" stroke-linejoin="round"/>'
def line(x1, x2, y, c, h=18, extra=""):
    return f'<line x1="{x1}" y1="{y}" x2="{x2}" y2="{y}" stroke="{c}" stroke-width="{h}" stroke-linecap="round" {extra}/>'
def knob(x, y, c, r=26, ring=None, rw=10):
    return f'<circle cx="{x}" cy="{y}" r="{r}" fill="{c}"' + (f' stroke="{ring}" stroke-width="{rw}"' if ring else "") + "/>"
def base(T,G,A,L,M): return play(262,222,170,G) + line(156,356,352,M) + line(156,290,352,A) + knob(290,352,G)
def brackets(c):
    d = "M118,190 V150 Q118,128 140,128 H180 M332,128 H372 Q394,128 394,150 V190 M394,322 V362 Q394,384 372,384 H332 M180,384 H140 Q118,384 118,362 V322"
    return f'<path d="{d}" fill="none" stroke="{c}" stroke-width="14" stroke-linecap="round"/>'
def chapters(T,G,A,L,M):
    segs = [(156,198),(214,262),(278,318),(334,356)]
    out = "".join(line(a,b,352,M) for a,b in segs) + "".join(line(a,min(b,300),352,A) for a,b in segs if a < 300)
    return play(262,222,170,G) + out + knob(300,352,G)
V = {
 "base": ("Your pick, brand blue", base),
 "gap-knob": ("Knob cut free from the bar by a thin gap", lambda T,G,A,L,M: play(262,222,170,G) + line(156,356,352,M) + line(156,290,352,A) + knob(290,352,G,28,T,10)),
 "aligned": ("On one grid: the bar starts under the play's back and the knob sits under its tip", lambda T,G,A,L,M: play(236,220,170,G) + line(165,365,352,M) + line(165,335,352,A) + knob(335,352,G)),
 "buffer": ("A real player's bar: played, loaded, still to come", lambda T,G,A,L,M: play(262,222,170,G) + line(156,356,352,M) + line(156,326,352,L,18,'opacity="0.45"') + line(156,290,352,A) + knob(290,352,G)),
 "chapters": ("The bar split into chapters", chapters),
 "glow": ("Screen light without the screen: a soft blue glow behind the play", lambda T,G,A,L,M: f'<defs><radialGradient id="g"><stop offset="0" stop-color="{A if A!=G else L}" stop-opacity=".55"/><stop offset="1" stop-color="{A if A!=G else L}" stop-opacity="0"/></radialGradient></defs><circle cx="256" cy="226" r="190" fill="url(#g)"/>' + base(T,G,A,L,M)),
 "gradient": ("The played part fades from brand blue to light blue", lambda T,G,A,L,M: f'<defs><linearGradient id="b" x1="156" x2="290" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="{A}"/><stop offset="1" stop-color="{L}"/></linearGradient></defs>' + play(262,222,170,G) + line(156,356,352,M) + line(156,290,352,"url(#b)") + knob(290,352,G)),
 "echo": ("A blue play behind the white one, like fast forward", lambda T,G,A,L,M: play(226,222,170,L if A==G else A) + play(284,222,170,G) + line(156,356,352,M) + line(156,290,352,A if A!=G else L) + knob(290,352,G)),
 "brackets": ("Only the screen's four corners remain", lambda T,G,A,L,M: brackets(M) + play(262,222,150,G) + line(170,342,330,M,16) + line(170,286,330,A,16) + knob(286,330,G,22)),
 "outline-play": ("The play drawn as a thick outline", lambda T,G,A,L,M: play(262,222,150,G,fill=False,w=24) + line(156,356,352,M) + line(156,290,352,A) + knob(290,352,G)),
 "soft-play": ("A softer, rounder play", lambda T,G,A,L,M: play(262,224,150,G,r=.42) + line(156,356,352,M) + line(156,290,352,A) + knob(290,352,G)),
 "blue-knob": ("Grey bar, the knob alone carries the blue", lambda T,G,A,L,M: play(262,222,170,G) + line(156,356,352,M) + knob(290,352,A if A!=G else L,28)),
 "hollow-knob": ("A ring for a knob", lambda T,G,A,L,M: play(262,222,170,G) + line(156,356,352,M) + line(156,290,352,A) + knob(290,352,T,22,G,10)),
 "chrome": ("The tile's lower band is the player's control strip", lambda T,G,A,L,M: f'<path d="M0,300 H512 V398 Q512,512 398,512 H114 Q0,512 0,398 Z" fill="{M}" opacity=".55"/>' + play(262,182,150,G) + line(156,356,406,T if T!="#1B64DA" else "#0E3B85") .replace("406","356") + line(156,290,356,A) + knob(290,356,G)),
}
for k, (_, f) in V.items():
    for cn, c in COLOURS.items():
        open(os.path.join(HERE, f"{k}--{cn}.svg"), "w").write(
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512"><rect width="512" height="512" rx="114" fill="{c["T"]}"/>{f(**c)}</svg>')
fig = lambda src, cap, s=180: f'<figure><img src="{src}" alt="{cap}" width="{s}" height="{s}"><div class=tiny><img src="{src}" alt="" width="48" height="48"><img src="{src}" alt="" width="24" height="24"></div><figcaption>{cap}</figcaption></figure>'
rows = "".join(f'<section><h2>{i}. {t}</h2><div class=row>' + "".join(fig(f"{k}--{cn}.svg", cn) for cn in COLOURS) + "</div></section>" for i, (k, (t, _)) in enumerate(V.items(), 1))
open(os.path.join(HERE, "index.html"), "w").write(f'''<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>Icon variations</title>
<style>:root{{--bg:#fff;--fg:#111;--mut:#666}}@media (prefers-color-scheme:dark){{:root{{--bg:#111;--fg:#eee;--mut:#999}}}}
body{{background:var(--bg);color:var(--fg);font:15px system-ui;padding:24px 16px;max-width:1000px;margin:0 auto}}h1{{font-size:22px}}h2{{font-size:16px;margin:28px 0 8px}}p{{color:var(--mut)}}
.row{{display:flex;flex-wrap:wrap;gap:16px}}figure{{margin:0}}figure>img{{max-width:100%;height:auto;display:block}}.tiny{{display:flex;gap:10px;align-items:center;margin-top:6px}}figcaption{{font-size:12px;color:var(--mut)}}</style>
<h1>Your pick, 14 ways</h1><p>Your pick: the play button and progress bar with no screen. Each row tries a different idea. Columns: TMPlayer blue #1B64DA on a dark tile (first choice), a blue tile, a light tile. Small copies show 48 and 24 px.</p>
<div class=row>{fig("../cutdown/play-bar--stock-yellow.svg","your pick, yellow",120)}{fig("../minimal/current-logo.png","today's icon",120)}</div>{rows}''')
print("ok")
