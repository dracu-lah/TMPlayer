"""Malayalam caption JSON (script words, timed per line) + English gloss JSON. Whisper has no usable Malayalam model here, so word times are
estimated: each line's speech window comes from the real audio (lines.json), words share it by length, and the script's pause marker is
snapped to the longest silence inside the line file. confidence 0.5 marks every word as estimated.
python3 captions_ml.py 01-sheru-boss 03-family-skit"""
import json,re,subprocess,sys
from styles_lines import *
ROOT="/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/"
OUT="/home/dracu/projects/personal/TMPlayer/site/design/video/src/captions/styles/"
def silences(f):
    o=subprocess.run(["ffmpeg","-i",f,"-af","silencedetect=n=-38dB:d=0.18","-f","null","-"],capture_output=True,text=True).stderr
    s=[float(x) for x in re.findall(r"silence_start: ([\d.]+)",o)]; e=[float(x) for x in re.findall(r"silence_end: ([\d.]+)",o)]
    return list(zip(s,e))
def spans(words,a,b): # share [a,b] by character weight
    w=[max(len(x),2) for x in words]; t=sum(w); out=[]; c=a
    for x in w: out.append((c,c+(b-a)*x/t)); c+=(b-a)*x/t
    return out
def build(J,src,wavdir):
    """J: lines.json dict, src: id -> script line (text with pause markers), wavdir: folder with <id>.wav. Lines missing from src get only a gloss."""
    caps=[]; gloss=[]
    for l in J["lines"]:
        gloss.append(dict(text=l["gloss"],startMs=round(l["start"]*1000),endMs=round(l["end"]*1000),timestampMs=round((l["start"]+l["end"])*500),confidence=1,id=l["id"],role=l["role"]))
        if l["id"] not in src: continue
        raw=src[l["id"]]["text"]; dur=l["end"]-l["start"]
        # split at pause markers: groups of words
        groups=[g.split() for g in re.split(r"\((?:\.+)\)",re.sub(r"\((?:sigh|laugh)\)","",raw)) if g.split()]
        sil=[x for x in silences(f"{wavdir}/{l['id']}.wav") if x[0]>0.15 and x[1]<dur-0.1]
        sil=sorted(sil,key=lambda x:x[0]-x[1])[:len(groups)-1]; sil.sort()
        segs=[]; t0=0.0; tot=sum(len(" ".join(g)) for g in groups); done=0
        for k,g in enumerate(groups):
            done+=len(" ".join(g))
            if k==len(groups)-1: t1=dur; nxt=dur
            elif k<len(sil): t1,nxt=sil[k]
            else: t1=dur*done/tot; nxt=t1+0.12   # no silence found: split by length
            segs.append((g,t0,t1)); t0=nxt
        for g,a,b in segs:
            for w,(s,e) in zip(g,spans(g,a,b)):
                s=l["start"]+s; e=l["start"]+e; caps.append(dict(text=w,startMs=round(s*1000),endMs=round(e*1000),timestampMs=round((s+e)*500),confidence=0.5))
    for i,c in enumerate(caps):
        if i: c["text"]=" "+c["text"]
    return caps,gloss
for v in sys.argv[1:] if __name__=="__main__" else []:
    J=json.load(open(f"{ROOT}{v}/lines.json")); caps,gloss=build(J,{l["id"]:l for l in lines(v)},f"{ROOT}{v}")
    import os; os.makedirs(OUT,exist_ok=True)
    json.dump(caps,open(f"{OUT}{v}.json","w"),ensure_ascii=False,indent=2); json.dump(gloss,open(f"{OUT}{v}.en.json","w"),ensure_ascii=False,indent=2)
    print(v,len(caps),"words",J["duration"],"s")
