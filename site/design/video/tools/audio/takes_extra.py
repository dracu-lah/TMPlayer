"""Extra takes for weak lines with a style suffix and pause override: python3 takes_extra.py"""
import json,os
from concurrent.futures import ThreadPoolExecutor
import takes as T
from styles_lines import *
from styles_voices import STYLE
EX=[("01-sheru-boss","L05"," Say it fast and punchy in about 2.5 seconds total, only a tiny pause after ullathu, like a boss who has already won.","<short pause>"),
("03-family-skit","L05"," Say it in one casual flowing breath, no slowing down on HDMI, like complaining to a sibling.",None),
("03-family-skit","L11"," Say it like a proud mother explaining casually, teasing, the app name said naturally as if she just learned it, warm smile, not like an announcement.",None),
("03-family-skit","L08"," A spontaneous delighted gasp of surprise, short, real.",None)]
def job(a):
    v,i,suf,pz,n=a; l=[x for x in lines(v) if x["id"]==i][0]; role=ROLE[v][i]; d=f"{T.ROOT}{v}/takes"
    f=f"{d}/{i}_{n}.wav"; t=pauses_tts(l["text"]).rstrip(",")
    if pz: t=t.replace("<long pause>",pz)
    if not T.tts(t,T.VOICE[role],STYLE[role]+suf,f): return None
    tr=T.transcribe(f,LANG[v]); return dict(v=v,id=i,n=n,file=f,tr=tr,sim=T.sim(clean(l["text"]),tr),dur=T.dur(f))
jobs=[(v,i,s,p,n) for v,i,s,p in EX for n in (4,5,6)]
with ThreadPoolExecutor(4) as ex: res=[r for r in ex.map(job,jobs) if r]
for v in {r["v"] for r in res}:
    p=f"{T.ROOT}{v}/takes.json"; old=json.load(open(p)); json.dump(old+[r for r in res if r["v"]==v],open(p,"w"),ensure_ascii=False,indent=1)
for r in res: print(r["v"],r["id"],r["n"],round(r["sim"],2),round(r["dur"],1),r["tr"])
