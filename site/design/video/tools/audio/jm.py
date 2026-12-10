import json,urllib.request,os,base64,sys,re
sys.path.insert(0,".")
import importlib.util
v=sys.argv[1]; S="/home/dracu/projects/personal/TMPlayer/site/design/video/scripts/"
pr=re.search(r"## Music \(Lyria\)\s+`(.*?)`",open(S+v+".md").read(),re.S).group(1)
parts=[]
for k in (1,2):
    parts.append({"text":f"Variant {k}:"}); parts.append({"inlineData":{"mimeType":"audio/mpeg","data":base64.b64encode(open(f"music/{v}_v{k}.mp3","rb").read()).decode()}})
parts.append({"text":f"Brief for the music: {pr}\nIn a compact answer: for each variant, how well it matches the brief (0-10), whether it has vocals or vocal chops, how the first 25 seconds sound, timestamps of structure changes (intro end, breakdown, final lift, final chord), whether the ending resolves cleanly, any glitches. Then pick the best for a video that will use only the first {sys.argv[2]} seconds (with a fade-out) and say why."})
req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",json.dumps({"contents":[{"parts":parts}]}).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
print(json.load(urllib.request.urlopen(req,timeout=300))["candidates"][0]["content"]["parts"][0]["text"])
