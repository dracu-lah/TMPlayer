import os,sys,json,base64,urllib.request
P=("Festive Christmas advertising art, soft glossy 3D toy render, premium look. Background: one flat solid Christmas red (#B5181E) edge to edge, no gradient, no pattern, no snow, no vignette. "
"Composition portrait 4:5: a cheerful chubby Santa Claus walking to the right in profile on the right side of the frame, pulling a long golden rope over his shoulder to a small wooden sled at the lower left. "
"On the sled: a wide flat wooden sled; ONLY one wrapped gift box in cream paper with a red ribbon and bow sits at the right end of the sled (nearest Santa); the left two thirds of the sled deck is completely empty and bare. Never any TV. "
"Santa and the sled occupy the lower 60 percent; the upper left area and the whole top 35 percent are empty red space. Near the top right, one small gingerbread cookie figure wearing a tiny Santa hat, floating. Soft contact shadow under the sled and Santa's boots. "
"Never: no text, no letters, no numbers, no logos, no brand marks, no watermark, no real titles.")
body={"contents":[{"parts":[{"text":P}]}],"generationConfig":{"responseModalities":["IMAGE"],"imageConfig":{"aspectRatio":"4:5"}}}
r=urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{sys.argv[1]}:generateContent",json.dumps(body).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
d=json.load(urllib.request.urlopen(r,timeout=240))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(sys.argv[2],"wb").write(base64.b64decode(pt["inlineData"]["data"]));print("ok");break
else: print(json.dumps(d)[:500])
