"""Post for the Tamil reel VO: pick the best take per line (transcript match, then shortest), run the shared
role chain (post_styles.line, role "boss"), level each line (shout lines +3 dB), write vo-user/05-tamil-mass/<id>.wav
and print the durations so the cue times in src/styles/cues/05-tamil-mass.json can be set.
Usage: python3 tamil_post.py   (needs takes.json from the transcript pass)"""
import json, os, subprocess, sys
sys.path.insert(0, os.path.dirname(__file__))
from post_styles import line, wr, rd
from tamil_lines import D, LINES

TEMPO = 1.25  # the model reads slowly (5 words in 4.9 s); 1.25x keeps the weight and fits the build
takes = json.load(open(D + "takes.json"))
out = {}
for i, text, cap, en, k in LINES:
    cands = {n: v for n, v in takes.items() if n.startswith(i + "-") and "Algenib" not in n and v["dur"] < 8}
    if not cands:
        print(i, "no takes"); continue
    best = max(cands, key=lambda n: (round(cands[n]["ratio"], 1), -cands[n]["dur"]))
    raw = D + f"takes/{best}.wav"
    tmp = D + f"{i}.pre.wav"
    dur = line(raw, "boss", tmp)
    lufs = -16 if k == "shout" else -19
    subprocess.run(["ffmpeg", "-y", "-v", "error", "-i", tmp, "-af", f"atempo={TEMPO},loudnorm=I={lufs}:TP=-2:LRA=7", "-ar", "48000", "-ac", "1", D + f"{i}.wav"], check=True)
    os.remove(tmp)
    d = float(subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", D + f"{i}.wav"], capture_output=True, text=True).stdout)
    out[i] = dict(take=best, dur=round(d, 3), ratio=cands[best]["ratio"], tr=cands[best]["tr"])
    print(i, best, round(d, 2), cands[best]["ratio"])
json.dump(out, open(D + "picks.json", "w"), ensure_ascii=False, indent=1)
