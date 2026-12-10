"""Gemini TTS for the style videos: one line, one voice, one style, N takes.
Usage as module: from tts2 import tts, transcribe; style goes in speech_metadata (never in the text)."""
import os,sys,json,base64,urllib.request,urllib.error,wave,time
KEY=os.environ["GEMINI_API_KEY"]
MODEL="gemini-3.8-flash-tts"
def _find(o):
    if isinstance(o,dict):
        if "data" in o and "mime_type" in o: return o["data"]
        for x in o.values():
            f=_find(x)
            if f: return f
    if isinstance(o,list):
        for x in o:
            f=_find(x)
            if f: return f
def tts(text,voice,style,out):
    """Writes a 24 kHz mono wav to out. Retries 3x on HTTP errors. Returns False if no audio came back."""
    if os.path.exists(out): return True
    body={"model":MODEL,"input":[{"type":"user_input","content":[{"type":"text","text":text,"annotations":[{"type":"speech_metadata","speaker":"A","style":style}]}]}],"generation_config":{"speech_config":{"speakers":[{"speaker":"A","voice":voice},{"speaker":"B","voice":"Achird" if voice!="Achird" else "Sulafat"}]}}}
    req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/interactions",json.dumps(body).encode(),{"Content-Type":"application/json","x-goog-api-key":KEY})
    for a in range(3):
        try:
            r=json.load(urllib.request.urlopen(req,timeout=120)); break
        except urllib.error.HTTPError as e:
            print("HTTP",e.code,e.read()[:200].decode(),file=sys.stderr); time.sleep(5)
            if a==2: raise
    d=_find(r)
    if not d: return False
    pcm=base64.b64decode(d)
    if pcm[:4]==b"RIFF": open(out,"wb").write(pcm)
    else:
        with wave.open(out,"wb") as w: w.setnchannels(1);w.setsampwidth(2);w.setframerate(24000);w.writeframes(pcm)
    return True
def transcribe(wav,lang="Malayalam"):
    """Verbatim transcript of a take through Gemini, in the language's own script."""
    parts=[{"inlineData":{"mimeType":"audio/wav","data":base64.b64encode(open(wav,"rb").read()).decode()}},{"text":f"Transcribe this {lang} audio exactly as spoken, in the {lang} script (no translation, no commentary). Output only the transcript."}]
    req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",json.dumps({"contents":[{"parts":parts}]}).encode(),{"Content-Type":"application/json","x-goog-api-key":KEY})
    for a in range(3):
        try: return json.load(urllib.request.urlopen(req,timeout=120))["candidates"][0]["content"]["parts"][0]["text"].strip()
        except Exception as e:
            print("transcribe",e,file=sys.stderr); time.sleep(4)
    return ""
