import sys, os
from concurrent.futures import ThreadPoolExecutor
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build import *
S = {
 "post-03-platforms/illustration": "a family of chunky toy screens standing together: a large rounded cream (#F4EFE6) television with a dark ink (#0D0E10) screen showing a glossy sky blue (#79D0F5) play triangle in the middle, a toy laptop on the left in front, a toy tablet leaning on the right, and a small toy phone at the front, each with a dark screen and a small glossy play triangle, bodies in cream and deep teal (#00677F). Only these four devices.",
 "post-04-wont-play/s1": "a chunky toy computer monitor with a cream (#F4EFE6) body and a dark ink (#0D0E10) screen showing a glossy sky blue (#79D0F5) play triangle, with a large glossy warm sun (#FFB800) rounded triangular warning badge with a simple white exclamation mark shape pinned to its top right corner. Only these objects.",
 "post-04-wont-play/s2": "a chunky toy television with a cream (#F4EFE6) body and a completely black glossy ink (#0D0E10) blank screen with no picture and no play symbol, and standing beside it a small chunky toy deep teal (#00677F) speaker box with a glossy sky blue (#79D0F5) audio level meter of three straight vertical rounded bars of different heights on its front. No curved lines, no arcs, no waves. Only these objects.",
 "post-04-wont-play/s3": "a chunky toy television with a cream (#F4EFE6) body and a dark ink (#0D0E10) screen showing a glossy sky blue (#79D0F5) play triangle, and next to it a chunky toy loudspeaker in deep teal (#00677F) with a glossy orange (#FF7A1A) circle-with-a-diagonal-slash badge on it meaning muted. Only these objects.",
 "post-04-wont-play/s4": "a chunky toy browser window with a cream (#F4EFE6) frame, three tiny round dots on its top bar, and a dark ink (#0D0E10) page area holding a glossy sky blue (#79D0F5) play triangle, with a glossy red (#E5262B) round badge showing a white cross on its corner meaning blocked. Only these objects.",
 "post-04-wont-play/s5": "a chunky toy television with a rounded cream (#F4EFE6) body and a dark ink (#0D0E10) screen showing one large glossy sky blue (#79D0F5) play triangle, standing on two small round feet, with a glossy green (#12A150) round badge with a white check mark on its top right corner. Only these objects.",
 "post-05-how-it-works/cover": "one big chunky glossy deep teal (#00677F) rounded square tile with a large glossy white play triangle embossed in the middle, and a small glossy sky blue (#79D0F5) toy slider bar below the triangle with a round white knob. Only these objects.",
 "post-05-how-it-works/s1": "a chunky toy smartphone upright with a deep teal (#00677F) body and a cream (#F4EFE6) screen showing a bold square glossy dark ink (#0D0E10) QR-code-like pattern of chunky square blocks, and a small glossy warm sun (#FFB800) toy key beside it. Only these objects.",
 "post-05-how-it-works/s2": "a stack of three rounded toy chat bubbles (white, sky blue #79D0F5, cream #F4EFE6) slightly overlapping, the front one slightly raised and highlighted with a deep teal (#00677F) outline ring, holding a small glossy play triangle. Only these objects.",
 "post-05-how-it-works/s3": "a chunky toy television with a rounded cream (#F4EFE6) body and a dark ink (#0D0E10) screen showing one large glossy sky blue (#79D0F5) play triangle, and a small deep teal (#00677F) toy smartphone and a toy laptop beside it also with play triangles, all together. Only these objects.",
 "post-06-open-source/illustration": "a chunky glossy deep teal (#00677F) toy padlock, shackle fully closed and locked, with a large glossy warm sun (#FFB800) heart on its front and a small glossy white play triangle on the heart. Only these objects.",
}
only = sys.argv[1:] 
def job(k):
    base = os.path.join(HERE, k)
    os.makedirs(os.path.dirname(base), exist_ok=True)
    ok = gen(S[k], base + "-raw.png")
    if ok:
        B = retint(base + "-raw.png", base + ".png"); print(k, "bg", B)
ks = [k for k in S if not only or any(o in k for o in only)]
with ThreadPoolExecutor(4) as ex: list(ex.map(job, ks))
