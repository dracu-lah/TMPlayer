import json,sys,statistics
ROOT="/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/"
for v in ["01-sheru-boss","02-tv-remote","03-family-skit","04-founder-reply"]:
    T=json.load(open(f"{ROOT}{v}/takes.json")); ids=sorted({t["id"] for t in T}); pick={}
    for i in ids:
        ts=[t for t in T if t["id"]==i]; med=statistics.median(t["dur"] for t in ts)
        ok=[t for t in ts if t["dur"]>0.6*med] or ts
        b=max(ok,key=lambda t:(round(t["sim"],2),-abs(t["dur"]-med))); pick[i]=b["file"]
        print(v,i,[(t["n"],round(t["sim"],2),round(t["dur"],1)) for t in ts],"->",b["n"],"|",b["tr"][:60])
    json.dump(pick,open(f"{ROOT}{v}/picks.json","w"),indent=1)
