"""Tracks the pale TV screen in a generated 9:16 clip and writes its 4 corners per frame.

Usage: python3 tools/styles/track_screens.py <clip.mp4> <out.json> [--debug dir] [--vt 0.62]
       [--st 0.32] [--blue 0.08 (mask by blue minus red instead of saturation)]
       [--green 0.15 (green screen: green minus max(red, blue))] [--extrapolate]
       [--dark 0.1 (a switched-off phone screen: darkest blob in the ROI)] [--roi fx0,fy0,fx1,fy1 (fractions of the frame)] [--matte out.webm]

Per frame (detection at half size): pixels that are bright (HSV value > vt) and grey (saturation
< st), the connected blob grown from the brightest grey seed inside the ROI, its outline per side
(top/bottom per column, left/right per row), one RANSAC line per side (occluders such as a remote
or a thumb only bend part of a side), corners where the lines meet. Corners are smoothed over
time (median 5, mean 5). Output: {"fps", "w", "h", "frames": [[[x,y] x4 TL,TR,BR,BL] per frame]}
in full-size pixels.
--matte writes a VP9 webm with alpha holding only the occluders inside the screen (hands,
remote): put it above the warped capture so the foreground stays in front.
"""
import json
import os
import subprocess
import sys

import numpy as np


def frames_of(path, w, h):
    p = subprocess.Popen(["ffmpeg", "-v", "error", "-i", path, "-vf", f"scale={w}:{h}", "-f", "rawvideo",
                          "-pix_fmt", "rgb24", "-"], stdout=subprocess.PIPE)
    n = w * h * 3
    while True:
        b = p.stdout.read(n)
        if len(b) < n:
            break
        yield np.frombuffer(b, np.uint8).reshape(h, w, 3).astype(np.float32) / 255


def dilate(m):
    o = m.copy()
    o[1:] |= m[:-1]
    o[:-1] |= m[1:]
    o[:, 1:] |= m[:, :-1]
    o[:, :-1] |= m[:, 1:]
    return o


def erode(m):
    return ~dilate(~m)


def blob(mask, seed_box):
    x0, y0, x1, y1 = seed_box
    sub = mask[y0:y1, x0:x1]
    if not sub.any():
        return None
    seed = np.zeros_like(mask)
    seed[y0:y1, x0:x1] = sub
    # keep only the largest-ish part: grow from the seed through the mask
    prev = -1
    while True:
        seed = dilate(seed) & mask
        s = int(seed.sum())
        if s == prev:
            return seed
        prev = s


def ransac(xs, ys, outer, iters=300, tol=1.5, rng=np.random.default_rng(1)):
    """Fit y = a x + b robustly. outer = +1 when no true edge point can lie at a larger y (bottom,
    right), -1 for top and left: a line with many points beyond it is the edge of an occluder."""
    if len(xs) < 4:
        return None
    best, bi = None, -1
    for _ in range(iters):
        i, j = rng.choice(len(xs), 2, replace=False)
        if xs[i] == xs[j]:
            continue
        a = (ys[j] - ys[i]) / (xs[j] - xs[i])
        b = ys[i] - a * xs[i]
        r = ys - (a * xs + b)
        inl = np.abs(r) < tol
        if (outer * r > 3 * tol).mean() > 0.04:
            continue
        if inl.sum() > bi:
            bi, best = inl.sum(), inl
    if best is None:
        return None
    a, b = np.polyfit(xs[best], ys[best], 1)
    return a, b


def corners_of(comp):
    ys, xs = np.nonzero(comp)
    if len(xs) < 200:
        return None
    cols = np.unique(xs)
    rows = np.unique(ys)
    top = np.array([ys[xs == c].min() for c in cols], float)
    bot = np.array([ys[xs == c].max() for c in cols], float)
    left = np.array([xs[ys == r].min() for r in rows], float)
    right = np.array([xs[ys == r].max() for r in rows], float)
    # trim the rounded/blurred ends of each side
    ct = slice(int(len(cols) * 0.08), int(len(cols) * 0.92))
    rt = slice(int(len(rows) * 0.08), int(len(rows) * 0.92))
    lt = ransac(cols[ct].astype(float), top[ct], -1)
    lb = ransac(cols[ct].astype(float), bot[ct], 1)
    ll = ransac(rows[rt].astype(float), left[rt], -1)
    lr = ransac(rows[rt].astype(float), right[rt], 1)
    if None in (lt, lb, ll, lr):
        return None

    def meet(h, v):  # y = a x + b ; x = c y + d
        a, b = h
        c, d = v
        y = (a * d + b) / (1 - a * c)
        return [c * y + d, y]

    return [meet(lt, ll), meet(lt, lr), meet(lb, lr), meet(lb, ll)]


