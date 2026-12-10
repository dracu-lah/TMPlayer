import os,sys,json,difflib,base64,urllib.request,re
from concurrent.futures import ThreadPoolExecutor
from tts2 import *
from styles_lines import *
from styles_voices import *
OUT="/tmp/claude-1000/s/075483846821/scratchpad/pilot"; os.makedirs(OUT,exist_ok=True)
def norm(t): return re.sub(r"[^\w]","",re.sub(r"\[.*?\]","",t).lower())
def sim(a,b): return difflib.SequenceMatcher(None,norm(a),norm(b)).ratio()
def job(a):
    role,vo,v,lid=a; l=[x for x in lines(v) if x["id"]==lid][0]
    f=f"{OUT}/{role}_{vo}_{lid}.wav"; ok=tts(pauses_tts(l["text"]),vo,STYLE[role],f)
    tr=transcribe(f,LANG[v]) if ok else ""
    return role,vo,lid,sim(l["text"],tr) if ok else -1,tr
roles=sys.argv[1].split(",") if len(sys.argv)>1 else list(CAND)
jobs=[(r,vo,v,lid) for r in roles for vo in CAND[r] for v,lid in PILOT[r]]
with ThreadPoolExecutor(4) as ex: res=list(ex.map(job,jobs))
for r in res: print(r[0],r[1],r[2],round(r[3],2),r[4])
