# Nine TMPlayer app icon concepts, each a different idea, held to the finish of the user's brand icon sheet.
# Usage: python3 gen.py <id> brand|trend [take]   (writes <id>--<palette>[-take].png next to this file)
import os, sys, json, base64, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__))
REF = os.path.join(HERE, "../reference/user/icons-brands.png")
BASE = ("The attached sheet shows the quality bar only: world class app icons by top brands (one bold idea, one or two flat "
 "colours, perfect geometry, generous negative space, instantly readable at 40 px, nothing decorative). "
 "Copy NONE of its logos, glyphs, letters or colour pairings: the result must not resemble any existing brand. "
 "Design ONE app icon for TMPlayer, a player for the videos in your own chats, on phone and TV. "
 "It must look like it was drawn by a senior brand designer at a top agency: vector precise, optically balanced, "
 "consistent stroke and corner radii, crisp edges, no clutter, no clip art feel. "
 "Output: a single iOS squircle tile filling the canvas with a small even margin, plain white background around it. "
 "Flat: no 3D, no gloss, no shadows, at most one subtle gradient on the tile. "
 "Never: no text or letters (unless the concept below asks for one), no paper plane, no Telegram logo, no sky blue (#2AABEE), "
 "no film reel, no clapperboard, no watermark, one icon only.")
# Shapes only: colours come from PALETTES, so every concept is drawn once in TMPlayer's own colours and once in a 2026 one.
IDEAS = {
 "fold": "Concept FOLD: the full squircle tile stays whole (it must NOT look like a document or file page); only a small triangular flap at its top right corner is folded down onto the tile, and that flap is shaped and placed so it reads as a play triangle pointing right. Nothing else on the tile.",
 "monogram": "Concept MONOGRAM: a bold geometric capital T (TMPlayer's initial) and a play triangle fused into ONE continuous solid silhouette: the right half of the T's crossbar thickens and ends in the play triangle's point, no gap between them. The only letter allowed is this T.",
 "remote": "Concept REMOTE: seen from above, a TV remote's round directional pad: a thick ring with four tiny arrow nubs, and the centre OK button is a filled play triangle. The tile is a clean, unbroken squircle with no marks on its edge.",
 "beam": "Concept BREAKOUT: a wide rounded screen outline in the upper part of the tile, and a big solid play triangle that starts inside the screen and breaks out through its bottom right edge, larger than the frame, as if the video leaves the TV. Bold, two shapes only.",
 "bubble": "Concept BUBBLE: a chat bubble whose whole outline IS a big rounded play triangle; its small tail sits at the bottom left corner. One solid shape, nothing inside it.",
 "devices": "Concept DEVICES: three nested rounded rectangle outlines of decreasing size aligned at the bottom left: a TV, a tablet, a phone, all the same thick stroke, and a tiny solid play triangle inside the phone.",
 "crescent": "Concept NIGHT: a big crescent moon, and the hollow of the crescent holds a solid play triangle in the same colour, for watching on the couch at night.",
 "send": "Concept SEND TO TV: a tall rounded phone outline at the left, tilted slightly, and a solid play triangle flying out of it to the top right, followed by three short parallel speed lines. Three elements only, lots of empty space.",
 "resume": "Concept RESUME: a solid play triangle with a bookmark ribbon notch (a small V cut) cut into the middle of its flat LEFT vertical edge, meaning 'pick up where you left off'; the notch shows the tile through it. The triangle must stay a clean equilateral play shape.",
}
# brand = TMPlayer's own colours (site --primary #1B64DA, --primary-container #D9E6FF, the launcher's ink #0E0E12 and mist #EDEDF2).
# trend = one 2026 shade per concept (Pantone Cloud Dancer, Pinterest 2026: Plum Noir, Persimmon, Wasabi, Jade, Cool Blue;
# Transformative Teal; Burnt Ochre, Spiced Turmeric). Hex values are close approximations.
PALETTES = {
 "fold":     {"brand": "Tile TMPlayer blue #1B64DA, flap soft blue #D9E6FF.",
              "trend": "Tile persimmon #E8613C, flap Cloud Dancer off white #F0EEE9."},
 "monogram": {"brand": "Glyph white on TMPlayer blue tile #1B64DA, a very subtle top-to-bottom gradient to #1550B8.",
              "trend": "Glyph wasabi green #B5C45A on a Plum Noir tile #3B1E36."},
 "remote":   {"brand": "Ring and play in TMPlayer blue #1B64DA on an ink tile #0E0E12.",
              "trend": "Ring and play in Cloud Dancer #F0EEE9 on a Transformative Teal tile #1F5F5B."},
 "beam":     {"brand": "Play and light in soft blue #D9E6FF, screen in white, on TMPlayer blue tile #1B64DA.",
              "trend": "Light in spiced turmeric #FFC300 on a Plum Noir tile #3B1E36, screen in Cloud Dancer #F0EEE9."},
 "bubble":   {"brand": "Bubble TMPlayer blue #1B64DA on a mist tile #EDEDF2.",
              "trend": "Bubble Cloud Dancer #F0EEE9 on a jade tile #00A36C."},
 "devices":  {"brand": "Strokes and play white on an ink tile #0E0E12, the phone's play in TMPlayer blue #1B64DA.",
              "trend": "Strokes Cloud Dancer #F0EEE9 on a burnt ochre tile #CC5500."},
 "crescent": {"brand": "Moon and play white on a gradient from ink #0E0E12 at the top to TMPlayer blue #1B64DA at the bottom.",
              "trend": "Moon and play spiced turmeric #FFC300 on a Plum Noir tile #3B1E36."},
 "send":     {"brand": "White on TMPlayer blue tile #1B64DA, the arrow and play in soft blue #D9E6FF.",
              "trend": "Plum Noir #3B1E36 shapes on a Cloud Dancer tile #F0EEE9, the arrow and play in persimmon #E8613C."},
 "resume":   {"brand": "Play in TMPlayer blue #1B64DA on an ink tile #0E0E12.",
              "trend": "Play in Cool Blue #5B8FD8 on a Cloud Dancer tile #F0EEE9."},
}
def part(p): return {"inlineData": {"mimeType": "image/png", "data": base64.b64encode(open(p, "rb").read()).decode()}}
k, pal = sys.argv[1], sys.argv[2]
out = f"{k}--{pal}" + (f"-{sys.argv[3]}" if len(sys.argv) > 3 else "")
body = {"contents": [{"parts": [part(REF), {"text": BASE + "\n" + IDEAS[k] + "\nColours: " + PALETTES[k][pal]}]}],
        "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "1:1"}}}
r = urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-image:generateContent",
    json.dumps(body).encode(), {"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]})
d = json.load(urllib.request.urlopen(r, timeout=240))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(os.path.join(HERE, f"{out}.png"), "wb").write(base64.b64decode(pt["inlineData"]["data"])); print("ok", out); break
else: print("fail", out, json.dumps(d)[:300])
