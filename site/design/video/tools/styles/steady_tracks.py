"""Takes the per-frame noise out of tracked screen corners so the composited picture sits still.

Each corner path goes through a running median of 9 frames (drops the tracker's one-frame
misses) and then a Gaussian of `sigma` frames (drops the sub-pixel noise), so the picture follows
the plate's real camera move without jitter. Pair it with a lookup that holds each source frame
(kit/Plate.tsx), not one that interpolates between them, or a 24 fps plate judders against it.
Usage: python3 tools/styles/steady_tracks.py <track.json>... [--sigma 3]  (rewrites in place)
"""
import json
import sys

import numpy as np

args = sys.argv[1:]
sigma = 3.0
if "--sigma" in args:
    i = args.index("--sigma")
    sigma = float(args[i + 1])
    del args[i : i + 2]

for path in args:
    d = json.load(open(path))
    f = np.array(d["frames"], float)  # frames x 4 corners x 2
    n = len(f)
    speed = np.abs(np.diff(f, axis=0)).mean() if n > 1 else 0
    if n < 9 or np.allclose(f, f[0]):
        out, how = f, "static"
    else:
        med = np.stack([np.median(f[max(0, k - 4) : k + 5], axis=0) for k in range(n)])
        r = int(3 * sigma)
        w = np.exp(-0.5 * (np.arange(-r, r + 1) / sigma) ** 2)
        pad = np.concatenate([med[:1].repeat(r, 0), med, med[-1:].repeat(r, 0)])
        out = np.stack([np.convolve(pad[:, c, k], w / w.sum(), "valid") for c in range(4) for k in range(2)], 1).reshape(n, 4, 2)
        how = f"median 9, gauss {sigma}"
    d["frames"] = np.round(out, 2).tolist()
    d["steady"] = how
    json.dump(d, open(path, "w"))
    print(f"{path}: {how} (speed {speed:.2f} px/frame)")
