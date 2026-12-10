import os,sys,json,base64,urllib.request
AD=("Style: soft glossy 3D toy clay render, like a premium app illustration. One single object group, chunky rounded forms, thick bevels, smooth satin plastic and clay material with a gentle sheen, tiny fingerprint-free surface, no texture noise. Camera: eye level, slightly from above (about 15 degrees), object centred, three-quarter view. Light: one soft key light from the top left, soft fill from the right, gentle rim light, soft blurred contact shadow directly under the object. Background: one flat solid colour fill edge to edge (the colour is given in the prompt), no gradient, no pattern, no vignette. Canvas: square 1254 x 1254 px. Margin: the object fills about 62 percent of the canvas, at least 12 percent empty space on every side. Never: no text, no letters, no numbers, no logos, no brand marks, no people, no faces, no real titles, no watermark, no extra objects.")
SUBJ="Subject: a chunky toy television with a rounded cream (#F4EFE6) body and a dark ink (#0D0E10) screen showing one large glossy sky blue (#79D0F5) play triangle, standing on two small round feet; right in front of it, slightly to the right, a chunky toy smartphone upright with a deep teal (#00677F) body and a dark screen with a smaller white play triangle, as if the phone sends its video to the TV; one small round white dot-shaped signal arc of three curved bars between them is not needed. Only the TV and the phone. Background flat #BDE8F6."
p=AD+"\n"+SUBJ
model=sys.argv[1]
body={"contents":[{"parts":[{"text":p}]}],"generationConfig":{"responseModalities":["IMAGE"],"imageConfig":{"aspectRatio":"1:1"}}}
r=urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",json.dumps(body).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
d=json.load(urllib.request.urlopen(r,timeout=180))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(sys.argv[2],"wb").write(base64.b64decode(pt["inlineData"]["data"]));print("ok");break
else: print(json.dumps(d)[:500])
