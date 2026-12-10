import os,sys,json,base64,urllib.request
from styles_lines import *
ROOT="/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/"
v=sys.argv[1]; J=json.load(open(f"{ROOT}{v}/lines.json"))
sc="\n".join(f"{l['id']} [{l['role']}] {l['start']:.1f}-{l['end']:.1f}s: {l['text']}" for l in J["lines"])
q=f"This is a finished {LANG[v]} voice-over of several roles for a short social video. Script with times:\n{sc}\nBe a strict native listener. For each line: any wrong or garbled word, wrong stress, anything that sounds robotic or AI, wrong emotion vs the role, voice mismatch. Then list the 3 weakest lines. Compact."
parts=[{"inlineData":{"mimeType":"audio/wav","data":base64.b64encode(open(f"{ROOT}{v}/vo.wav","rb").read()).decode()}},{"text":q}]
req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",json.dumps({"contents":[{"parts":parts}]}).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
print(json.load(urllib.request.urlopen(req,timeout=300))["candidates"][0]["content"]["parts"][0]["text"])
