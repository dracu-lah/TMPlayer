import os,sys,json,base64,re,urllib.request,urllib.error,wave,time
KEY=os.environ["GEMINI_API_KEY"]
MODEL="gemini-3.8-flash-tts"
S="/home/dracu/projects/personal/TMPlayer/site/design/video/scripts/"
DIR={
"trailer":"Warm, friendly, neutral English accent, a person showing a friend something useful. Relaxed pace, about 135 words a minute, smile in the voice, light emphasis on the step words (scan, pick, play). Not salesy, no announcer voice. Natural, slightly imperfect, conversational delivery.",
"short-04-wont-play":"Friendly, neutral warm English, like helping a friend fix something, a little playful on the questions, speaking briskly at a quick conversational pace about 135 words a minute. Natural, conversational.",
"short-05-how-it-works":"Warm, upbeat, neutral English, a friend explaining three easy steps, relaxed and clear, about 130 words a minute, a light lift on One, Two, Three. Natural, conversational.",
"short-06-open-source":"Calm, warm, neutral English, sincere and steady, a little slower, about 125 words a minute; the first three words short and separate. Natural, conversational.",
}
STYLE={
"trailer":"warm, friendly, relaxed, smile in the voice, a person showing a friend something useful, not salesy, no announcer voice, about 135 words a minute",
"short-04-wont-play":"friendly and warm, like helping a friend fix something, a little playful on the questions, speaking briskly at a quick conversational pace",
"short-05-how-it-works":"warm, upbeat, a friend explaining three easy steps, relaxed and clear, a light lift on One, Two, Three",
"short-06-open-source":"calm, warm, sincere and steady, steady but at a quick conversational pace, speaking rapidly, the first three words short and separate",
}
FILES={"trailer":"trailer.md","short-04-wont-play":"short-04-wont-play.md","short-05-how-it-works":"short-05-how-it-works.md","short-06-open-source":"short-06-open-source.md"}
def lines(v):
    t=open(S+FILES[v]).read()
    blocks=re.findall(r"```\n(.*?)```",t,re.S)
    return [l for l in blocks[-1].strip().split("\n") if l.strip()]
def spoken(l):
    l=l.replace("(beat)","<short pause>").replace("(pause)","<long pause>")
    for a,b in [("TMPlayer","T M Player"),("HEVC","H E V C"),("MKV","M K V"),("DTS","D T S"),("GPL","G P L")]: l=l.replace(a,b)
    return re.sub(r"\s+"," ",l)
def tts(v,voice,i,line,out):
    if os.path.exists(out): return
    body={"model":MODEL,"input":[{"type":"user_input","content":[{"type":"text","text":spoken(line),"annotations":[{"type":"speech_metadata","speaker":"A","style":STYLE[v]}]}]}],"generation_config":{"speech_config":{"speakers":[{"speaker":"A","voice":voice},{"speaker":"B","voice":"Achird" if voice!="Achird" else "Sulafat"}]}}}
    req=urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/interactions",json.dumps(body).encode(),{"Content-Type":"application/json","x-goog-api-key":KEY})
    for a in range(3):
        try:
            r=json.load(urllib.request.urlopen(req,timeout=120)); break
        except urllib.error.HTTPError as e:
            print("HTTP",e.code,e.read()[:200].decode(),file=sys.stderr); time.sleep(5)
            if a==2: raise
    def find(o):
        if isinstance(o,dict):
            if "data" in o and "mime_type" in o: return o["data"]
            for x in o.values():
                f=find(x)
                if f: return f
        if isinstance(o,list):
            for x in o:
                f=find(x)
                if f: return f
    pcm=base64.b64decode(find(r))
    if pcm[:4]==b"RIFF": open(out,"wb").write(pcm)
    else:
        with wave.open(out,"wb") as w: w.setnchannels(1);w.setsampwidth(2);w.setframerate(24000);w.writeframes(pcm)
if __name__=="__main__":
    from concurrent.futures import ThreadPoolExecutor
    voices=sys.argv[1].split(","); vids=sys.argv[2].split(","); jobs=[]
    for v in vids:
        for vo in voices:
            d=f"raw/{v}/{vo}"; os.makedirs(d,exist_ok=True)
            for i,l in enumerate(lines(v)): jobs.append((v,vo,i,l,f"{d}/{i:02d}.wav"))
    with ThreadPoolExecutor(4) as ex: list(ex.map(lambda j: tts(*j),jobs))
    print("done")
