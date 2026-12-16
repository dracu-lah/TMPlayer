"""Malayalam family skit reel (style 06): lines, Gemini TTS takes, back-transcription pick.
Usage: eval "$(grep -E '^export GEMINI_API_KEY=' ~/.zshrc)"; python3 ml_lines.py gen|pick   (never prints the key)
Style goes in speech_metadata, never in the spoken text. Takes land in vo-user/06-family-ml/takes/."""
import difflib, json, os, sys, time
sys.path.insert(0, os.path.dirname(__file__))
D = "/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/06-family-ml/"
# id, role, voice, spoken text, English gloss, style
LINES = [
 ("L01", "appu", "Puck", "ഡാ, മാമൻ ഒരു കിടിലൻ ആപ്പ് കണ്ടുപിടിച്ചു! നമ്മുടെ ടെലിഗ്രാം വീഡിയോസ് ടിവിയിൽ കാണാം!", "Hey, Maman found a brilliant app! We can watch our Telegram videos on the TV!",
  "Excited Kerala schoolboy of ten, bursting with news, quick, bright, a little breathless, colloquial Malayalam"),
 ("L02", "meenu", "Leda", "ഓഹോ! ഇതിന് വേറെ വല്ല കഴിവും ഉണ്ടോ?", "Oho! Does it have any other talents?",
  "Sceptical Kerala teenage girl, teasing, one eyebrow up, dry, colloquial Malayalam"),
 ("L03", "appu", "Puck", "ഇത് ടി എം പ്ലെയർ അല്ലേ? എന്റെ മാമൻ ഉണ്ടാക്കിയ ആപ്പാ!", "This is TM Player, right? My Maman made this app!",
  "Proud Kerala schoolboy of ten, chest out, showing off, bright and quick, colloquial Malayalam"),
 ("L04", "maman", "Achird", "പോപ്കോൺ വേണോ?", "Want popcorn?",
  "Deadpan young Kerala uncle, calm, casual, a hint of pride, very short, colloquial Malayalam"),
]
PACE = 21
def gen():
    from tts2 import tts
    for i, role, v, t, e, st in LINES:
        for n in (1, 2):
            out = f"{D}takes/{i}-{v}-{n}.wav"
            if os.path.exists(out): continue
            time.sleep(PACE)
            for a in range(4):
                try: ok = tts(t, v, st, out); break
                except Exception: time.sleep(65)
            else: ok = False
            print(i, v, n, "ok" if ok else "NO AUDIO", flush=True)
def pick():
    from tts2 import transcribe
    import subprocess
    res = {}
    for f in sorted(os.listdir(D + "takes")):
        i = f[:3]; text = next(l[3] for l in LINES if l[0] == i)
        tr = transcribe(D + "takes/" + f)
        dur = float(subprocess.run(["ffprobe","-v","error","-show_entries","format=duration","-of","csv=p=0",D+"takes/"+f],capture_output=True,text=True).stdout)
        res[f[:-4]] = dict(tr=tr, dur=dur, ratio=difflib.SequenceMatcher(None, text.replace(" ",""), tr.replace(" ","")).ratio())
        print(f, round(dur,2), round(res[f[:-4]]["ratio"],2), tr, flush=True)
        time.sleep(4)
    json.dump(res, open(D + "takes.json", "w"), ensure_ascii=False, indent=1)
if __name__ == "__main__":
    {"gen": gen, "pick": pick}[sys.argv[1]]()
