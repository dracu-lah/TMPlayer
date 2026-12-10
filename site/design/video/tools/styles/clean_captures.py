"""Makes the app captures safe to show: constant 30 fps, film-like titles and stock faces blurred.

Usage: python3 tools/styles/clean_captures.py   (from site/design/video)
Writes public/assets/footage/<style>/clean-<name>.mp4 next to each app-<name>.mp4 (gitignored).
Boxes are in capture pixels (1920x1080) with the seconds they apply (None = whole clip). The demo
catalog's titles read like real films, the Family Archive avatar and the seek preview are stock
photos of people: both are blurred (strong box blur, not a black box, so the UI still reads).
"""
import subprocess
import numpy as np

ROOT = "public/assets/footage"
TITLE = (85, 728, 540, 848)  # player: "The Coast" + "S01E04 · Nature Videos · 1.4 GB"
GRID_TITLES = (88, 688, 1840, 816)  # chat grid: names and years under the tiles
FAMILY_AVATAR = (1010, 855, 1160, 1005)  # chat list: stock photo of a family
PAGE_TITLE = (30, 262, 1320, 445)  # video page: title and meta line
PAGE_FILE = (30, 855, 1320, 1080)  # video page: file name, resolution, size
PANEL_SUB = (1160, 80, 1560, 140)  # More options: "The Coast S01E04"
SEEK_THUMB = (690, 415, 1210, 712)  # seek preview: stock photo of people at a table

CLIPS = {
    "01-sheru-boss/app-chat-grid": [(FAMILY_AVATAR, (0, 2.83)), (GRID_TITLES, (2.83, 99))],
    "01-sheru-boss/app-chats-focus": [(FAMILY_AVATAR, None)],
    "01-sheru-boss/app-playing": [(TITLE, None)],
    "02-tv-remote/app-route": [(FAMILY_AVATAR, (0, 5.83)), (GRID_TITLES, (5.83, 9.07)),
                               (PAGE_TITLE, (9.07, 99)), (PAGE_FILE, (9.07, 99))],
    "02-tv-remote/app-seek": [(TITLE, None), (SEEK_THUMB, "diff")],
    "03-family-skit/app-family-chat": [(FAMILY_AVATAR, (0, 8.43)), (GRID_TITLES, (8.43, 11.47)),
                                       (PAGE_TITLE, (11.47, 99)), (PAGE_FILE, (11.47, 99))],
    "04-founder-reply/app-sideways-controls": [(TITLE, None)],
    "04-founder-reply/app-rotate-fix": [(TITLE, None), (PANEL_SUB, (0, 7.6))],
    "03-family-skit/app-real-playing": [],
    "04-founder-reply/app-real-sideways": [],
}


def diff_windows(src, box, thr=0.06):
    """Seconds where the box differs from the clip's first frame (the preview is on screen)."""
    x0, y0, x1, y1 = box
    p = subprocess.Popen(["ffmpeg", "-v", "error", "-i", src, "-vf", f"fps=30,crop={x1 - x0}:{y1 - y0}:{x0}:{y0},scale=64:36",
                          "-f", "rawvideo", "-pix_fmt", "gray", "-"], stdout=subprocess.PIPE)
    ref, on, i, wins = None, None, 0, []
    while True:
        b = p.stdout.read(64 * 36)
        if len(b) < 64 * 36:
            break
        f = np.frombuffer(b, np.uint8).astype(float) / 255
        ref = f if ref is None else ref
        d = np.abs(f - ref).mean() > thr
        if d and on is None:
            on = i
        if not d and on is not None:
            wins.append((on / 30 - 0.05, i / 30 + 0.05))
            on = None
        i += 1
    if on is not None:
        wins.append((on / 30 - 0.05, 99))
    return wins


def main():
    for clip, boxes in CLIPS.items():
        src = f"{ROOT}/{clip}.mp4"
        out = src.replace("/app-", "/clean-")
        chain, last = [], "[0:v]fps=30,setpts=N/30/TB[b0]"
        chain.append(last)
        k = 0
        for box, when in boxes:
            wins = diff_windows(src, box) if when == "diff" else [when] if when else [None]
            for w in wins:
                x0, y0, x1, y1 = box
                en = f":enable='between(t,{w[0]:.2f},{w[1]:.2f})'" if w else ""
                chain.append(f"[b{k}]split[m{k}][c{k}];[c{k}]crop={x1 - x0}:{y1 - y0}:{x0}:{y0},"
                             f"boxblur={min(24, min(x1 - x0, y1 - y0) // 4 - 1)}:3[z{k}];[m{k}][z{k}]overlay={x0}:{y0}{en}[b{k + 1}]")
                k += 1
        graph = ";".join(chain)
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", src, "-filter_complex", graph, "-map", f"[b{k}]",
                        "-an", "-c:v", "libx264", "-crf", "14", "-preset", "medium", "-pix_fmt", "yuv420p",
                        "-r", "30", out], check=True)
        print(out, k, "boxes")


if __name__ == "__main__":
    main()
