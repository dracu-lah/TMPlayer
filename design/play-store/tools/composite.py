#!/usr/bin/env python3
"""Puts our own demo captures onto the green screens of the generated scenes.

    python3 -I design/play-store/tools/composite.py

For each pair in PAIRS: finds the chroma green screen in art/raw/<scene>, takes its four corners
from the green pixels (extremes of x+y and x-y, which holds for the mild perspective of these
scenes), maps the capture onto them with a perspective transform, keeps the green area's own
shape as the mask (so rounded corners and a notch stay), removes the green spill on the edge, adds
a faint glare, and writes art/scenes/<out>.png at the scene's full size (PNG, never recompressed).
Runs on this machine only; nothing is sent anywhere. Needs Pillow and numpy.
"""
from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

HERE = Path(__file__).resolve().parent.parent
ROOT = HERE.parent.parent
SHOTS = ROOT / "build" / "shots"

# (scene in art/raw, capture in build/shots, output name in art/scenes)
PAIRS = [
    ("scene-phone-hand", "phone-land/loader.png", "hand-player"),
    ("scene-phone-hand-tall", "phone-land/loader.png", "hand-player-tall"),
    ("scene-tv-living", "tv/home.png", "tv-living-home"),
    ("scene-tv-living-tall", "tv/home.png", "tv-living-home-tall"),
    ("scene-tablet-lap", "tablet-10/home.png", "tablet-lap-home"),
    ("scene-phone-tray", "phone-land/home.png", "tray-home"),
    ("scene-laptop-desk", "../../site/public/screenshots/desktop-grid.webp", "laptop-grid"),
]


def raw(name: str) -> Path:
    for ext in ("png", "jpg"):
        path = HERE / "art" / "raw" / f"{name}.{ext}"
        if path.exists():
            return path
    raise FileNotFoundError(name)


def green_mask(rgb: np.ndarray) -> np.ndarray:
    r, g, b = (rgb[..., i].astype(np.int16) for i in range(3))
    return (g > 120) & (g - np.maximum(r, b) > 70)


def largest_blob(mask: np.ndarray) -> np.ndarray:
    """Keeps the biggest connected green area (a stray green leaf or reflection is dropped)."""
    h, w = mask.shape
    labels = np.zeros((h, w), np.int32)
    best, best_size, current = 0, 0, 0
    ys, xs = np.nonzero(mask)
    for y0, x0 in zip(ys[:: max(1, len(ys) // 4000)], xs[:: max(1, len(xs) // 4000)]):
        if labels[y0, x0]:
            continue
        current += 1
        stack, size = [(y0, x0)], 0
        labels[y0, x0] = current
        while stack:
            y, x = stack.pop()
            size += 1
            for ny, nx in ((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)):
                if 0 <= ny < h and 0 <= nx < w and mask[ny, nx] and not labels[ny, nx]:
                    labels[ny, nx] = current
                    stack.append((ny, nx))
        if size > best_size:
            best, best_size = current, size
    return labels == best


def corners(mask: np.ndarray) -> np.ndarray:
    ys, xs = np.nonzero(mask)
    s, d = xs + ys, xs - ys
    return np.array([
        (xs[s.argmin()], ys[s.argmin()]),  # top left
        (xs[d.argmax()], ys[d.argmax()]),  # top right
        (xs[s.argmax()], ys[s.argmax()]),  # bottom right
        (xs[d.argmin()], ys[d.argmin()]),  # bottom left
    ], float)


def homography(src: np.ndarray, dst: np.ndarray) -> np.ndarray:
    """The 8 coefficients PIL wants: they map an output (dst) point back to the input (src)."""
    rows, rhs = [], []
    for (x, y), (u, v) in zip(dst, src):
        rows.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); rhs.append(u)
        rows.append([0, 0, 0, x, y, 1, -v * x, -v * y]); rhs.append(v)
    return np.linalg.solve(np.array(rows), np.array(rhs))


def composite(scene_name: str, capture: Path, out: Path) -> None:
    scene = Image.open(raw(scene_name)).convert("RGB")
    rgb = np.asarray(scene)
    mask = largest_blob(green_mask(rgb))
    quad = corners(mask)
    shot = Image.open(capture).convert("RGB")
    sw, sh = shot.size
    # Grow the quad by a pixel so the capture reaches under the anti aliased green edge.
    centre = quad.mean(axis=0)
    quad = centre + (quad - centre) * 1.004
    coeffs = homography(np.array([(0, 0), (sw, 0), (sw, sh), (0, sh)], float), quad)
    warped = shot.transform(scene.size, Image.Transform.PERSPECTIVE, tuple(coeffs), Image.Resampling.BICUBIC)
    # The mask: the green area, grown by 2 px to swallow the fringe, softened by 1 px.
    alpha = Image.fromarray((mask * 255).astype(np.uint8)).filter(ImageFilter.MaxFilter(5)).filter(ImageFilter.GaussianBlur(0.8))
    # A faint glare from the upper left, as a real glass front would catch the room's light.
    h, w = mask.shape
    yy, xx = np.mgrid[0:h, 0:w]
    x0, y0 = quad[0]
    span = max(1.0, float(np.hypot(*(quad[2] - quad[0]))))
    t = np.clip(((xx - x0) + (yy - y0)) / span, 0, 1)
    glare = (1 - t) ** 2 * 0.07
    base = np.asarray(warped).astype(np.float32)
    lit = base + (255 - base) * glare[..., None]
    warped = Image.fromarray(np.clip(lit, 0, 255).astype(np.uint8))
    result = Image.composite(warped, scene, alpha)
    # Despill: any pixel left just outside the mask that still leans green is pulled to grey.
    arr = np.asarray(result).astype(np.int16)
    r, g, b = arr[..., 0], arr[..., 1], arr[..., 2]
    spill = (g > np.maximum(r, b) + 25) & (np.asarray(alpha) < 250)
    arr[..., 1] = np.where(spill, np.maximum(r, b), g)
    Image.fromarray(arr.clip(0, 255).astype(np.uint8)).save(out)
    print(out, scene.size, "corners", quad.round().astype(int).tolist())


def main() -> int:
    wanted = set(sys.argv[1:])
    (HERE / "art" / "scenes").mkdir(parents=True, exist_ok=True)
    for scene, capture, name in PAIRS:
        if wanted and name not in wanted:
            continue
        source = SHOTS / capture
        if not source.exists():
            print(f"{name}: no capture {source}", file=sys.stderr)
            continue
        composite(scene, source, HERE / "art" / "scenes" / f"{name}.png")
    return 0


if __name__ == "__main__":
    sys.exit(main())
