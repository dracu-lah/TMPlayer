"""Lion boss voice for video 01 (boss2): deeper, gravelly, slower boss lines, a signature laugh and a "comment TMPLAYER" end line.
Rivals keep their G3 takes (Puck). Writes public/audio/vo-user/01-sheru-boss/boss2/ and src/captions/styles/01-sheru-boss(.en).json.

  python3 boss2.py pilot          3 voices x 2 lines, back-transcribed, plus a Gemini listening panel (prints scores)
  python3 boss2.py takes <Voice> [L01,L05 first]  3 takes per boss line (and 4 laughs), back-transcribed; extra takes numbered from first
  python3 boss2.py laughjudge     Gemini listening panel picks the laugh take
  python3 boss2.py post           picks per line, post chain (pitch -1 st, laugh unshifted, chest EQ, small room), vo.wav, lines.json, captions
Needs GEMINI_API_KEY, ffmpeg with rubberband, numpy. Picks and scores land in boss2/takes.json and boss2/picks.json."""
import base64
import difflib
import json
import os
import re
import statistics
import sys
import unicodedata
import urllib.request
from concurrent.futures import ThreadPoolExecutor

import numpy as np

import captions_ml
import post_styles as P
from styles_lines import clean, lines, pauses_tts
from takes import dur
from tts2 import KEY, transcribe, tts

V = "01-sheru-boss"
ROOT = "/home/dracu/projects/personal/TMPlayer/site/design/video/"
D = f"{ROOT}public/audio/vo-user/{V}/boss2/"
CAPS = f"{ROOT}src/captions/styles/"
STYLE = ("A big old Kerala don, very deep, gravelly, chesty voice, slow and heavy, lazy amused comic menace, every word weighed, "
         "short heavy pauses, a low chuckle under the words, never shouting, colloquial central Kerala Malayalam")
LAUGH_STYLE = ("A big old Kerala don's signature laugh: a very deep, slow, gravelly, rolling belly laugh from the chest, amused and menacing, "
               "starting low, building, then trailing off in a chuckle. Only laughter, no words")
CANDIDATES = ["Algenib", "Charon", "Alnilam"]
# The script's boss lines plus the end line; L07 replaces the URL with a comment call to action.
EXTRA = {"L07": dict(id="L07", who="Boss, slow, amused, a nod to camera", text="ലിങ്ക് വേണോ? (..) കമന്റ് ചെയ്യ്: TMPLAYER.",
                     gloss="Want the link? Comment TMPLAYER.")}
TTS_FIX = [("TMPLAYER", "ടി എം പ്ലെയർ")]
LAUGHS = ["ഹ ഹ ഹ ഹ ഹാ ഹാ ഹാ...", "[laughs heartily]", "ഹഹഹഹ... ഹാ ഹാ ഹാ ഹാ!", "[deep belly laugh]"]
ORDER = ["L01", "L02", "L03", "L04", "LAUGH", "L05", "L06", "L07"]
ROLE = {"L02": "rival", "L03": "rival", "LAUGH": "boss2laugh"}


def norm(t):
    """Letters, vowel signs and digits only. takes.py's \\w filter drops Malayalam vowel signs, so ലീലം and ലേലം compared equal."""
    t = re.sub(r"\[.*?\]", "", t).lower()
    return "".join(c for c in t if unicodedata.category(c)[0] in "LMN")


def sim(a, b):
    return difflib.SequenceMatcher(None, norm(a), norm(b)).ratio()


def script():
    src = {l["id"]: l for l in lines(V)}
    src.update(EXTRA)
    return src


def say(text):
    t = pauses_tts(text).rstrip(",")
    for a, b in TTS_FIX:
        t = t.replace(a, b)
    return t


def ask(parts):
    req = urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",
                                 json.dumps({"contents": [{"parts": parts}]}).encode(), {"Content-Type": "application/json", "x-goog-api-key": KEY})
    return json.load(urllib.request.urlopen(req, timeout=300))["candidates"][0]["content"]["parts"][0]["text"]


