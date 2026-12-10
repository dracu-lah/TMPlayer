"""3 takes per line with the chosen voice, back-transcribed; picks the best per line. node-free.
python3 takes.py  -> public/audio/vo-user/<style>/takes/<id>_<n>.wav and takes.json (scores, picks)"""
import os,sys,json,difflib,re,subprocess
from concurrent.futures import ThreadPoolExecutor
from tts2 import *
from styles_lines import *
from styles_voices import STYLE
VOICE={"boss":"Charon","rival":"Puck","amma":"Gacrux","achan":"Rasalgethi","you":"Achird","founder":"Achird"}
ROOT="/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/"
N=3
def norm(t): return re.sub(r"[^\w]","",re.sub(r"\[.*?\]","",t).lower())
def sim(a,b): return difflib.SequenceMatcher(None,norm(a),norm(b)).ratio()
def dur(f): return float(subprocess.check_output(["ffprobe","-v","error","-show_entries","format=duration","-of","csv=p=0",f]))
def job(a):
    v,l,n=a; role=ROLE[v][l["id"]]; d=f"{ROOT}{v}/takes"; os.makedirs(d,exist_ok=True); f=f"{d}/{l['id']}_{n}.wav"
    t=pauses_tts(l["text"]).rstrip(",")
    ok=False
    try: ok=tts(t,VOICE[role],STYLE[role],f)
    except Exception as e: print("FAIL",v,l["id"],n,e,file=sys.stderr); return None
    if not ok: return None
    tr=transcribe(f,LANG[v]); return dict(v=v,id=l["id"],n=n,file=f,tr=tr,sim=sim(clean(l["text"]),tr),dur=dur(f))
if __name__=="__main__":
    vids=sys.argv[1].split(",") if len(sys.argv)>1 else list(FILES)
    jobs=[(v,l,n) for v in vids for l in lines(v) for n in range(1,N+1)]
    with ThreadPoolExecutor(4) as ex: res=[r for r in ex.map(job,jobs) if r]
    for v in vids: json.dump([r for r in res if r["v"]==v],open(f"{ROOT}{v}/takes.json","w"),ensure_ascii=False,indent=1)
    print(len(res),"of",len(jobs))
