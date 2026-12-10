import json,urllib.request,os,base64,re,sys
from concurrent.futures import ThreadPoolExecutor
S="/home/dracu/projects/personal/TMPlayer/site/design/video/scripts/"
F=["trailer","short-04-wont-play","short-05-how-it-works","short-06-open-source"]
def prompt(v):
    t=open(S+v+".md").read(); return re.search(r"## Music \(Lyria\)\s+`(.*?)`",t,re.S).group(1)
def go(a):
    v,k=a; out=f"music/{v}_v{k}.mp3"
    if os.path.exists(out): return
    body={"contents":[{"parts":[{"text":prompt(v)}]}],"generationConfig":{"responseModalities":["AUDIO","TEXT"]}}
    req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/lyria-3.5:generateContent",json.dumps(body).encode(),{"Content-Type":"application/json","x-goog-api-key":os.environ["GEMINI_API_KEY"]})
    r=json.load(urllib.request.urlopen(req,timeout=300))
    for p in r["candidates"][0].get("content",{}).get("parts",[]) or print("NOCONTENT",v,k,r["candidates"][0].get("finishReason")) or []:
        if "inlineData" in p: open(out,"wb").write(base64.b64decode(p["inlineData"]["data"])); print(out,flush=True)
with ThreadPoolExecutor(4) as ex: list(ex.map(go,[(v,k) for v in F for k in (1,2)]))
