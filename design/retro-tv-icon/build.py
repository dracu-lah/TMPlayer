#!/usr/bin/env python3
"""Single source for the retro TV icon. Run: python3 build.py

Shapes are defined once in PNG pixel units (1254 x 1254, the source art). From that list this
script writes retro-tv.svg, the three Android VectorDrawables (android/*.xml) and the browser
equivalents of each (svg/*.svg) and index.html, so XML and SVG can never drift apart.
Only M, L, Q, C, Z commands are used: they exist in both SVG and VectorDrawable path data.
"""
import math, os
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
S = 0.0534                 # source px -> 108dp viewport (art fits the 66dp safe circle)
CX, CY = 610.5, 627.5      # art centre in source px

def rrect(x0, y0, x1, y1, r):
    k = r * 0.5523
    return [("M", x0+r, y0), ("L", x1-r, y0), ("C", x1-r+k, y0, x1, y0+r-k, x1, y0+r), ("L", x1, y1-r),
            ("C", x1, y1-r+k, x1-r+k, y1, x1-r, y1), ("L", x0+r, y1), ("C", x0+r-k, y1, x0, y1-r+k, x0, y1-r),
            ("L", x0, y0+r), ("C", x0, y0+r-k, x0+r-k, y0, x0+r, y0), ("Z",)]

def foot(x0, x1, ytop, ybot, r):
    k = r * 0.5523
    return [("M", x0, ytop), ("L", x1, ytop), ("L", x1, ybot-r), ("C", x1, ybot-r+k, x1-r+k, ybot, x1-r, ybot),
            ("L", x0+r, ybot), ("C", x0+r-k, ybot, x0, ybot-r+k, x0, ybot-r), ("Z",)]

def rtri(pts, r):
    """Triangle with soft corners (quadratic corner rounding)."""
    out = []
    n = len(pts)
    for i in range(n):
        p0, p1, p2 = pts[i-1], pts[i], pts[(i+1) % n]
        def toward(a, b, d):
            l = math.hypot(b[0]-a[0], b[1]-a[1]); return (a[0]+(b[0]-a[0])*d/l, a[1]+(b[1]-a[1])*d/l)
        a = toward(p1, p0, r); b = toward(p1, p2, r)
        out.append(("M" if i == 0 else "L", *a)); out.append(("Q", *p1, *b))
    out.append(("Z",)); return out

SHAPES = dict(
    back=rrect(215, 193, 1079, 1002, 250),
    front=rrect(142, 200, 1010, 1012, 270),
    whole=rrect(142, 193, 1079, 1012, 260),
    footL=foot(303, 418, 985, 1062, 42),
    footR=foot(788, 905, 985, 1062, 42),
    screen=rrect(228, 313, 920, 912, 175),
    tri=rtri([(458, 452), (738, 617), (458, 782)], 52),
    gloss=rtri([(478, 498), (498, 478), (520, 486)], 9),
)

def tx(cmds, vd=True):
    out = []
    for c in cmds:
        if vd and c[0] != "Z":
            v = list(c[1:]); w = []
            for i in range(0, len(v), 2):
                w += [54 + (v[i]-CX)*S, 54 + (v[i+1]-CY)*S]
            c = (c[0], *w)
        out.append(c)
    return out

def d(cmds, vd=True):
    f = lambda n: f"{n:.2f}".rstrip("0").rstrip(".")
    return " ".join(c[0] + ",".join(f(n) for n in c[1:]) if c[0] != "Z" else "Z" for c in tx(cmds, vd))

# colours
CREAM = ("#FBF6EC", "#E4D9C7"); BACK = ("#E9E0D0", "#C9BCA6"); FEET = "#CFC3AF"
SCR = ("#1B222B", "#0B1017"); BLUE = ("#8AD6F3", "#62B9E2"); BG = "#ADE1F6"; BG_DARK = "#1E1E28"

def grad_svg(i, c, x1, y1, x2, y2):
    return f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}"><stop offset="0" stop-color="{c[0]}"/><stop offset="1" stop-color="{c[1]}"/></linearGradient>'

