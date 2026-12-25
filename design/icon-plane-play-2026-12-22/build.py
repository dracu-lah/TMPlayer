"""Draws the 12 plane-and-play icon variations next to the locked icon. Run from the repo root."""
import pathlib
import re

W, G, B, K = "#EDEDF2", "#9A9AAA", "#2AABEE", "#0E0E12"
src = pathlib.Path("desktop/packaging/icons/tmplayer.svg").read_text()
card, screen, rest, done, mark = re.findall(r'<path fill="[^"]+" d="[^"]+"/>', src)
knob = mark[: mark.index("M426.666667")] + '"/>'
base = card + screen + rest + done + knob


def at(art, x=512, y=405, s=1.0, r=0):
    return f'<g transform="translate({x} {y}) rotate({r}) scale({s})">{art}</g>'


def poly(points, fill=W, r=26):
    """A filled shape with corners rounded by a stroke of its own colour."""
    return f'<path d="M{points}Z" fill="{fill}" stroke="{fill}" stroke-width="{r}" stroke-linejoin="round"/>'


def line(d, colour=W, w=26):
    return f'<path d="M{d}" fill="none" stroke="{colour}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"/>'


BODY = "72.5 -62 -72.5 -7 -35.5 6 -21.5 53 3.5 35 45.5 62"
FOLD = "42 -37.5 -28 6.5 -22 37 -19.5 37 -16.5 19"
plane = poly(BODY, W, 8) + poly(FOLD, K, 3)
PLAY = "-95 -130 125 0 -95 130"
DART = "-120 -125 135 0 -120 125 -62 0"

V = [
    ("Dart play", "Play triangle, back edge notched like a paper plane", base + at(poly(DART), s=1.25)),
    ("Folded play", "Same dart, lower wing in shade: folded paper", base + at(poly("-120 125 135 0 -62 0", G) + poly("-120 -125 135 0 -62 0"), s=1.25)),
    ("Plane flies right", "The plane turned to point where play points", base + at(plane, s=2.6, r=37)),
    ("Play as the fold", "The plane, its fold replaced by a play sign", base + at(poly(BODY, W, 8) + at(poly("-10 -14 15 0 -10 14", K, 6), 17, -4), s=2.7)),
    ("Plane cut from play", "Solid play sign, the plane is the gap", base + at(poly("-135 -175 175 0 -135 175", W, 40) + at(poly(BODY, K, 6) + poly(FOLD, W, 2), -40, 4, 1.15))),
    ("Creased play", "Plain play sign with one fold line from the tip", base + at(poly(PLAY, W, 34) + line("120 -2 -40 38 -62 112", K, 20), s=1.25)),
    ("Outline", "Dart and centre fold in one line weight", base + at(line("-120 -125 135 0 -120 125 -62 0Z") + line("-62 0 40 0"), s=1.25)),
    ("Take off", "Folded play tilted up, as the plane climbs", base + at(poly("-120 125 135 0 -62 0", G) + poly("-120 -125 135 0 -62 0"), s=1.25, r=-28)),
    ("In motion", "Dart with two speed lines behind it", base + at(at(poly(DART), 50, 0, 0.92) + line("-215 -48 -130 -48", B) + line("-190 48 -130 48", B))),
    ("Blue fold", "White upper wing, lower wing in the bar's blue", base + at(poly("-120 125 135 0 -62 0", B) + poly("-120 -125 135 0 -62 0"), s=1.25)),
    ("Plane on the bar", "Play stays, a plane replaces the round knob", card + screen + rest + done + mark[: mark.index("M640 960")] + mark[mark.index("M426.666667"):]
     + at(poly(DART, "#1E1E28", 90) + poly(DART), 655, 875, 0.52)),
    ("Big dart", "No screen: the folded play fills the card over the bar", card + rest + done + knob + at(poly("-120 125 135 0 -62 0", G) + poly("-120 -125 135 0 -62 0"), 505, 420, 1.95)),
]


def icon(art, px, r):
    return (f'<svg width="{px}" height="{px}" viewBox="0 0 108 108" style="border-radius:{r}"><rect width="108" height="108" fill="#14141A"/>'
            f'<g transform="translate(18 18) scale(.0703125)">{art}</g></svg>')


def cell(n, name, note, art):
    return (f'<section><h2>{n} {name}</h2>{icon(art, 200, "22%")}<div>{icon(art, 72, "50%")}{icon(art, 48, "22%")}{icon(art, 28, "22%")}</div><p>{note}</p></section>')


cells = cell("0", "Current (locked)", "For comparison", base + "".join([mark])) + "".join(cell(i, *v) for i, v in enumerate(V, 1))
pathlib.Path("design/icon-plane-play-2026-12-22/index.html").write_text(f"""<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Plane and play icons</title><style>body{{margin:0;padding:24px 16px;background:#2b2b33;color:#ededf2;font:14px system-ui;text-align:center}}
main{{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:36px 20px;max-width:1300px;margin:auto}}h2{{font-size:16px;margin:0 0 12px}}
section div{{display:flex;gap:14px;align-items:center;justify-content:center;margin-top:14px}}p{{color:#c4c4d0;max-width:210px;margin:10px auto 0}}</style><main>{cells}</main></html>""")
