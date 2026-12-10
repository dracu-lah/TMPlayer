import os,sys,json,base64,urllib.request,subprocess
from styles_voices import *
OUT="/tmp/claude-1000/s/075483846821/scratchpad/pilot"; KEY=os.environ["GEMINI_API_KEY"]
def cat(files,out):
    subprocess.run(["bash","-c","ffmpeg -y -v error "+" ".join(f"-i {f}" for f in files)+f" -filter_complex 'concat=n={len(files)}:v=0:a=1' -ar 24000 {out}"],check=True)
def ask(parts):
    req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",json.dumps({"contents":[{"parts":parts}]}).encode(),{"Content-Type":"application/json","x-goog-api-key":KEY})
    return json.load(urllib.request.urlopen(req,timeout=300))["candidates"][0]["content"]["parts"][0]["text"]
role=sys.argv[1]; lang="English" if role=="founder" else "Malayalam"; parts=[]
for vo in CAND[role]:
    fs=[f"{OUT}/{role}_{vo}_{l}.wav" for _,l in PILOT[role]]; o=f"{OUT}/j_{role}_{vo}.wav"; cat(fs,o)
    parts+= [{"text":f"Candidate {vo}:"},{"inlineData":{"mimeType":"audio/wav","data":base64.b64encode(open(o,"rb").read()).decode()}}]
parts.append({"text":f"Three {lang} voice candidates for the role: {STYLE[role]}. Rate each 0-10 on: sounds like a real person not AI or TTS (robotic evenness, odd stress), {'native Kerala Malayalam pronunciation and accent' if lang=='Malayalam' else 'natural young Indian English, Kerala accent welcome'}, fit to the role's delivery. Mention any wrong words or glitches. Compact table, then pick the best. Be strict and honest."})
print(role); print(ask(parts))