def grad_vd(c, x1, y1, x2, y2, vd=True):
    X = lambda x: 54 + (x-CX)*S; Y = lambda y: 54 + (y-CY)*S
    return (f'        <aapt:attr name="android:fillColor">\n            <gradient android:type="linear" android:startX="{X(x1):.2f}" '
            f'android:startY="{Y(y1):.2f}" android:endX="{X(x2):.2f}" android:endY="{Y(y2):.2f}">\n'
            f'                <item android:offset="0" android:color="{c[0]}" />\n                <item android:offset="1" android:color="{c[1]}" />\n'
            f'            </gradient>\n        </aapt:attr>\n')

# (name, shape, fill) ; fill is a colour or a gradient key
LAYERS = [("back", "back", "gBack"), ("footL", "footL", FEET), ("footR", "footR", FEET), ("front", "front", "gBody"),
          ("screen", "screen", "gScr"), ("tri", "tri", "gTri"), ("gloss", "gloss", "#D9F3FD")]
GR = dict(gBack=(BACK, 700, 193, 700, 1002), gBody=(CREAM, 500, 200, 600, 1012), gScr=(SCR, 300, 313, 700, 912), gTri=(BLUE, 458, 452, 700, 782))

def write(p, s):
    with open(os.path.join(HERE, p), "w") as f: f.write(s)

# 1. retro-tv.svg (source px units, same canvas as the PNG)
def svg_body(vd):
    defs = "".join(grad_svg(k, v[0], *[(54+(c-(CX if i % 2 == 0 else CY))*S) if vd else c for i, c in enumerate(v[1:])]) for k, v in GR.items())
    paths = "".join(f'  <path fill="{"url(#"+f+")" if f in GR else f}" d="{d(SHAPES[s], vd)}"/>\n' for _, s, f in LAYERS)
    return defs, paths
