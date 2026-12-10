# Generates TMPlayer app icon ideas with Gemini, using the user's two reference sheets as style input.
# Usage: python3 gen.py <id> [model]   (ids in IDEAS below; writes icon-<id>.png next to this file)
import os, sys, json, base64, urllib.request
HERE = os.path.dirname(os.path.abspath(__file__))
REFS = [os.path.join(HERE, "../reference/user/icons-a.png"), os.path.join(HERE, "../reference/user/icons-b.png")]
STYLE = ("Make ONE app icon in exactly the style of the attached reference sheets: a single iOS style squircle tile, "
         "rounded corners, filling the canvas with a small even white margin around it, on a plain white background. "
         "Bold, simple, premium, slightly glossy and lightly 3D: a vivid smooth gradient fill or a deep navy/black tile, "
         "one soft white or gradient glyph with folded ribbon or layered depth, gentle inner light and soft shadow. "
         "The glyph must stay readable at 48 px: one clear silhouette, no fine detail. "
         "Never: no text, no letters except where the idea asks for one, no words, no paper plane, no Telegram logo, "
         "no other brand's logo, no watermark, only one icon, not a sheet.")
IDEAS = {
 "01-ribbon-play": "Idea: a play triangle made of one thick folded ribbon, the fold casting a soft shadow, white to pale lilac, on a blue to violet gradient tile.",
 "02-prism-play": "Idea: an open play triangle drawn as a thick rounded rainbow gradient stroke (blue, violet, pink, orange) on a deep near black tile, like the reference's gradient play.",
 "03-chat-play": "Idea: a rounded chat bubble with a play triangle cut out of its middle, and a small orange unread dot at its top right, soft white bubble on a sky blue to indigo gradient tile.",
 "04-tv-play": "Idea: a chunky rounded TV screen on two tiny feet, its screen showing a play triangle, soft white glossy TV on a teal to green gradient tile.",
 "05-stacked-screens": "Idea: three stacked rounded screens in perspective (phone, tablet, TV), the top one showing a play triangle, translucent layered glass in blue, violet and pink on a dark navy tile.",
 "06-ribbon-t": "Idea: a bold letter T built from one folded ribbon whose bar turns into a play triangle, white with a soft fold shadow on an orange to coral gradient tile.",
 "07-play-sparkle": "Idea: a soft puffy 3D play triangle with a small four point sparkle at its top right, pale lilac glossy on a violet to magenta gradient tile.",
 "08-cove-p": "Idea: a bold letter P whose round bowl holds a play triangle in negative space, folded ribbon look in cyan to violet gradient on a deep navy tile.",
 "09-signal-play": "Idea: a play triangle with two soft curved arcs flowing out of it to the right, like a video beaming to the TV, white on a bright blue gradient tile.",
}
def part(p): return {"inlineData": {"mimeType": "image/png", "data": base64.b64encode(open(p, "rb").read()).decode()}}
k = sys.argv[1]; model = sys.argv[2] if len(sys.argv) > 2 else "gemini-3.1-flash-image"
body = {"contents": [{"parts": [part(REFS[0]), part(REFS[1]), {"text": STYLE + "\n" + IDEAS[k]}]}],
        "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "1:1"}}}
r = urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
    json.dumps(body).encode(), {"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]})
d = json.load(urllib.request.urlopen(r, timeout=240))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(os.path.join(HERE, f"icon-{k}.png"), "wb").write(base64.b64decode(pt["inlineData"]["data"])); print("ok", k); break
else: print("fail", k, json.dumps(d)[:300])
