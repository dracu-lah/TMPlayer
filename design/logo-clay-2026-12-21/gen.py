import os,sys,json,base64,urllib.request
P=sys.argv[3]
img=base64.b64encode(open(sys.argv[1],"rb").read()).decode()
body={"contents":[{"parts":[{"text":P},{"inlineData":{"mimeType":"image/png","data":img}}]}],"generationConfig":{"responseModalities":["IMAGE"]}}
r=urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-image:generateContent",json.dumps(body).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
d=json.load(urllib.request.urlopen(r,timeout=240))
for pt in d["candidates"][0]["content"]["parts"]:
    if "inlineData" in pt:
        open(sys.argv[2],"wb").write(base64.b64decode(pt["inlineData"]["data"]));print("ok");break
else: print(json.dumps(d)[:400])
