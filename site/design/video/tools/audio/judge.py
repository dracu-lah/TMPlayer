import json,urllib.request,os,base64,sys,glob
v=sys.argv[1]; parts=[]
for vo in ["Achird","Callirrhoe","Sulafat"]:
    parts.append({"text":f"Take {vo}:"}); parts.append({"inlineData":{"mimeType":"audio/wav","data":base64.b64encode(open(f"full_{v}_{vo}.wav","rb").read()).decode()}})
parts.append({"text":"These are three voiceover takes of the same script for a friendly product video. Judge each on: sounds like a real person rather than synthetic AI (0-10), warmth, pacing and natural pauses, any glitches, mispronunciations, clipped words or artefacts (list timestamps). Pick the best overall and rank all three in a compact table."})
req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",json.dumps({"contents":[{"parts":parts}]}).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
print(json.load(urllib.request.urlopen(req,timeout=300))["candidates"][0]["content"]["parts"][0]["text"])
