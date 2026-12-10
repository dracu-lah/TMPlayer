import subprocess,glob,os,json,sys,post
PLAN={
"trailer":([0.2,5.05,10.6,16.6,23.6,29.6,34.6,41.1,49.1,53.3],60.0),
"short-04-wont-play":([0.1,3.5,9.0,14.0,18.5,23.0],27.0),
"short-05-how-it-works":([0.1,3.5,8.5,12.5,17.5],22.0),
"short-06-open-source":([0.1,2.0,6.5,11.0,14.5,18.0],22.0),
}
VO="callirrhoe"
CHAIN="highpass=f=80,deesser=i=0.35:m=0.5:f=0.5:s=o,acompressor=threshold=-20dB:ratio=2.5:attack=8:release=120:makeup=3,loudnorm=I=-16:TP=-1.5:LRA=7"
def run(v,voice="Callirrhoe",tempos=None):
    starts,total=PLAN[v]; segs=[]
    for i,f in enumerate(sorted(glob.glob(f"raw/{v}/{voice}/*.wav"))):
        o=f"seg/{v}_{voice}_{i:02d}.wav"
        af=post.E+",silenceremove=stop_periods=-1:stop_threshold=-45dB:stop_duration=0.15:stop_silence=0.3"
        t=(tempos or {}).get(i,1.0)
        if t!=1.0: af+=f",atempo={t}"
        subprocess.run(["ffmpeg","-y","-v","error","-i",f,"-af",af,"-ar","48000","-ac","1",o],check=True); segs.append(o)
    inputs=[];fl=[];tim=[]
    prev=-1
    for i,s in enumerate(segs):
        d=post.dur(s); st=max(starts[i],prev+0.15); prev=st+d; tim.append({"line":i,"start":round(st,2),"end":round(st+d,2)})
        inputs+=["-i",s]; fl.append(f"[{i}]adelay={int(st*1000)}[a{i}]")
    mix="".join(f"[a{i}]" for i in range(len(segs)))+f"amix=inputs={len(segs)}:normalize=0:duration=longest,apad=whole_dur={total},atrim=0:{total}[m]"
    raw=f"mix_{v}.wav"
    subprocess.run(["ffmpeg","-y","-v","error",*inputs,"-filter_complex",";".join(fl)+";"+mix,"-map","[m]","-ar","48000",raw],check=True)
    out=f"final_{v}.wav"
    subprocess.run(["ffmpeg","-y","-v","error","-i",raw,"-af",CHAIN,"-ar","48000","-c:a","pcm_s24le",out],check=True)
    return tim
if __name__=="__main__":
    v=sys.argv[1]; tempos=json.loads(sys.argv[2]) if len(sys.argv)>2 else {}
    tempos={int(k):x for k,x in tempos.items()}
    t=run(v,tempos=tempos); print(v,json.dumps(t))
