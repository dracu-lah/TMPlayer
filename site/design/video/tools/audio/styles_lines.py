"""Lines and roles for the four style videos, parsed from scripts/styles/*.md (the script text is the source of truth)."""
import re
S="/home/dracu/projects/personal/TMPlayer/site/design/video/scripts/styles/"
FILES={"01-sheru-boss":"01-sheru-boss.md","02-tv-remote":"02-tv-remote.md","03-family-skit":"03-family-skit.md","04-founder-reply":"04-founder-reply.md"}
LANG={"01-sheru-boss":"Malayalam","03-family-skit":"Malayalam","02-tv-remote":"English","04-founder-reply":"English"}
ROLE={ # line id -> role
"01-sheru-boss":{"L01":"boss","L02":"rival","L03":"rival","L04":"boss","L05":"boss","L06":"boss"},
"03-family-skit":{"L01":"amma","L02":"you","L03":"achan","L04":"amma","L05":"you","L06":"amma","L07":"amma","L08":"amma","L09":"amma","L10":"achan","L11":"amma","L12":"achan"},
"02-tv-remote":{k:"founder" for k in ["L01","L02","L03","L04","L05"]},
"04-founder-reply":{k:"founder" for k in ["L01","L02","L03","L04","L05","L06","L07","L08","L09"]},
}
def pauses_tts(t):
    t=t.replace("(...)"," <long pause> ").replace("(..)"," <short pause> ").replace("(sigh)","[sigh]")
    t=re.sub(r"([.?!])\s*\(\.\)",r"\1",t); t=re.sub(r"\s*\(\.\)",",",t)
    for a,b in [("TMPlayer","T M Player"),("1.29.0","one point twenty-nine")]: t=t.replace(a,b)
    return re.sub(r"\s+"," ",t).strip()
def clean(t):
    """Caption text: the script words only, no pause or stage markers."""
    t=t.replace("1.29.0","one point twenty-nine"); t=re.sub(r"\((\.+|sigh|laugh)\)","",t)
    return re.sub(r"\s+"," ",t).strip()
def lines(v):
    txt=open(S+FILES[v]).read(); sec=txt.split("## 3. Lines to read")[1].split("\n## ")[0]; out=[]
    for row in sec.split("\n"):
        c=[x.strip() for x in row.strip().strip("|").split("|")]
        if not row.startswith("| L") or c[0] not in ROLE[v]: continue
        if LANG[v]=="Malayalam": ml,gloss=c[2],c[4]; out.append(dict(id=c[0],who=c[1],text=ml,gloss=gloss))
        else: out.append(dict(id=c[0],who=c[1],text=c[2].split('" (say')[0].strip('"'),gloss=""))
    return out
if __name__=="__main__":
    for v in FILES:
        for l in lines(v): print(v,l["id"],ROLE[v][l["id"]],"|",l["text"],"|",pauses_tts(l["text"]))
