"""Post chain for the style VOs. python3 post_styles.py <style> [pick.json]
Per line: trim, high-pass, light compression, role EQ/pitch, small room reverb (numpy IR), role level.
Then stitch with small gaps, measure, one gain so the stitched VO is -16 LUFS (TP <= -1.5), same gain on the line files.
Outputs vo-user/<style>/<id>.wav (48 kHz mono 24 bit), vo.wav, lines.json (start/end seconds in vo.wav)."""
import os,sys,json,subprocess,wave,re,hashlib
import numpy as np
from styles_lines import *
ROOT="/home/dracu/projects/personal/TMPlayer/site/design/video/public/audio/vo-user/"
SR=48000
# role: (pitch semitones, highpass Hz, lowpass Hz, room rt60 s, wet 0..1, level dB)
ROLEFX={"boss":(0,85,None,0.28,0.13,0.0),"boss2":(-1,70,None,0.3,0.14,0.0),"boss2laugh":(0,70,None,0.3,0.16,0.0),"rival":(0,100,None,0.28,0.13,-1.0),"amma":(0,130,7000,0.6,0.30,-3.5),
"achan":(0,90,9000,0.4,0.18,-2.0),"you":(0,90,None,0.25,0.08,-1.0),"founder":(0,80,None,0.2,0.06,0.0)}
# extra EQ per role: boss2 (lion boss, video 01) gets chest resonance and a slightly softer top
EQ={"boss2":"equalizer=f=140:t=q:w=1.1:g=3.5,equalizer=f=320:t=q:w=1.5:g=-1.5,equalizer=f=3500:t=q:w=1.2:g=-1.5"}
EQ["boss2laugh"]=EQ["boss2"]  # the laugh is not pitch shifted: -1.5 st made it phasey
def run(a): subprocess.run(["ffmpeg","-y","-v","error"]+a,check=True)
def rd(f):
    with wave.open(f) as w: x=np.frombuffer(w.readframes(w.getnframes()),dtype=np.int16).astype(np.float32)/32768
    return x
def wr(f,x):
    x=np.clip(x,-1,1); 
    with wave.open(f,"wb") as w: w.setnchannels(1);w.setsampwidth(2);w.setframerate(SR);w.writeframes((x*32767).astype(np.int16).tobytes())
def ir(rt,seed):
    r=np.random.default_rng(seed); n=int(SR*rt*1.2); t=np.arange(n)/SR
    h=r.standard_normal(n)*np.exp(-6.9*t/rt)
    for d,g in [(0.011,0.6),(0.019,0.45),(0.031,0.35)]: h[int(d*SR)]+=g*3     # a few early reflections
    h[:int(0.004*SR)]=0; return (h/np.sqrt((h**2).sum())).astype(np.float32)
def conv(x,h):
    n=len(x)+len(h); N=1<<(n-1).bit_length(); return np.fft.irfft(np.fft.rfft(x,N)*np.fft.rfft(h,N),N)[:n].astype(np.float32)
def lufs(f):
    o=subprocess.run(["ffmpeg","-nostats","-i",f,"-af","loudnorm=I=-16:TP=-1.5:print_format=json","-f","null","-"],capture_output=True,text=True).stderr
    j=json.loads(o[o.rindex("{"):o.rindex("}")+1]); return float(j["input_i"]),float(j["input_tp"])
def line(src,role,out):
    p,hp,lp,rt,wet,lv=ROLEFX[role]
    af=[f"highpass=f={hp}",f"silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.05,areverse,silenceremove=start_periods=1:start_threshold=-48dB:start_silence=0.05,areverse",
        "silenceremove=stop_periods=-1:stop_threshold=-45dB:stop_duration=0.25:stop_silence=0.5","deesser=i=0.3"]
    if lp: af.append(f"lowpass=f={lp}")
    if p: af.append(f"rubberband=pitch={2**(p/12):.5f}:formant=preserved:pitchq=quality:transients=smooth:window=long")
    if role in EQ: af.append(EQ[role])
    af.append("acompressor=threshold=-22dB:ratio=2:attack=12:release=140:makeup=2")
    tmp=out+".tmp.wav"; run(["-i",src,"-af",",".join(af),"-ar",str(SR),"-ac","1",tmp])
    x=rd(tmp); os.remove(tmp)
    y=np.concatenate([x,np.zeros(int(SR*rt*0.9),np.float32)])
    wetx=conv(x,ir(rt,int(hashlib.md5(role.encode()).hexdigest()[:6],16)))[:len(y)]
    z=(1-wet*0.5)*y+wet*np.pad(wetx,(0,len(y)-len(wetx)))*1.0
    e=np.abs(z); idx=np.where(e>10**(-52/20))[0]; z=z[:idx[-1]+int(0.02*SR)]
    z=z*10**(lv/20); k=int(0.01*SR); z[:k]*=np.linspace(0,1,k); z[-k:]*=np.linspace(1,0,k)
    wr(out,z); return len(z)/SR
if __name__=="__main__":
    v=sys.argv[1]; pick=json.load(open(sys.argv[2])) if len(sys.argv)>2 else json.load(open(f"{ROOT}{v}/picks.json"))
    d=f"{ROOT}{v}/"; L=lines(v); parts=[]; t=0; timing=[]; rng=np.random.default_rng(7)
    for i,l in enumerate(L):
        role=ROLE[v][l["id"]]; o=f"{d}{l['id']}.raw.wav"; du=line(pick[l["id"]],role,o)
        gap=0.0 if i==0 else float(rng.uniform(0.26,0.42)); t+=gap
        timing.append(dict(id=l["id"],role=role,start=round(t,3),end=round(t+du,3),text=clean(l["text"]),gloss=l["gloss"])); parts.append((o,t)); t+=du
    buf=np.zeros(int((t+0.3)*SR),np.float32)
    for o,s in parts: x=rd(o); buf[int(s*SR):int(s*SR)+len(x)]+=x
    wr(d+"vo.raw.wav",buf); i,tp=lufs(d+"vo.raw.wav"); g=-16-i
    LIM="alimiter=limit=0.82:attack=3:release=60:level=disabled"
    print(v,f"stitched {t:.1f}s lufs {i:.1f} gain {g:+.1f} dB tp {tp+g:.1f}")
    for o,s in parts:
        run(["-i",o,"-af",f"volume={g}dB,{LIM}","-ar",str(SR),"-ac","1","-c:a","pcm_s24le",o.replace(".raw.wav",".wav")]); os.remove(o)
    run(["-i",d+"vo.raw.wav","-af",f"volume={g}dB,{LIM}","-ar",str(SR),"-ac","1","-c:a","pcm_s24le",d+"vo.wav"]); os.remove(d+"vo.raw.wav")
    fi,ftp=lufs(d+"vo.wav"); json.dump(dict(duration=round(t,2),lufs=round(fi,1),tp=round(ftp,1),lines=timing),open(d+"lines.json","w"),ensure_ascii=False,indent=1)
    print("final",round(fi,1),"LUFS",round(ftp,1),"TP")