def audio(f):
    return {"inlineData": {"mimeType": "audio/wav", "data": base64.b64encode(open(f, "rb").read()).decode()}}


def take(args):
    lid, voice, n, folder = args
    src = script()
    f = f"{folder}/{lid}_{voice}_{n}.wav"
    if lid == "LAUGH":
        ok = tts(LAUGHS[n - 1], voice, LAUGH_STYLE, f)
        return dict(id=lid, voice=voice, n=n, file=f, tr="", sim=0, dur=dur(f)) if ok else None
    ok = tts(say(src[lid]["text"]), voice, STYLE, f)
    if not ok:
        return None
    tr = transcribe(f, "Malayalam")
    return dict(id=lid, voice=voice, n=n, file=f, tr=tr, sim=sim(say(clean(src[lid]["text"])), tr), dur=dur(f))


def pilot():
    folder = D + "pilot"
    os.makedirs(folder, exist_ok=True)
    jobs = [(lid, v, 1, folder) for v in CANDIDATES for lid in ("L05", "L07")]
    with ThreadPoolExecutor(4) as ex:
        res = [r for r in ex.map(take, jobs) if r]
    for r in res:
        print(r["voice"], r["id"], round(r["sim"], 2), round(r["dur"], 1), r["tr"])
    parts = []
    for v in CANDIDATES:
        for lid in ("L05", "L07"):
            parts += [{"text": f"Candidate {v}, line {lid}:"}, audio(f"{folder}/{lid}_{v}_1.wav")]
    parts.append({"text": "Three Malayalam voice candidates for a comic animated lion crime boss: " + STYLE + ". Rate each 0-10 on: "
                  "depth and gravel, comic boss character, natural (not robotic TTS), native Kerala Malayalam pronunciation. "
                  "Mention wrong words or glitches. Compact table, then pick the best. Be strict."})
    panel = ask(parts)
    print(panel)
    json.dump(dict(takes=res, panel=panel), open(folder + "/pilot.json", "w"), ensure_ascii=False, indent=1)


def takes(voice, ids=None, first=1):
    """3 takes per line (ids, default all boss lines plus the laughs), numbered from first; appends to takes.json."""
    folder = D + "takes"
    os.makedirs(folder, exist_ok=True)
    ids = ids or ["L01", "L04", "L05", "L06", "L07", "LAUGH"]
    jobs = [(lid, voice, n, folder) for lid in ids if lid != "LAUGH" for n in range(first, first + 3)]
    if "LAUGH" in ids:
        jobs += [("LAUGH", voice, n, folder) for n in range(1, len(LAUGHS) + 1)]
    with ThreadPoolExecutor(4) as ex:
        res = [r for r in ex.map(take, jobs) if r]
    old = json.load(open(D + "takes.json")) if first > 1 and os.path.exists(D + "takes.json") else []
    json.dump(old + res, open(D + "takes.json", "w"), ensure_ascii=False, indent=1)
    for r in res:
        print(r["id"], r["n"], round(r["sim"], 2), round(r["dur"], 1), r["tr"][:60])


def laughjudge():
    T = [t for t in json.load(open(D + "takes.json")) if t["id"] == "LAUGH"]
    parts = []
    for t in T:
        parts += [{"text": f"Take {t['n']}:"}, audio(t["file"])]
    parts.append({"text": "Pick the best signature laugh for a comic lion crime boss: deep, gravelly, a real rolling belly laugh, no words, "
                  "no glitches, natural, 1.5 to 4 s of laughing. Rate each take 0-10 in one line each, then end with a line 'BEST: <take number>'."})
    out = ask(parts)
    print(out)
    best = int(re.search(r"BEST:\D*(\d+)", out).group(1))
    json.dump(dict(panel=out, best=best), open(D + "laugh.json", "w"), ensure_ascii=False, indent=1)


