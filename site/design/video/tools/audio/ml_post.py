"""Post for the Malayalam family skit VO (style 06): pick the best take per line (back-transcription match, then
shortest), run the shared role chain, level each line, write vo-user/06-family-ml/<id>.wav, then build
src/styles/cues/06-family-ml.json plus the ml and en .srt in out/styles.
Usage: python3 ml_post.py   (needs takes.json from `ml_lines.py pick`)"""
import json, os, subprocess, sys
sys.path.insert(0, os.path.dirname(__file__))
from post_styles import line
from ml_lines import D, LINES

ROLE = {"appu": "you", "meenu": "you", "maman": "founder"}  # post chain roles (near dry)
TEMPO = float(os.environ.get("ML_TEMPO", "1.08"))
ROOT = os.path.join(os.path.dirname(__file__), "..", "..")
takes = json.load(open(D + "takes.json"))
picks = {}
for i, role, v, text, en, st in LINES:
    c = {n: x for n, x in takes.items() if n.startswith(i + "-") and x["dur"] < 9}
    best = max(c, key=lambda n: (round(c[n]["ratio"], 1), -c[n]["dur"]))
    tmp = D + f"{i}.pre.wav"
    line(D + f"takes/{best}.wav", ROLE[role], tmp)
    subprocess.run(["ffmpeg", "-y", "-v", "error", "-i", tmp, "-af", f"atempo={TEMPO},loudnorm=I=-19:TP=-2:LRA=7", "-ar", "48000", "-ac", "1", D + f"{i}.wav"], check=True)
    os.remove(tmp)
    d = float(subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", D + f"{i}.wav"], capture_output=True, text=True).stdout)
    picks[i] = dict(take=best, dur=round(d, 3), ratio=c[best]["ratio"])
    print(i, best, round(d, 2), round(c[best]["ratio"], 2))
json.dump(picks, open(D + "picks.json", "w"), indent=1)

# slots: each line follows the last; the popcorn line waits for the family to turn and the uncle to step in
at = {}
t = 1.0
for i, *_ in LINES:
    at[i] = round(t, 2)
    t += picks[i]["dur"] + {"L01": 0.45, "L02": 0.35, "L03": 2.5, "L04": 0}[i]
lines = [dict(id=i, role=role, at=at[i], file=f"{i}.wav", dur=picks[i]["dur"], text=text_cap, gloss=en)
         for (i, role, v, text, en, st), text_cap in zip(LINES, [l[3] for l in LINES])]
json.dump(dict(style="06-family-ml", note="at = video seconds where the line starts", lines=lines),
          open(os.path.join(ROOT, "src/styles/cues/06-family-ml.json"), "w"), ensure_ascii=False, indent=1)

def fmt(sec):
    ms = round(sec * 1000)
    return f"{ms // 3600000:02}:{ms % 3600000 // 60000:02}:{ms % 60000 // 1000:02},{ms % 1000:03}"
os.makedirs(os.path.join(ROOT, "out/styles"), exist_ok=True)
for lang, key in (("ml", "text"), ("en", "gloss")):
    with open(os.path.join(ROOT, f"out/styles/family-skit-{lang}.srt"), "w") as f:
        for n, l in enumerate(lines, 1):
            f.write(f"{n}\n{fmt(l['at'])} --> {fmt(l['at'] + l['dur'])}\n{l[key]}\n\n")
print("ok", [(l["id"], l["at"], round(l["at"] + l["dur"], 2)) for l in lines])
