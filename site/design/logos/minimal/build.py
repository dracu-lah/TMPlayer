# The existing TMPlayer mark (screen, play, scrubber bar) stripped down, in 3 shapes x 6 colours.
# Usage: python3 build.py   (writes the SVGs and index.html next to this file)
import os
HERE = os.path.dirname(os.path.abspath(__file__))
PAL = {  # bg top, bg bottom, main shape, accent, track opacity
 "midnight-coral": ("#1B1F3B", "#0B0E1F", "#F8FAFC", "#FF6B6B", .28),
 "violet-butter": ("#8B5CF6", "#5B21B6", "#FFFFFF", "#FDE68A", .35),
 "sunset": ("#FB923C", "#F43F5E", "#FFFFFF", "#2A1035", .35),
 "deep-teal": ("#14B8A6", "#0F766E", "#FFFFFF", "#FDE047", .35),
 "ink-lemon": ("#18181B", "#09090B", "#FAFAFA", "#FACC15", .28),
 "cream-tomato": ("#FBF6EE", "#F1E8DA", "#1C1917", "#E8553A", .22),
}
def tile(k, body):
    b1, b2, *_ = PAL[k]
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="108" height="108">'
            f'<defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{b1}"/>'
            f'<stop offset="1" stop-color="{b2}"/></linearGradient></defs>'
            f'<rect width="108" height="108" fill="url(#g)"/><g transform="translate(54 53.5) scale(1.3) translate(-54 -53.5)">{body}</g></svg>')
def bar(fg, ac, op, y=72):  # the scrubber from today's logo: a track, a played part, a knob
    return (f'<rect x="31" y="{y}" width="46" height="5" rx="2.5" fill="{fg}" opacity="{op}"/>'
            f'<rect x="31" y="{y}" width="25" height="5" rx="2.5" fill="{ac}"/>'
            f'<circle cx="57" cy="{y+2.5}" r="5" fill="{fg}"/>')
SHAPES = {
 # Today's mark minus the bezel layers: one solid screen, a bigger play, the scrubber.
 "screen": lambda fg, ac, op: f'<rect x="29" y="30" width="50" height="34" rx="8" fill="{fg}"/>'
     f'<path d="M49 39.5 Q47 38.3 47 40.6 V53.4 Q47 55.7 49 54.5 L59.5 48.4 Q61.3 47 59.5 45.6 Z" fill="{{PLAY}}"/>' + bar(fg, ac, op),
 # Only the play and the scrubber: the screen is the tile itself.
 "play-bar": lambda fg, ac, op: f'<path d="M45 33.5 Q41.5 31.5 41.5 35.5 V58.5 Q41.5 62.5 45 60.5 L65 49.3 Q68.3 47 65 44.7 Z" fill="{fg}"/>' + bar(fg, ac, op, 70),
 # A line drawing: the screen as an outline, the play in the accent, the scrubber under it.
 "outline": lambda fg, ac, op: f'<rect x="31" y="32" width="46" height="31" rx="7" fill="none" stroke="{fg}" stroke-width="4.5"/>'
     f'<path d="M50 41 Q48.5 40.1 48.5 41.9 V52.1 Q48.5 53.9 50 53 L58.3 48.3 Q59.7 47.5 58.3 46.7 Z" fill="{ac}"/>' + bar(fg, ac, op),
}
cells = []
for s, f in SHAPES.items():
    for k, (b1, b2, fg, ac, op) in PAL.items():
        name = f"{s}--{k}.svg"
        open(os.path.join(HERE, name), "w").write(tile(k, f(fg, ac, op).replace('{PLAY}', b2)))
        cells.append((s, k, name))
def card(s, k, n):
    return (f'<figure class="card"><div class="row"><img class="sq" src="{n}" width="160" height="160" alt="{s} {k}">'
            f'<img class="ci" src="{n}" width="96" height="96" alt=""><div class="sm"><img class="sq" src="{n}" width="48" height="48" alt="">'
            f'<img class="sq" src="{n}" width="24" height="24" alt=""><img class="sq gray" src="{n}" width="48" height="48" alt=""></div></div>'
            f'<figcaption>{s} / {k}</figcaption></figure>')
AI = {"screen": "screen", "play-bar": "play", "outline": "outline"}  # Gemini tries from gen.py, per section
def aicard(n): return (f'<figure class="card"><div class="row"><img class="sq" src="{n}" width="160" height="160" alt="Gemini {n}">'
    f'<div class="sm"><img src="{n}" width="48" height="48" alt=""><img src="{n}" width="24" height="24" alt=""><img class="gray" src="{n}" width="48" height="48" alt=""></div></div>'
    f'<figcaption>Gemini: {n}</figcaption></figure>')
rows = "".join(f'<h2>{s}</h2><div class="grid">' + "".join(card(*c) for c in cells if c[0] == s) + "</div>"
    + f'<h3>{s}: Gemini tries</h3><div class="grid">' + "".join(aicard(f"ai-{AI[s]}-{i}.png") for i in (1, 2, 3)) + "</div>" for s in SHAPES)
home = "".join(f'<img src="{n}" width="58" height="58" alt="">' for s, k, n in cells)
html = f'''<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>TMPlayer minimal marks</title><style>
:root{{--bg:#f3f5f9;--card:#fff;--ink:#111;--mute:#667}}
@media (prefers-color-scheme:dark){{:root{{--bg:#0d0f14;--card:#171a21;--ink:#eee;--mute:#99a}}}}
body{{margin:0;padding:32px 16px;background:var(--bg);color:var(--ink);font:15px/1.5 system-ui,sans-serif}}
main{{max-width:1180px;margin:auto}} .sub{{color:var(--mute)}}
.grid{{display:grid;grid-template-columns:repeat(auto-fill,minmax(340px,1fr));gap:14px}}
.card{{margin:0;background:var(--card);border-radius:18px;padding:14px}} .row{{display:flex;gap:14px;align-items:center}}
.sq{{border-radius:22.5%}} .ci{{border-radius:50%}} .sm{{display:flex;flex-direction:column;gap:8px;align-items:center}}
.gray{{filter:grayscale(1)}} figcaption{{color:var(--mute);font-size:13px;margin-top:8px}}
.phones{{display:flex;gap:16px;flex-wrap:wrap}}
.phone{{flex:1 1 340px;padding:24px 18px;border-radius:32px;display:grid;grid-template-columns:repeat(6,1fr);gap:16px 8px;justify-items:center}}
.phone img{{border-radius:22.5%}} .w1{{background:linear-gradient(160deg,#1d2b64,#7a3cff 60%,#f8577a)}} .w2{{background:#e9e4da}}
</style></head><body><main>
<h1>TMPlayer: today's mark, stripped down</h1>
<p class="sub">Same parts as the current logo (screen, play, scrubber bar). The play on the solid screen is cut in the tile's colour. The bezel layers and the extra pill are gone, the play is bigger, and Telegram's blue is out. Under each section, 3 Gemini tries from today's logo in the flat style of the brand icon sheet (gen.py). Each shown as a squircle (iOS), a circle (Android), 48 and 24 px, and grey.</p>
<h2>Today</h2><img src="../../../public/logo.svg" width="160" height="160" alt="Current logo" class="sq">
{rows}
<h2>On a phone home screen</h2><div class="phones"><div class="phone w1">{home}</div><div class="phone w2">{home}</div></div>
</main></body></html>'''
open(os.path.join(HERE, "index.html"), "w").write(html)
print(len(cells), "marks")
