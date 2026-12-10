import sys,os
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from build import *
k="banners/art"
os.makedirs(os.path.join(HERE,"banners"),exist_ok=True)
gen("a chunky toy television with a rounded cream (#F4EFE6) body and a dark ink (#0D0E10) screen showing a large glossy sky blue (#79D0F5) play triangle, with a toy laptop in deep teal (#00677F) with a dark screen and a small play triangle standing in front at the left, and a small upright toy smartphone in deep teal at the front right with a white play triangle, all together as one group. Only these three devices.", os.path.join(HERE,k+"-raw.png"))
print(retint(os.path.join(HERE,k+"-raw.png"),os.path.join(HERE,k+".png")))
