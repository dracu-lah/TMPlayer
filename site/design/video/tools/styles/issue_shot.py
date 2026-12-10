"""Screenshot of issue #34 for style 04, the requester's name and photo avatar blurred.

Usage: python3 tools/styles/issue_shot.py   (from site/design/video; needs chromium-browser)
Writes public/assets/footage/04-founder-reply/issue34.png (1440 wide, gitignored). Box positions
were read from the 2026-12-10 render of the page at 1440 px; recheck them if GitHub's layout moves.
"""
import os
import subprocess
import tempfile

from PIL import Image, ImageFilter

URL = "https://github.com/dracu-lah/TMPlayer/issues/34"
OUT = "public/assets/footage/04-founder-reply/issue34.png"
BLUR = [(108, 300, 206, 336), (144, 994, 224, 1022), (1044, 838, 1070, 866)]

with tempfile.TemporaryDirectory() as tmp:
    shot = os.path.join(tmp, "issue.png")
    subprocess.run(["chromium-browser", "--headless=new", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                    f"--user-data-dir={tmp}/prof", "--window-size=1440,2000", f"--screenshot={shot}",
                    "--virtual-time-budget=8000", URL], check=True, capture_output=True, timeout=120)
    im = Image.open(shot).convert("RGB")
for box in BLUR:
    region = im.crop(box).filter(ImageFilter.GaussianBlur(9))
    im.paste(region, box[:2])
im.save(OUT)
print(OUT, im.size)