def extrapolate(sm, W, H, margin=4):
    """Frames where a side sits on the frame border lost that side: refit every corner as a
    quadratic in time over the frames where all four sides were seen, and use the fit there."""
    ok = np.array([(f[:, 0].min() > margin) and (f[:, 0].max() < W - margin) and
                   (f[:, 1].min() > margin) and (f[:, 1].max() < H - margin) for f in sm])
    t = np.arange(len(sm))
    out = sm.copy()
    for c in range(4):
        for d in range(2):
            co = np.polyfit(t[ok], sm[ok, c, d], 2)
            out[~ok, c, d] = np.polyval(co, t[~ok])
    print(f"extrapolated {int((~ok).sum())} of {len(sm)} frames")
    return out


def complete_right(sm, W, margin=6):
    """A camera pushing in loses the right side first, then the left. TR and BR still lie on the
    top and bottom lines, so rebuild them at the width the screen had (as a multiple of its left
    side's height) while all four sides were seen; once the left side is lost too, carry TL and BL
    on a straight line fitted to the last frames that had it."""
    out = sm.copy()
    hl = np.linalg.norm(sm[:, 3] - sm[:, 0], axis=1)
    right_ok = sm[:, [1, 2], 0].max(axis=1) < W - margin
    left_ok = sm[:, [0, 3], 0].min(axis=1) > margin
    kt = np.median(np.linalg.norm(sm[right_ok, 1] - sm[right_ok, 0], axis=1) / hl[right_ok])
    kb = np.median(np.linalg.norm(sm[right_ok, 2] - sm[right_ok, 3], axis=1) / hl[right_ok])
    t = np.arange(len(sm))
    last = t[left_ok][-20:]
    for c in (0, 3):
        for d in range(2):
            co = np.polyfit(last, sm[last, c, d], 1)
            out[~left_ok, c, d] = np.polyval(co, t[~left_ok])
    for i in np.nonzero(~right_ok)[0]:
        ut = sm[i, 1] - sm[i, 0]
        ub = sm[i, 2] - sm[i, 3]
        h = np.linalg.norm(out[i, 3] - out[i, 0])
        out[i, 1] = out[i, 0] + ut / np.linalg.norm(ut) * kt * h
        out[i, 2] = out[i, 3] + ub / np.linalg.norm(ub) * kb * h
    print(f"rebuilt the right side in {int((~right_ok).sum())} frames, the left in {int((~left_ok).sum())}")
    return out


def smooth(seq):
    arr = np.array(seq, float)  # n x 4 x 2
    n = len(arr)
    med = np.array([np.median(arr[max(0, i - 2):i + 3], axis=0) for i in range(n)])
    return np.array([med[max(0, i - 2):i + 3].mean(axis=0) for i in range(n)])


