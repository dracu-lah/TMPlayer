"""Tamil mass-intro reel (style 05): lines, TTS takes (Gemini), pick by transcript match.
Usage: eval "$(grep -E '^export GEMINI_API_KEY=' ~/.zshrc)"; python3 tamil_lines.py gen   (never prints the key)
Style goes in speech_metadata, never in the spoken text. Takes land in vo-user/05-tamil-mass/takes/."""
import os, sys, time
sys.path.insert(0, os.path.dirname(__file__))
D = "/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/05-tamil-mass/"
# id, spoken text (what TTS reads), caption text (Tamil), English line, style key
LINES = [
 ("L01", "டேய்... டெலிகிராம்ல வீடியோ இருக்கு.", "டெலிகிராம்ல வீடியோ இருக்கு...", "The video is in your Telegram.", "low"),
 ("L02", "ஆனா டிவில... ஓடமாட்டேங்குது.", "ஆனா டிவில ஓடமாட்டேங்குது.", "But on the TV, it will not play.", "low"),
 ("L03", "அப்போதான்... அவன் வந்தான்.", "அப்போதான்... அவன் வந்தான்.", "Then, he arrived.", "low"),
 ("L04", "டி எம் ப்ளேயர்!", "TMPlayer!", "TMPlayer!", "shout"),
 ("L05", "ரிமோட் எடு. சாட் ஓப்பன் பண்ணு. வீடியோ ஓடும்!", "ரிமோட் எடு. சாட் ஓப்பன் பண்ணு. வீடியோ ஓடும்!", "Pick up the remote. Open the chat. It plays.", "mid"),
 ("L06", "உன் சாட்ல இருக்கற வீடியோ... இனி பெரிய ஸ்கிரீன்ல!", "உன் சாட் வீடியோ... இனி பெரிய ஸ்கிரீன்ல!", "Videos from your own chats, now on the big screen.", "mid"),
 ("L07", "இதான்டா மாஸ்!", "இதான்டா மாஸ்!", "That is mass!", "shout"),
 ("L08", "கமெண்ட் பண்ணு... டி எம் ப்ளேயர். லிங்க் அனுப்பறேன்.", "கமெண்ட் பண்ணு: TMPLAYER", "Comment TMPLAYER and we will send the link.", "mid"),
]
STYLE = {
 "low": "Deep, slow, gravelly Chennai Tamil narrator, calm menace and swagger, heavy pauses at the dots, like the build before a mass hero entry, never shouting, colloquial Tamil",
 "shout": "Deep confident Chennai Tamil hero voice, one loud proud punch line, strong and short, crowd-pleasing swagger, colloquial Tamil",
 "mid": "Confident Chennai street Tamil narrator, energetic and proud, quick and punchy, a smile in the voice, colloquial Tamil, not an announcer",
}
VOICES = ["Charon"]
PACE = 21  # seconds between calls: the free tier allows 3 TTS requests a minute
if __name__ == "__main__":
    from tts2 import tts
    for i, t, c, e, k in LINES:
        for v in VOICES:
            for n in (1, 2):
                if not os.path.exists(f"{D}takes/{i}-{v}-{n}.wav"):
                    time.sleep(PACE)
                for attempt in range(4):
                    try:
                        ok = tts(t, v, STYLE[k], f"{D}takes/{i}-{v}-{n}.wav"); break
                    except Exception:
                        time.sleep(65)  # rate limit window
                else:
                    ok = False
                print(i, v, n, "ok" if ok else "NO AUDIO", flush=True)


def tts_gc(text, voice, style, out, model):
    """Fallback through generateContent on another TTS model (own daily quota). Style is a prompt prefix."""
    import base64, json, urllib.request, wave
    body = {"contents": [{"parts": [{"text": f"Say this in Tamil, delivery: {style}. Text: {text}"}]}],
            "generationConfig": {"responseModalities": ["AUDIO"], "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": voice}}}}}
    req = urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent", json.dumps(body).encode(),
                                 {"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]})
    r = json.load(urllib.request.urlopen(req, timeout=120))
    pcm = base64.b64decode(r["candidates"][0]["content"]["parts"][0]["inlineData"]["data"])
    with wave.open(out, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000); w.writeframes(pcm)
