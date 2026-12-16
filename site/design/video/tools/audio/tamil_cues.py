"""Builds src/styles/cues/05-tamil-mass.json and the Tamil and English .srt from picks.json + the slot times below.
Usage: python3 tools/audio/tamil_cues.py   (run after tamil_post.py). Fails if a line overruns the next slot."""
import json, os, sys
sys.path.insert(0, os.path.dirname(__file__))
from tamil_lines import D, LINES

# L03 ("then he arrived") is cut: the model reads it too slowly for the 9 s build; the riser and the push say it
SLOTS = {"L01": 0.4, "L02": 4.6, "L04": 9.08, "L05": 10.95, "L06": 15.6, "L07": 19.2, "L08": 22.4}
ROLE = {"low": "low", "shout": "shout", "mid": "mid"}
picks = json.load(open(D + "picks.json"))
ROOT = os.path.join(os.path.dirname(__file__), "..", "..")
lines = []
for i, text, cap, en, k in LINES:
    if i not in SLOTS:
        continue
    lines.append(dict(id=i, role=ROLE[k], at=SLOTS[i], file=f"{i}.wav", dur=picks[i]["dur"], text=cap, gloss=en))
for a, b in zip(lines, lines[1:]):
    if a["at"] + a["dur"] > b["at"] - 0.05:
        sys.exit(f"{a['id']} ends {a['at'] + a['dur']:.2f} after {b['id']} starts {b['at']}")
json.dump(dict(style="05-tamil-mass", note="at = video seconds where the line starts; role drives the caption size", lines=lines),
          open(os.path.join(ROOT, "src/styles/cues/05-tamil-mass.json"), "w"), ensure_ascii=False, indent=1)


def fmt(sec):
    ms = round(sec * 1000)
    return f"{ms // 3600000:02}:{ms % 3600000 // 60000:02}:{ms % 60000 // 1000:02},{ms % 1000:03}"


os.makedirs(os.path.join(ROOT, "out/styles"), exist_ok=True)
for lang, key in (("ta", "text"), ("en", "gloss")):
    with open(os.path.join(ROOT, f"out/styles/tamil-mass-{lang}.srt"), "w") as f:
        for n, l in enumerate(lines, 1):
            f.write(f"{n}\n{fmt(l['at'])} --> {fmt(l['at'] + l['dur'])}\n{l[key]}\n\n")
print("ok", [(l["id"], l["at"], round(l["at"] + l["dur"], 2)) for l in lines])