def picks():
    T = json.load(open(D + "takes.json"))
    src = script()
    for t in T:
        if t["id"] != "LAUGH":
            t["sim"] = sim(say(clean(src[t["id"]]["text"])), t["tr"])
    json.dump(T, open(D + "takes.json", "w"), ensure_ascii=False, indent=1)
    old = json.load(open(f"{ROOT}public/audio/vo-user/{V}/picks.json"))
    pick = {lid: old[lid] for lid in ("L02", "L03")}
    for lid in ("L01", "L04", "L05", "L06", "L07"):
        ts = [t for t in T if t["id"] == lid]
        med = statistics.median(t["dur"] for t in ts)
        ok = [t for t in ts if t["dur"] > 0.6 * med] or ts
        b = max(ok, key=lambda t: (round(t["sim"], 2), -abs(t["dur"] - med)))
        pick[lid] = b["file"]
    best = json.load(open(D + "laugh.json"))["best"]
    pick["LAUGH"] = [t for t in T if t["id"] == "LAUGH" and t["n"] == best][0]["file"]
    json.dump(pick, open(D + "picks.json", "w"), indent=1)
    return pick


def post():
    pick = picks()
    src = script()
    parts, timing, t = [], [], 0.0
    rng = np.random.default_rng(7)
    for i, lid in enumerate(ORDER):
        role = ROLE.get(lid, "boss2")
        o = f"{D}{lid}.raw.wav"
        du = P.line(pick[lid], role, o)
        t += 0.0 if i == 0 else float(rng.uniform(0.26, 0.42))
        text = "" if lid == "LAUGH" else clean(src[lid]["text"])
        gloss = "(laughs)" if lid == "LAUGH" else src[lid]["gloss"]
        timing.append(dict(id=lid, role="boss" if role.startswith("boss2") else role, start=round(t, 3), end=round(t + du, 3), text=text, gloss=gloss))
        parts.append((o, t))
        t += du
    buf = np.zeros(int((t + 0.3) * P.SR), np.float32)
    for o, s in parts:
        x = P.rd(o)
        buf[int(s * P.SR):int(s * P.SR) + len(x)] += x
    P.wr(D + "vo.raw.wav", buf)
    i, tp = P.lufs(D + "vo.raw.wav")
    g = -16 - i
    lim = "alimiter=limit=0.82:attack=3:release=60:level=disabled"
    for o, _ in parts:
        P.run(["-i", o, "-af", f"volume={g}dB,{lim}", "-ar", str(P.SR), "-ac", "1", "-c:a", "pcm_s24le", o.replace(".raw.wav", ".wav")])
        os.remove(o)
    P.run(["-i", D + "vo.raw.wav", "-af", f"volume={g}dB,{lim}", "-ar", str(P.SR), "-ac", "1", "-c:a", "pcm_s24le", D + "vo.wav"])
    os.remove(D + "vo.raw.wav")
    fi, ftp = P.lufs(D + "vo.wav")
    J = dict(duration=round(t, 2), lufs=round(fi, 1), tp=round(ftp, 1), lines=timing)
    json.dump(J, open(D + "lines.json", "w"), ensure_ascii=False, indent=1)
    caps, gloss = captions_ml.build(J, {k: v for k, v in src.items() if k in ORDER}, D.rstrip("/"))
    json.dump(caps, open(f"{CAPS}{V}.json", "w"), ensure_ascii=False, indent=2)
    json.dump(gloss, open(f"{CAPS}{V}.en.json", "w"), ensure_ascii=False, indent=2)
    print("vo.wav", J["duration"], "s", J["lufs"], "LUFS", J["tp"], "TP;", len(caps), "caption words")
    for l in timing:
        print(l["id"], l["start"], l["end"], round(l["end"] - l["start"], 2), l["text"])


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "pilot":
        pilot()
    elif cmd == "takes":
        takes(sys.argv[2], sys.argv[3].split(",") if len(sys.argv) > 3 else None, int(sys.argv[4]) if len(sys.argv) > 4 else 1)
    elif cmd == "laughjudge":
        laughjudge()
    elif cmd == "post":
        post()
