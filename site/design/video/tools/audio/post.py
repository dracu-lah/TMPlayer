import subprocess,glob,os,sys
E="silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.03,areverse,silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.03,areverse"
def dur(f): return float(subprocess.check_output(["ffprobe","-v","error","-show_entries","format=duration","-of","csv=p=0",f]))
def build(v,vo,pause=0.30,gap=0.35,tempo=1.0,out=None):
    os.makedirs("seg",exist_ok=True); segs=[];ts=[];t=0
    for f in sorted(glob.glob(f"raw/{v}/{vo}/*.wav")):
        o=f"seg/{v}_{vo}_{os.path.basename(f)}"
        af=E+f",silenceremove=stop_periods=-1:stop_threshold=-45dB:stop_duration=0.15:stop_silence={pause}"
        if tempo!=1: af+=f",atempo={tempo}"
        subprocess.run(["ffmpeg","-y","-v","error","-i",f,"-af",af,"-ar","48000","-ac","1",o],check=True); segs.append(o)
    with open("seg/list.txt","w") as l:
        sil="seg/gap.wav"; subprocess.run(["ffmpeg","-y","-v","error","-f","lavfi","-i",f"anullsrc=r=48000:cl=mono","-t",str(gap),sil])
        for i,s in enumerate(segs):
            ts.append((round(t,2),round(t+dur(s),2))); t+=dur(s)+gap
            l.write(f"file '{os.path.abspath(s)}'\n"); 
            if i<len(segs)-1: l.write(f"file '{os.path.abspath(sil)}'\n")
    subprocess.run(["ffmpeg","-y","-v","error","-f","concat","-safe","0","-i","seg/list.txt","-c","copy",out or f"full_{v}_{vo}.wav"],check=True)
    return ts, t-gap
if __name__=="__main__":
    for v in sorted(os.listdir("raw")):
        for vo in sorted(os.listdir("raw/"+v)):
            ts,t=build(v,vo,out=f"full_{v}_{vo}.wav"); print(v,vo,round(t,1))