defs, paths = svg_body(False)
write("retro-tv.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1254 1254" width="1254" height="1254">\n<title>TMPlayer retro TV</title>\n<defs>{defs}</defs>\n{paths}</svg>\n')
write("svg/retro-tv-tight.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="132 149.5 957 957" width="957" height="957">\n<defs>{defs}</defs>\n{paths}</svg>\n')

# 2. foreground (108 viewport) as SVG and VectorDrawable
defs, paths = svg_body(True)
write("svg/ic_launcher_foreground.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108">\n<defs>{defs}</defs>\n{paths}</svg>\n')
write("svg/ic_launcher_background.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108"><rect width="108" height="108" fill="{BG}"/></svg>\n')
write("svg/ic_launcher_background_charcoal.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108"><rect width="108" height="108" fill="{BG_DARK}"/></svg>\n')

vd = ('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:aapt="http://schemas.android.com/aapt"\n'
      '    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
      '    <!--\n      The retro TV, kept inside the 66dp safe circle (art is about 50 units wide, centred). Generated by\n'
      '      design/retro-tv-icon/build.py from the same shapes as retro-tv.svg: do not hand edit.\n    -->\n')
for _, s, f in LAYERS:
    if f in GR:
        v = GR[f]
        vd += f'    <path android:pathData="{d(SHAPES[s])}">\n' + grad_vd(v[0], *v[1:]) + '    </path>\n'
    else:
        vd += f'    <path\n        android:fillColor="{f}"\n        android:pathData="{d(SHAPES[s])}" />\n'
vd += '</vector>\n'
write("android/ic_launcher_foreground.xml", vd)

write("android/ic_launcher_background.xml", f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Light blue read from the Instagram posts (site/design/social/post-01/post.html, body background). -->
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <solid android:color="{BG}" />
</shape>
''')

# 3. monochrome: one silhouette, screen is a hole, play triangle is an island inside it
body_mono = SHAPES["whole"] + SHAPES["screen"]
mono = [("whole+screen hole", body_mono, 'evenOdd'), ("footL", SHAPES["footL"], None), ("footR", SHAPES["footR"], None), ("play", SHAPES["tri"], None)]
mx = ('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n'
      '    android:viewportWidth="108"\n    android:viewportHeight="108">\n    <!--\n      Themed icon silhouette: one fill, the screen is a hole in the body so it survives single-colour tinting,\n'
      '      and the play triangle stands as a solid island in that hole. Same geometry as ic_launcher_foreground.\n      Generated by design/retro-tv-icon/build.py.\n    -->\n')
ms = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108">\n'
for n, c, ft in mono:
    mx += f'    <path\n        android:fillColor="#FFFFFF"\n' + (f'        android:fillType="{ft}"\n' if ft else '') + f'        android:pathData="{d(c)}" />\n'
    ms += f'  <path fill="currentColor"{" fill-rule=\"evenodd\"" if ft else ""} d="{d(c)}"/>\n'
mx += '</vector>\n'; ms += '</svg>\n'
write("android/ic_launcher_monochrome.xml", mx); write("svg/ic_launcher_monochrome.svg", ms)

# 4. PNG-layer foreground: the clean bitmap placed with the same transform, 6 px per unit
clean = Image.open(os.path.join(HERE, "retro-tv-clean.png"))
U = 6; w = round(1254*S*U)
layer = Image.new("RGBA", (108*U, 108*U), (0, 0, 0, 0))
layer.alpha_composite(clean.resize((w, w), Image.LANCZOS), (round((54-CX*S)*U), round((54-CY*S)*U)))
layer.save(os.path.join(HERE, "svg/ic_launcher_foreground_png.png"), optimize=True)

# 5. current app icon as SVG (paths copied from app/src/main/res/drawable)
cur_fg = '''<path fill="#3A3A46" d="M36,33 H72 A5,5 0 0 1 77,38 V60 A5,5 0 0 1 72,65 H36 A5,5 0 0 1 31,60 V38 A5,5 0 0 1 36,33 Z"/><path fill="#0E0E12" d="M36,34.5 H72 A3.5,3.5 0 0 1 75.5,38 V60 A3.5,3.5 0 0 1 72,63.5 H36 A3.5,3.5 0 0 1 32.5,60 V38 A3.5,3.5 0 0 1 36,34.5 Z"/><path fill="#EDEDF2" d="M48,40.5 L65,49 L48,57.5 Z"/><path fill="#2AABEE" d="M36.5,70 H55.5 A2.5,2.5 0 0 1 55.5,75 H36.5 A2.5,2.5 0 0 1 36.5,70 Z"/><path fill="#3A3A46" d="M66.5,70 H71.5 A2.5,2.5 0 0 1 71.5,75 H66.5 A2.5,2.5 0 0 1 66.5,70 Z"/><circle cx="62" cy="72.5" r="5.5" fill="#EDEDF2"/>'''
cur_mono = '''<path fill="currentColor" d="M31,33 H77 V37.5 H31 Z M31,60.5 H77 V65 H31 Z M31,33 H35.5 V65 H31 Z M72.5,33 H77 V65 H72.5 Z"/><path fill="currentColor" d="M48,41 L64,49 L48,57 Z"/><path fill="currentColor" d="M36.5,70 H55.5 A2.5,2.5 0 0 1 55.5,75 H36.5 A2.5,2.5 0 0 1 36.5,70 Z"/><path fill="currentColor" d="M66.5,70 H71.5 A2.5,2.5 0 0 1 71.5,75 H66.5 A2.5,2.5 0 0 1 66.5,70 Z"/><circle cx="62" cy="72.5" r="5.5" fill="currentColor"/>'''
write("svg/current_foreground.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108">{cur_fg}</svg>\n')

# 6. index.html
def sq(n=48):  # superellipse path in 0..100
    pts = [(50+50*math.copysign(abs(math.cos(t))**(2/4), math.cos(t)), 50+50*math.copysign(abs(math.sin(t))**(2/4), math.sin(t))) for t in [i*2*math.pi/96 for i in range(96)]]
    return "M" + " L".join(f"{x:.2f},{y:.2f}" for x, y in pts) + "Z"
SQ = sq()
masks = {"circle": "border-radius:50%", "squircle": "clip-path:url(#sq)", "rounded square": "border-radius:24%", "teardrop": "border-radius:50% 50% 50% 8%"}
def tile(fg, bg, n, m, cur=False):
    off = -n*18/72; big = n*108/72
    return (f'<div class="tile" style="width:{n}px;height:{n}px;{masks[m]}"><img src="svg/{bg}" style="width:{big}px;height:{big}px;left:{off}px;top:{off}px">'
            f'<img src="svg/{fg}" style="width:{big}px;height:{big}px;left:{off}px;top:{off}px"></div>')
def mono_tile(color, bgc, n, svg, shape="circle"):
    return f'<div class="tile" style="width:{n}px;height:{n}px;border-radius:50%;background:{bgc};color:{color}"><div style="position:absolute;inset:{-n*18/72}px">{svg}</div></div>'
def inl(svg): return svg.replace(' width="108" height="108"', ' style="width:100%;height:100%;display:block"')
mono_new_i = inl(ms)
mono_cur_i = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" style="width:100%;height:100%;display:block">{cur_mono}</svg>'

rows = ""
for label, fg, bg in [("New vector on light blue #ADE1F6 (main)", "ic_launcher_foreground.svg", "ic_launcher_background.svg"), ("New PNG layer on light blue", "ic_launcher_foreground_png.png", "ic_launcher_background.svg"),
                      ("New vector on charcoal (comparison)", "ic_launcher_foreground.svg", "ic_launcher_background_charcoal.svg"), ("Current app icon (comparison)", "current_foreground.svg", "ic_launcher_background_charcoal.svg")]:
    rows += f'<h3>{label}</h3>'
    for n in (48, 72, 192):
        rows += '<div class="row">' + "".join(f'<figure>{tile(fg, bg, n, m)}<figcaption>{m} {n}</figcaption></figure>' for m in masks) + '</div>'

def home(name, wall, tile_bg, ink, label):
    apps = "".join(f'<div class="app"><div class="tile" style="width:56px;height:56px;border-radius:50%;background:{tile_bg}"></div><span>app</span></div>' for _ in range(3))
    return (f'<div class="phone" style="background:{wall};color:{ink}"><b>{name}</b><div class="apps">{apps}'
            f'<div class="app">{mono_tile(ink, tile_bg, 56, mono_cur_i)}<span>current</span></div>'
            f'<div class="app">{mono_tile(ink, tile_bg, 56, mono_new_i)}<span>new</span></div></div></div>')
themed = home("Light", "linear-gradient(160deg,#EAF1FF,#D5E3FF)", "#C3D6FA", "#14325F", "") + home("Dark", "linear-gradient(160deg,#10151F,#1B2740)", "#32415E", "#D2E2FF", "")

def banner(fg, focus=False, label="TMPlayer", bg="ic_launcher_background.svg"):
    return (f'<div class="banner{" focus" if focus else ""}"><div class="tile" style="width:72px;height:72px;border-radius:16px;flex:none"><img src="svg/{bg}" style="width:108px;height:108px;left:-18px;top:-18px">'
            f'<img src="svg/{fg}" style="width:108px;height:108px;left:-18px;top:-18px"></div><span>{label}</span></div>')
tvrow = '<div class="tvrow"><div class="ghost">Other</div>' + banner("current_foreground.svg", False, "Current", "ic_launcher_background_charcoal.svg") + banner("ic_launcher_foreground.svg", True, "New vector") + banner("ic_launcher_foreground_png.png", False, "New PNG") + '<div class="ghost">Other</div></div>'

def header(dark):
    bgc, ink = ("#0b0c0e", "#e6e8ec") if dark else ("#ffffff", "#101216")
    def one(img, t): return f'<div class="hd" style="background:{bgc};color:{ink}"><img src="{img}" style="width:32px;height:32px;border-radius:8px"><b>TMPlayer</b><span>Features</span><span>Download</span><i>{t}</i></div>'
    return one("../../site/public/logo.svg", "current") + one("svg/header-logo.svg", "new")
# header logo: tile + new foreground paths
_, pp = svg_body(True)
write("svg/header-logo.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108">\n<defs>{defs}</defs>\n<rect width="108" height="108" rx="24" fill="{BG}"/>\n<g transform="translate(-13.5 -13.5) scale(1.25)">\n{pp}</g></svg>\n')
tab = lambda img, s: f'<div class="tab"><img src="{img}" style="width:{s}px;height:{s}px"><span>TMPlayer</span></div>'
tabs = "".join(f'<div class="tabbar" style="background:{b}">{tab("../../site/public/favicon.svg", s)}{tab("svg/header-logo.svg", s)}{tab("svg/retro-tv-tight.svg", s)}<em>current / new tile / new bare</em></div>' for s, b in [(16, "#dfe3ea"), (32, "#dfe3ea"), (16, "#202124"), (32, "#202124")])

html = f'''<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Retro TV icon preview</title>
<style>
@font-face{{font-family:Poppins;src:url(../../site/public/fonts/poppins-600.woff2);font-weight:600}}
body{{margin:0;padding:24px;background:#f2f3f6;color:#15171c;font:14px system-ui,sans-serif}}
h1{{font-size:22px;margin:0 0 4px}}h2{{font-size:17px;margin:28px 0 8px;border-bottom:1px solid #ccd;padding-bottom:4px}}h3{{font-size:13px;margin:14px 0 4px;color:#556}}
.row{{display:flex;gap:28px;align-items:flex-end;margin:6px 0}}figure{{margin:0;text-align:center}}figcaption{{font-size:11px;color:#667;margin-top:4px}}
.tile{{position:relative;overflow:hidden;background:#ADE1F6}}.tile img{{position:absolute;display:block}}
.big{{display:flex;gap:32px;flex-wrap:wrap}}.cols{{display:flex;gap:24px;flex-wrap:wrap}}
.phone{{width:330px;padding:16px;border-radius:24px}}.phone .apps{{display:flex;gap:14px;margin-top:12px}}.app{{display:flex;flex-direction:column;align-items:center;gap:4px;font-size:11px}}
.tvrow{{display:flex;gap:18px;align-items:center;background:#111;padding:24px;border-radius:12px}}
.banner{{width:320px;height:180px;background:#2b2d3a;border-radius:8px;display:flex;align-items:center;gap:16px;padding:0 24px;box-sizing:border-box;color:#fff;font:600 22px Poppins,system-ui;flex:none}}
.banner.focus{{outline:4px solid #fff;transform:scale(1.04)}}.ghost{{width:120px;height:180px;background:#232532;border-radius:8px;color:#778;display:grid;place-items:center;flex:none}}
.tabbar{{display:flex;gap:6px;align-items:center;padding:8px;border-radius:8px 8px 0 0;margin:4px 0;font-size:12px}}.tab{{display:flex;gap:6px;align-items:center;background:#fff6;padding:6px 10px;border-radius:8px;color:#222}}
.tabbar[style*="#202124"] .tab{{color:#eee;background:#fff2}}.tabbar em{{font-size:11px;color:#778;margin-left:8px}}
.hd{{display:flex;gap:16px;align-items:center;padding:12px 20px;font:500 14px Poppins,system-ui;border:1px solid #8884;margin:6px 0;max-width:720px}}.hd b{{font-weight:600;font-size:17px}}.hd i{{margin-left:auto;font-size:11px;opacity:.6}}
.bg{{display:flex;gap:24px;align-items:center;background:#e8e0d0;padding:16px;border-radius:8px}}
</style></head><body>
<svg width="0" height="0" style="position:absolute"><clipPath id="sq" clipPathUnits="objectBoundingBox" transform="scale(0.01)"><path d="{SQ}"/></clipPath></svg>
<h1>Retro TV icon</h1><p>Adaptive layers are 108dp, the mask shows the middle 72dp. Main background is the light blue #ADE1F6 from the Instagram posts; charcoal #1E1E28 (current) is kept as comparison.</p>
<h2>Source art</h2><div class="bg"><figure><img src="retro-tv-raw.png" width="200"><figcaption>original (halo)</figcaption></figure><figure><img src="retro-tv-clean.png" width="200"><figcaption>clean PNG</figcaption></figure><figure><img src="retro-tv.svg" width="200"><figcaption>SVG redraw</figcaption></figure></div>
<h2>Adaptive icon in launcher masks</h2>{rows}
<h2>Themed (monochrome) icon, Material You</h2><div class="cols">{themed}</div>
<h2>Android TV launcher row (320x180 banners)</h2>{tvrow}
<h2>Site favicon in a browser tab (16 and 32 px)</h2>{tabs}
<h2>Site header, light and dark</h2>{header(False)}{header(True)}
</body></html>'''
write("index.html", html)
print("ok")