def main():
    a = sys.argv[1:]
    src, out = a[0], a[1]
    opt = lambda k, d=None: a[a.index(k) + 1] if k in a else d  # noqa: E731
    vt = float(opt("--vt", 0.62))
    st = float(opt("--st", 0.32))
    dbg = opt("--debug")
    blue = float(opt("--blue")) if "--blue" in a else None
    green = float(opt("--green")) if "--green" in a else None
    dark = float(opt("--dark")) if "--dark" in a else None
    matte = opt("--matte")
    info = json.loads(subprocess.run(["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries",
                                      "stream=width,height,r_frame_rate", "-of", "json", src],
                                     capture_output=True, check=True).stdout)["streams"][0]
    W, H = info["width"], info["height"]
    num, den = map(int, info["r_frame_rate"].split("/"))
    w, h = W // 2, H // 2
    roi = [int(float(v) * (W if i % 2 == 0 else H)) // 2 for i, v in enumerate(opt("--roi", "0,0,1,1").split(","))]
    raw, last = [], None
    for k, img in enumerate(frames_of(src, w, h)):
        v = img.max(axis=2)
        s = (v - img.min(axis=2)) / np.maximum(v, 1e-3)
        if dark is not None:
            m = v < dark
        elif green is not None:
            m = (v > vt) & (img[..., 1] - np.maximum(img[..., 0], img[..., 2]) > green)
        elif blue is not None:
            m = (v > vt) & (img[..., 2] - img[..., 0] > blue)
        else:
            m = (v > vt) & (s < st)
        rm = np.zeros_like(m)
        rm[roi[1]:roi[3], roi[0]:roi[2]] = True
        m &= rm
        m = dilate(erode(erode(dilate(m))))  # close holes, drop specks
        if last is None:
            # seed in the thickest blob: erode until one more step would empty the mask
            core = m
            for _ in range(40):
                nxt = erode(core)
                if not nxt.any():
                    break
                core = nxt
            ys_, xs_ = np.nonzero(core)
            sy, sx = (int(ys_[len(ys_) // 2]), int(xs_[len(xs_) // 2])) if len(xs_) else (0, 0)
        else:
            c = np.array(last).mean(axis=0) / 2
            sx, sy = int(c[0]), int(c[1])
        comp = blob(m, (max(0, sx - 6), max(0, sy - 6), sx + 6, sy + 6))
        cs = corners_of(comp) if comp is not None else None
        if cs is None:
            cs = last if last is not None else [[0, 0]] * 4
        else:
            cs = [[x * 2, y * 2] for x, y in cs]
        raw.append(cs)
        last = cs
    sm = smooth(raw)
    if "--extrapolate" in a:
        sm = extrapolate(sm, W, H)
    if "--complete-right" in a:
        sm = complete_right(sm, W)
    res = {"src": os.path.basename(src), "fps": num / den, "w": W, "h": H,
           "frames": [[[round(x, 1), round(y, 1)] for x, y in f] for f in sm.tolist()]}
    with open(out, "w") as fh:
        json.dump(res, fh)
    print(f"{src}: {len(sm)} frames, first {res['frames'][0]}, last {res['frames'][-1]}")
    if dbg:
        os.makedirs(dbg, exist_ok=True)
        n = len(sm)
        picks = sorted(set([0, n // 4, n // 2, 3 * n // 4, n - 1]))
        sel = "+".join(f"eq(n\\,{i})" for i in picks)
        draws = []
        for j, i in enumerate(picks):
            pts = sm[i]
            for q in range(4):
                (x0, y0), (x1, y1) = pts[q], pts[(q + 1) % 4]
                draws.append((j, x0, y0, x1, y1))
        dbg = os.path.join(dbg, os.path.basename(out).replace(".json", ""))
        os.makedirs(dbg, exist_ok=True)
        tmp = os.path.join(dbg, "f%02d.png")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", src, "-vf", f"select='{sel}'", "-vsync", "0", tmp], check=True)
        from PIL import Image, ImageDraw
        tiles = []
        for j, i in enumerate(picks):
            im = Image.open(os.path.join(dbg, f"f{j + 1:02d}.png")).convert("RGB")
            d = ImageDraw.Draw(im)
            for (jj, x0, y0, x1, y1) in draws:
                if jj == j:
                    d.line([(x0, y0), (x1, y1)], fill=(255, 0, 255), width=3)
            tiles.append(im.resize((W // 3, H // 3)))
        sheet = Image.new("RGB", (W // 3 * len(tiles), H // 3))
        for j, t in enumerate(tiles):
            sheet.paste(t, (j * (W // 3), 0))
        sheet.save(os.path.join(dbg, os.path.basename(out).replace(".json", ".jpg")))
    if matte:
        write_matte(src, sm, W, H, vt, st, matte, f"{num}/{den}", blue, green)


def write_matte(src, sm, W, H, vt, st, out, rate, blue, green=None):
    from PIL import Image, ImageDraw, ImageFilter
    enc = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", f"{W}x{H}",
                            "-r", rate, "-i", "-", "-c:v", "libvpx-vp9", "-pix_fmt", "yuva420p", "-b:v", "6M",
                            "-auto-alt-ref", "0", out], stdin=subprocess.PIPE)
    for k, img in enumerate(frames_of(src, W, H)):
        pts = [tuple(p) for p in sm[min(k, len(sm) - 1)]]
        poly = Image.new("L", (W, H), 0)
        ImageDraw.Draw(poly).polygon(pts, fill=255)
        poly = np.asarray(poly.filter(ImageFilter.MaxFilter(9)), np.float32) / 255
        v = img.max(axis=2)
        s = (v - img.min(axis=2)) / np.maximum(v, 1e-3)
        if green is not None:
            gg = img[..., 1] - np.maximum(img[..., 0], img[..., 2])
            screen = np.clip((gg - (green - 0.06)) / 0.1, 0, 1)
            # despill: pull green down to the red/blue mean where the key leaves the plate
            img = img.copy()
            img[..., 1] = np.minimum(img[..., 1], np.maximum(img[..., 0], img[..., 2]) + 0.02)
        elif blue is None:
            screen = np.clip((v - (vt - 0.12)) / 0.12, 0, 1) * np.clip((st + 0.08 - s) / 0.12, 0, 1)
        else:
            screen = np.clip((v - (vt - 0.1)) / 0.1, 0, 1) * np.clip((img[..., 2] - img[..., 0] - (blue - 0.05)) / 0.08, 0, 1)
        fg = (1 - screen) * poly
        fgi = Image.fromarray((fg * 255).astype(np.uint8)).filter(ImageFilter.MinFilter(3)).filter(ImageFilter.GaussianBlur(1.5))
        rgba = np.dstack([(img * 255).astype(np.uint8), np.asarray(fgi)])
        enc.stdin.write(rgba.tobytes())
    enc.stdin.close()
    enc.wait()
    print("matte:", out)


if __name__ == "__main__":
    main()
