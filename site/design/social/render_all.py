import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build import *
import numpy as np
retint("post-02-downloads/illustration-raw.png", "post-02-downloads/illustration.png")
R=[]
def r(*a, **k): R.append((render(*a, **k), k.get("art_top"), k.get("art_size"), k.get("art"), a))
sub2="Free and open source, on TV, phone, computer and web."
r("post-02-downloads","post","33,000+ downloads.<br><span>Thank you.</span>",sub2,"illustration.png",art_top=450,art_size=840)
r("post-02-downloads","story","33,000+ downloads.<br><span>Thank you.</span>",sub2,"illustration.png",art_top=700,art_size=900,h=1920,brand_top=270,h1_top=380,sub_top=600,pill_bottom=340)
r("post-03-platforms","post","One player.<br><span>Every screen.</span>","Android TV, Fire TV, Android, iPhone, iPad, Windows, macOS, Linux and web.","illustration.png",art_top=470,art_size=860)
d4="post-04-wont-play"
r(d4,"slide-1","Telegram video<br>won't play?","<b>Start with what you see.</b> A few symptoms cover almost every case, and each has its own cause. Swipe.","s1.png",art_top=500,art_size=820,h1_size=84,sub_top=380,counter="1/5")
r(d4,"slide-2","Black screen,<br><span>sound plays.</span>","The picture is often HEVC (H.265), which the device or browser cannot decode.","s2.png",art_top=500,art_size=820,h1_size=84,sub_top=380,counter="2/5")
r(d4,"slide-3","No sound,<br><span>picture plays.</span>","The soundtrack is usually Dolby Digital (AC-3), E-AC-3 or DTS, which many browsers and phones cannot decode.","s3.png",art_top=500,art_size=820,h1_size=84,sub_top=380,counter="3/5")
r(d4,"slide-4","Can't be<br><span>played here.</span>","Browsers do not play the MKV container, so Telegram Web offers the file as a download. The video itself is fine.","s4.png",art_top=500,art_size=820,h1_size=84,sub_top=380,counter="4/5")
r(d4,"slide-5","TMPlayer<br><span>plays them.</span>","MKV, HEVC and Dolby or DTS sound, with no converting.<br><b>Guide at tmplayer.org/guides</b>","s5.png",art_top=500,art_size=820,h1_size=84,sub_top=380,counter="5/5")
d5="post-05-how-it-works"
r(d5,"slide-1","How<br><span>it works.</span>","Three steps, from sign in to play.","cover.png",art_top=470,art_size=860,counter="1/4")
r(d5,"slide-2","Sign in with your<br><span>Telegram account.</span>","<b>Step 1.</b> Scan a QR code from your phone, or use your phone number.","s1.png",art_top=500,art_size=820,h1_size=76,sub_top=370,counter="2/4")
r(d5,"slide-3","Pick<br><span>a chat.</span>","<b>Step 2.</b> Open a chat or channel with videos in it. TMPlayer lists them for you.","s2.png",art_top=500,art_size=820,sub_top=400,counter="3/4")
r(d5,"slide-4","Press play,<br><span>on any screen.</span>","<b>Step 3.</b> TV, phone, computer or web. The video starts while it is still arriving.","s3.png",art_top=500,art_size=820,sub_top=400,counter="4/4")
r("post-06-open-source","post","Free. Open source.<br><span>Private.</span>","GPL-3.0 licence<br>No account with us<br>No ads of our own<br>13 languages<br>282 stars on GitHub","illustration.png",art_top=560,art_size=780,sub_size=34)
for out,top,size,art,a in R:
    if top is None: continue
    left=(1080-size)//2
    print(os.path.relpath(out,HERE), "seam", seam(out,left,top,size))
