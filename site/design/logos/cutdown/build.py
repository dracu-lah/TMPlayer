# Today's TMPlayer icon (screen, play, progress bar, knob) cut down to fewer parts, in 4 colourways.
# Usage: python3 build.py   (writes <variant>--<colourway>.svg and index.html next to this file)
import os
HERE = os.path.dirname(os.path.abspath(__file__))
# T tile, G glyph, A accent, M muted bar. brand = the launcher's ink and the site's blue; the rest are 2026 shades.
COLOURS = {
 "ink-blue":   dict(T="#1E1F2A", G="#F2F2F6", A="#1B64DA", M="#3A3A46"),
 "blue-white": dict(T="#1B64DA", G="#FFFFFF", A="#D9E6FF", M="#4A84E2"),
 "plum-persimmon": dict(T="#3B1E36", G="#F0EEE9", A="#E8613C", M="#5A3552"),
 "cloud-jade": dict(T="#F0EEE9", G="#1E1F2A", A="#00A36C", M="#D6D3CB"),
}
def play(cx, cy, s, c):
    pts = [(cx - s*.42, cy - s/2), (cx - s*.42, cy + s/2), (cx + s*.58, cy)]
    p = " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)
    return f'<polygon points="{p}" fill="{c}" stroke="{c}" stroke-width="{s*.14:.1f}" stroke-linejoin="round"/>'
def bar(x1, x2, xk, y, h, A, M):
    return (f'<line x1="{x1}" y1="{y}" x2="{x2}" y2="{y}" stroke="{M}" stroke-width="{h}" stroke-linecap="round"/>'
            f'<line x1="{x1}" y1="{y}" x2="{xk}" y2="{y}" stroke="{A}" stroke-width="{h}" stroke-linecap="round"/>')
V = {
 "play-bar": ("No screen", lambda T,G,A,M: play(262,222,170,G) + bar(156,356,290,352,18,A,M) + f'<circle cx="290" cy="352" r="26" fill="{G}"/>'),
 "screen-play": ("No bar", lambda T,G,A,M: f'<rect x="136" y="166" width="240" height="180" rx="30" fill="none" stroke="{G}" stroke-width="22"/>' + play(262,256,96,A)),
 "screen-solid": ("No bar, play cut out", lambda T,G,A,M: f'<rect x="120" y="160" width="272" height="192" rx="40" fill="{G}"/>' + play(262,256,104,T)),
 "screen-knob": ("Knob on the screen's edge", lambda T,G,A,M: f'<rect x="120" y="150" width="272" height="192" rx="40" fill="{G}"/>' + play(262,246,100,T) + f'<circle cx="300" cy="342" r="30" fill="{A}" stroke="{T}" stroke-width="12"/>'),
 "frame-edge": ("Screen's bottom edge is the bar", lambda T,G,A,M: f'<rect x="126" y="156" width="260" height="190" rx="30" fill="none" stroke="{G}" stroke-width="22"/>' + f'<line x1="156" y1="346" x2="282" y2="346" stroke="{A}" stroke-width="22" stroke-linecap="round"/>' + f'<circle cx="282" cy="346" r="30" fill="{G}"/>' + play(262,248,96,G)),
 "knob-play": ("Knob is the play", lambda T,G,A,M: bar(96,416,256,256,20,A,M) + f'<circle cx="256" cy="256" r="96" fill="{G}"/>' + play(264,256,82,T)),
 "play-dot": ("Play and knob only", lambda T,G,A,M: play(262,226,190,G) + f'<circle cx="256" cy="382" r="24" fill="{A}"/>'),
 "play-progress": ("Play and played part only", lambda T,G,A,M: play(262,226,190,G) + f'<line x1="166" y1="378" x2="310" y2="378" stroke="{A}" stroke-width="22" stroke-linecap="round"/>'),
 "play-only": ("Play only", lambda T,G,A,M: play(268,256,230,G)),
}
for k, (_, f) in V.items():
    for cn, c in COLOURS.items():
        svg = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">'
               f'<rect width="512" height="512" rx="114" fill="{c["T"]}"/>{f(**c)}</svg>')
        open(os.path.join(HERE, f"{k}--{cn}.svg"), "w").write(svg)
# The user's pick (2026-12-10): play-bar on a near black tile, the bar in each iOS system colour (dark mode values).
STOCK = {"yellow": "#FFD60A", "orange": "#FF9F0A", "red": "#FF453A", "pink": "#FF375F", "purple": "#BF5AF2", "indigo": "#5E5CE6",
 "blue": "#0A84FF", "cyan": "#64D2FF", "teal": "#40C8E0", "mint": "#63E6E2", "green": "#30D158", "brown": "#AC8E68"}
for sn, a in STOCK.items():
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">'
           f'<rect width="512" height="512" rx="114" fill="#161618"/>{V["play-bar"][1](T="#161618", G="#FFFFFF", A=a, M="#3A3A3C")}</svg>')
    open(os.path.join(HERE, f"play-bar--stock-{sn}.svg"), "w").write(svg)
stock = ('<section><h2>Your pick: no screen, iOS system colours on the bar</h2><div class=row>' + "".join(
    f'<figure><img src="play-bar--stock-{sn}.svg" alt="play-bar {sn}" width="160" height="160"><div class=tiny><img src="play-bar--stock-{sn}.svg" alt="" width="48" height="48"><img src="play-bar--stock-{sn}.svg" alt="" width="24" height="24"></div><figcaption>{sn} {a}</figcaption></figure>'
    for sn, a in STOCK.items()) + "</div></section>")
rows = stock + "".join(f'<section><h2>{t}</h2><div class=row>' + "".join(
    f'<figure><img src="{k}--{cn}.svg" alt="{k} {cn}" width="200" height="200"><div class=tiny><img src="{k}--{cn}.svg" alt="" width="48" height="48"><img src="{k}--{cn}.svg" alt="" width="24" height="24"></div><figcaption>{cn}</figcaption></figure>'
    for cn in COLOURS) + "</div></section>" for k, (t, _) in V.items())
open(os.path.join(HERE, "index.html"), "w").write(f'''<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>Cut down icons</title>
<style>:root{{--bg:#fff;--fg:#111;--mut:#666}}@media (prefers-color-scheme:dark){{:root{{--bg:#111;--fg:#eee;--mut:#999}}}}
body{{background:var(--bg);color:var(--fg);font:15px system-ui;padding:24px 16px;max-width:1100px;margin:0 auto}}h1{{font-size:22px}}h2{{font-size:16px;margin:28px 0 8px}}p{{color:var(--mut)}}
.row{{display:flex;flex-wrap:wrap;gap:16px}}figure{{margin:0}}figure>img{{max-width:100%;height:auto;display:block}}.tiny{{display:flex;gap:10px;align-items:center;margin-top:6px}}figcaption{{font-size:12px;color:var(--mut)}}</style>
<h1>Today's icon, cut down</h1><p>Today's icon has a screen, a play button, a progress bar and a knob. Each row drops different parts. Columns: brand ink and blue, brand blue, Plum Noir and Persimmon (2026), Cloud Dancer and Jade (2026). Small copies show 48 and 24 px.</p>
<figure><img src="../minimal/current-logo.png" alt="Today's icon" width="120" height="120"><figcaption>today</figcaption></figure>{rows}''')
print("ok")
