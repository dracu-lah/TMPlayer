# Gemini versions of today's TMPlayer mark, one per section of index.html, in the flat style of the brand icon sheet.
# Usage: python3 gen.py <id>   (writes ai-<id>.png next to this file)
import os, sys, json, base64, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__))
REFS = [os.path.join(HERE, "current-logo.png"), os.path.join(HERE, "../reference/user/icons-brands.png")]
BASE = ("Image 1 is TMPlayer's current app icon: a screen with a play triangle and a progress (scrubber) bar with a round knob under it. "
 "Image 2 shows the finish to match: world class flat app icons, one bold simple glyph, one or two solid colours, strong contrast, "
 "no fine detail, instantly readable at 40 px. Copy NONE of image 2's logos, letters or brand colours. "
 "Redesign TMPlayer's icon, keeping its idea (play + scrubber bar, optionally the screen) but stripped down to the fewest shapes. "
 "Output: one single iOS squircle app icon filling the canvas with a small even margin, plain white background around it. "
 "Flat: no 3D, no gloss, at most one subtle gradient on the tile. Never: no text, no letters, no paper plane, no Telegram logo, "
 "no light sky blue (#2AABEE), no other brand's logo, no watermark, one icon only.")
IDEAS = {
 "screen-1": "Section: screen. A solid white rounded screen with the play cut out in the tile colour, and the scrubber bar under it. Tile: deep midnight navy. Bar played part coral.",
 "screen-2": "Section: screen. The screen and the scrubber are ONE shape: the bar is the screen's bottom edge, the knob sits on that edge. White on a sunset orange to pink tile.",
 "screen-3": "Section: screen. A wide rounded screen in solid lemon yellow with a black play, no bar, the knob as a single black dot under it. Tile: near black.",
 "play-1": "Section: play-bar. Only a big rounded white play triangle and a short scrubber line under it whose knob is a circle. Tile: violet to deep purple.",
 "play-2": "Section: play-bar. The scrubber knob IS the play: a white circle with a play triangle cut out, sitting on a thick white progress line. Tile: deep teal.",
 "play-3": "Section: play-bar. A thick play triangle whose bottom edge extends to the right as the scrubber bar, ending in the round knob. One continuous white shape on a tomato red tile.",
 "outline-1": "Section: outline. A thick rounded rectangle outline (the screen) in white with a solid coral play inside, the scrubber as a short line under it. Tile: navy.",
 "outline-2": "Section: outline. A thick white outline of a screen whose bottom line is the scrubber: part of it is thicker and coloured mint, with a round knob. Play inside. Tile: black.",
 "outline-3": "Section: outline. A cream tile with a thick black rounded screen outline, a tomato red play inside, and a tomato knob on the screen's bottom edge.",
}
def part(p): return {"inlineData": {"mimeType": "image/png", "data": base64.b64encode(open(p, "rb").read()).decode()}}
k = sys.argv[1]
body = {"contents": [{"parts": [part(p) for p in REFS] + [{"text": BASE + "\n" + IDEAS[k]}]}],
        "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "1:1"}}}
r = urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-image:generateContent",
    json.dumps(body).encode(), {"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]})
d = json.load(urllib.request.urlopen(r, timeout=240))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(os.path.join(HERE, f"ai-{k}.png"), "wb").write(base64.b64decode(pt["inlineData"]["data"])); print("ok", k); break
else: print("fail", k, json.dumps(d)[:300])
