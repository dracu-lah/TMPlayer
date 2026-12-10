import sys,os,subprocess,tempfile,shutil
HERE=os.path.dirname(os.path.abspath(__file__))+"/banners"
CFG={ # name: (W,H,s,ox,oy)
 "youtube-2560x1440":(2560,1440,1,507,508),
 "x-1500x500":(1500,500,0.82,116,10),
 "mastodon-1500x500":(1500,500,0.82,116,10),
 "bluesky-3000x1000":(3000,1000,1.64,232,20),
 "facebook-1640x624":(1640,624,0.85,163,132),
}
CSS="""@font-face{font-family:GSF;font-weight:400;src:url(../fonts/gsf1.ttf)}
@font-face{font-family:GSF;font-weight:600;src:url(../fonts/gsf2.ttf)}
@font-face{font-family:GSF;font-weight:700;src:url(../fonts/gsf3.ttf)}
*{margin:0;box-sizing:border-box}
body{background:#ADE1F6;font-family:GSF,sans-serif;color:#001F28;position:relative;overflow:hidden}
.stage{position:absolute;width:1546px;height:423px;transform-origin:0 0}
.brand{position:absolute;left:40px;top:62px;display:flex;align-items:center;gap:20px;font-weight:700;font-size:48px;color:#00677F}
.brand img{width:76px;height:76px;border-radius:19px}
h1{position:absolute;left:40px;top:160px;width:860px;font-size:66px;line-height:1.04;font-weight:700;letter-spacing:-1px}
h1 span{color:#00677F}
.small{position:absolute;left:40px;top:322px;font-size:30px;font-weight:600;color:#00677F}
.art{position:absolute;left:916px;top:-122px;width:640px;height:640px;-webkit-mask-image:linear-gradient(to right,transparent,#000 80px,#000 560px,transparent),linear-gradient(to bottom,transparent,#000 80px,#000 560px,transparent);-webkit-mask-composite:source-in;mask-composite:intersect}
"""
def shot(html,out,W,H):
    prof=tempfile.mkdtemp()
    p=subprocess.Popen(["chromium-browser","--headless=new","--disable-gpu","--no-sandbox","--hide-scrollbars",f"--user-data-dir={prof}",f"--window-size={W},{H}",f"--screenshot={out}","--virtual-time-budget=6000","file://"+html],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,start_new_session=True)
    try:p.wait(timeout=120)
    except subprocess.TimeoutExpired: os.killpg(p.pid,9)
    shutil.rmtree(prof,ignore_errors=True)
for n,(W,H,s,ox,oy) in CFG.items():
    html=f"""<!doctype html><meta charset="utf-8"><style>{CSS}body{{width:{W}px;height:{H}px}}.stage{{left:{ox}px;top:{oy}px;transform:scale({s})}}</style>
<div class="stage"><div class="brand"><img src="../../../public/icon-512.png" alt="">TMPlayer</div>
<h1>Your Telegram videos,<br><span>on every screen.</span></h1>
<div class="small">Free and open source &middot; tmplayer.org</div>
<img class="art" src="art.png" alt=""></div>"""
    open(f"{HERE}/{n}.html","w").write(html)
    shot(f"{HERE}/{n}.html",f"{HERE}/{n}.png",W,H)
    print(n,os.path.getsize(f"{HERE}/{n}.png")/1e6)
# preview with crop boxes
h=f"""<!doctype html><meta charset="utf-8"><style>body{{margin:0;width:1280px;height:720px;position:relative;font:14px sans-serif}}img{{width:1280px;height:720px}}
.b{{position:absolute;border:3px solid;color:#fff}}.b i{{position:absolute;left:4px;top:2px;font-style:normal;font-weight:700;background:#000a;padding:1px 6px}}</style>
<img src="youtube-2560x1440.png">
<div class="b" style="left:0;top:0;width:1274px;height:714px;border-color:#e5262b"><i style="background:#e5262b">TV 2560x1440</i></div>
<div class="b" style="left:0;top:254px;width:1274px;height:208px;border-color:#ff7a1a"><i style="top:auto;bottom:2px;background:#ff7a1a">Desktop 2560x423</i></div>
<div class="b" style="left:253px;top:254px;width:773px;height:208px;border-color:#12a150"><i style="top:auto;bottom:2px;left:auto;right:4px;background:#12a150">Mobile/safe 1546x423</i></div>"""
open(f"{HERE}/preview-youtube.html","w").write(h)
shot(f"{HERE}/preview-youtube.html",f"{HERE}/preview-youtube.png",1280,720)
