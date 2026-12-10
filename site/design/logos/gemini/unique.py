# One unique TMPlayer icon, using the 9 ideas and the user's reference sheets as style input only.
# Usage: python3 unique.py <n>   (writes unique-<n>.png next to this file)
import os, sys, json, base64, glob, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__))
refs = sorted(glob.glob(os.path.join(HERE, "icon-0*.png"))) + [os.path.join(HERE, "../reference/user/icons-a.png")]
PROMPT = ("The attached images are style references only: copy their finish (iOS squircle tile, smooth vivid gradients, "
 "soft glossy folded ribbon glyph, gentle inner light, soft shadow, bold simple silhouette). Do NOT copy any of their glyphs. "
 "Design ONE new, unique app icon for TMPlayer, a player that takes the videos in your own chats and plays them on every screen, TV first. "
 "Glyph: one continuous thick folded ribbon that draws a rounded play triangle, and the ribbon's tail at the bottom left curls out "
 "into the small tail of a chat bubble, so the play and the chat bubble are one shape. Behind it, very subtly, the faint outline of a "
 "wide TV screen frame glowing in the tile. Ribbon colour: a smooth gradient from cyan (#22D3EE) through violet (#8B5CF6) to coral (#FB7185), "
 "with a soft white highlight along the fold. Tile: deep midnight navy (#0B1026) with a faint violet glow at the centre. "
 "One clear silhouette that still reads at 48 px. Plain white background around the tile with a small even margin, one icon only. "
 "Never: no text, no letters, no paper plane, no Telegram logo, no Telegram blue, no other brand's logo, no watermark.")
def part(p): return {"inlineData": {"mimeType": "image/png", "data": base64.b64encode(open(p, "rb").read()).decode()}}
n = sys.argv[1]
body = {"contents": [{"parts": [part(p) for p in refs] + [{"text": PROMPT}]}],
        "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "1:1"}}}
r = urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-image:generateContent",
    json.dumps(body).encode(), {"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]})
d = json.load(urllib.request.urlopen(r, timeout=240))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(os.path.join(HERE, f"unique-{n}.png"), "wb").write(base64.b64decode(pt["inlineData"]["data"])); print("ok", n); break
else: print("fail", n, json.dumps(d)[:300])
