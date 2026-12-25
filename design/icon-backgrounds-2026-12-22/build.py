"""The launcher icon on different ground colours, on Android home screens. Run from the repo root."""
import importlib.util
import pathlib

spec = importlib.util.spec_from_file_location("plane", "design/icon-plane-play-2026-12-22/build.py")
plane = importlib.util.module_from_spec(spec)
spec.loader.exec_module(plane)
ARTS = [("Current play", plane.base + plane.mark), ("Folded play", plane.V[1][2])]
GROUNDS = [("Same as the logo's outer card", "#1E1E28"), ("Dark (current)", "#14141A"), ("Black", "#000000"), ("Graphite", "#3A3A46"), ("White", "#FFFFFF"), ("Soft white", "#F6F7FB"),
           ("Sky blue", "#2AABEE"), ("Deep blue", "#12508F"), ("Purple", "#5B3FD6"), ("Teal", "#0F766E"), ("Red", "#D7263D"), ("Orange", "#F2811D"), ("Yellow", "#F6C945")]
OTHERS = ["#34A853", "#F4F4F4", "#EA4335", "#1C1C1E", "#FBBC05", "#7B61FF", "#00A8A8"]


def icon(ground, n):
    # What a launcher shows: the middle 72 of the 108 unit layer.
    return f'<svg class="i" viewBox="18 18 72 72"><rect width="108" height="108" fill="{ground}"/><g transform="translate(30 30) scale(.046875)">{n}</g></svg>'


def arts(ground):
    return "".join(f'<span class="art a{i}">{icon(ground, a)}</span>' for i, (_, a) in enumerate(ARTS))


def screen(ground):
    dots = [f'<div><i class="i" style="background:{c}"></i><b>App</b></div>' for c in OTHERS]
    dots.insert(2, f'<div>{arts(ground)}<b>TMPlayer</b></div>')
    return f'<div class="phone">{"".join(dots)}</div>'


cells = "".join(f'<section><h2>{name}</h2><p>{ground}</p><div class="big">{arts(ground)}</div>{screen(ground)}</section>' for name, ground in GROUNDS)
pathlib.Path("design/icon-backgrounds-2026-12-22/index.html").write_text(f"""<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Icon backgrounds</title><style>
body{{--r:50%;--wall:linear-gradient(160deg,#25304a,#59405f);margin:0;padding:20px 16px;background:#e9e9ef;color:#17171d;font:14px system-ui}}
nav{{display:flex;flex-wrap:wrap;gap:20px;justify-content:center;margin-bottom:24px}}label{{display:flex;gap:8px;align-items:center}}select{{font:inherit;padding:8px}}
main{{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:28px 20px;max-width:1240px;margin:auto}}section{{text-align:center}}
h2{{font-size:16px;margin:0}}p{{margin:2px 0 10px;color:#55555f}}.i{{display:block;border-radius:var(--r);width:100%;aspect-ratio:1}}.big{{width:112px;margin:0 auto 14px}}
.phone{{background:var(--wall);border-radius:20px;padding:18px 14px;display:grid;grid-template-columns:repeat(4,1fr);gap:14px 12px}}.phone b{{display:block;font:500 11px system-ui;color:#fff;margin-top:5px;text-shadow:0 1px 2px #0009}}
.art{{display:none}}body[data-art="0"] .a0,body[data-art="1"] .a1{{display:block}}</style>
<body data-art="0"><nav>
<label>Icon <select onchange="document.body.dataset.art=this.value">{"".join(f'<option value="{i}">{n}</option>' for i, (n, _) in enumerate(ARTS))}</select></label>
<label>Shape <select onchange="document.body.style.setProperty('--r',this.value)"><option value="50%">Circle</option><option value="28%">Rounded square</option><option value="12%">Square</option></select></label>
<label>Wallpaper <select onchange="document.body.style.setProperty('--wall',this.value)"><option value="linear-gradient(160deg,#25304a,#59405f)">Dusk</option><option value="#0b0b0e">Black</option><option value="#f3f1ec">Light</option><option value="linear-gradient(160deg,#5fb7d8,#9ad6a3)">Bright</option></select></label>
</nav><main>{cells}</main></body></html>""")
