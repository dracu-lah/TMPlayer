# Writes CSS linear() curves for M3 Expressive springs and the M3 emphasized path, replacing the
# SPRING_* placeholders in a stylesheet.
import math
import sys


def fmt(p):
    s = f"{p:.3f}".rstrip("0").rstrip(".")
    return s if s not in ("", "-0") else "0"


def spring(damping, stiffness, dur_ms, n):
    w0 = math.sqrt(stiffness)
    z = damping
    pts = []
    for i in range(n + 1):
        t = dur_ms / 1000 * i / n
        if z < 1:
            wd = w0 * math.sqrt(1 - z * z)
            x = 1 - math.exp(-z * w0 * t) * (math.cos(wd * t) + (z * w0 / wd) * math.sin(wd * t))
        else:
            x = 1 - math.exp(-w0 * t) * (1 + w0 * t)
        pts.append(x)
    pts[-1] = 1
    return "linear(" + ", ".join(fmt(p) for p in pts) + ")"


def cubic(p0, p1, p2, p3, t):
    u = 1 - t
    return (u**3 * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t**3 * p3[0],
            u**3 * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t**3 * p3[1])


def emph(n):
    segs = [((0, 0), (0.05, 0), (0.133333, 0.06), (0.166666, 0.4)),
            ((0.166666, 0.4), (0.208333, 0.82), (0.25, 1), (1, 1))]
    pts = [cubic(*s, i / 399) for s in segs for i in range(400)]
    out = []
    for k in range(n + 1):
        x = k / n
        best = min(pts, key=lambda p: abs(p[0] - x))
        out.append(f"{fmt(best[1])} {fmt(x * 100)}%")
    out[0] = "0"
    out[-1] = "1"
    return "linear(" + ", ".join(out) + ")"


path = sys.argv[1]
css = open(path, encoding="utf-8").read()
css = (css.replace("SPRING_FAST", spring(0.6, 800, 450, 30))
          .replace("SPRING_DEFAULT", spring(0.8, 380, 600, 30))
          .replace("SPRING_EFFECTS", spring(1.0, 1600, 250, 12))
          .replace("SPRING_EMPH", emph(24)))
open(path, "w", encoding="utf-8").write(css)
