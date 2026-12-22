"""Draws the page's stand-in pictures as SVG: plain drawings, no photo and no real title."""
import random, sys, pathlib
OUT = pathlib.Path(sys.argv[1])
random.seed(7)

def wrap(body, w=1280, h=720, grain=.10):
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}"><defs>
<filter id="b3" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="3"/></filter><filter id="b9" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="9"/></filter><filter id="b30" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="30"/></filter>
<filter id="g"><feTurbulence type="fractalNoise" baseFrequency=".9" numOctaves="2" seed="3"/><feColorMatrix values="0 0 0 0 .5 0 0 0 0 .5 0 0 0 0 .5 0 0 0 1.4 -.4"/></filter></defs>{body}<rect width="{w}" height="{h}" filter="url(#g)" opacity="{grain}" style="mix-blend-mode:overlay"/></svg>'''

n = 0
def person(x, y, s, skin, shade, hair, coat, light, side=1, long=False):
    """A lit portrait: side 1 is lit from the right."""
    global n; n += 1; i = f'p{n}'
    a, b = (skin, shade) if side < 0 else (shade, skin)
    ca, cb = (light, coat) if side < 0 else (coat, light)
    back = f'<path d="M-92,-60 C-120,40 -112,150 -84,200 L84,200 C112,150 120,40 92,-60 Z" fill="{hair}"/>' if long else ''
    return f'''<defs><linearGradient id="{i}f"><stop offset=".12" stop-color="{a}"/><stop offset=".62" stop-color="{b}"/></linearGradient><linearGradient id="{i}c"><stop offset=".1" stop-color="{ca}"/><stop offset=".8" stop-color="{cb}"/></linearGradient><clipPath id="{i}k"><path d="M-74,-40 C-76,-120 76,-120 74,-40 C76,30 46,96 0,104 C-46,96 -76,30 -74,-40 Z"/></clipPath></defs>
<g transform="translate({x},{y}) scale({s})">{back}
<path d="M-240,470 C-236,250 -150,196 -52,168 L52,168 C150,196 236,250 240,470 Z" fill="url(#{i}c)"/>
<path d="M-40,60 L-46,176 C-20,210 20,210 46,176 L40,60 Z" fill="{shade}"/><path d="M-60,168 L0,250 L60,168 L84,190 L10,330 L-10,330 L-84,190 Z" fill="{coat}" opacity=".75"/>
<path d="M-74,-40 C-76,-120 76,-120 74,-40 C76,30 46,96 0,104 C-46,96 -76,30 -74,-40 Z" fill="url(#{i}f)"/>
<g clip-path="url(#{i}k)"><g filter="url(#b3)"><ellipse cx="-30" cy="-14" rx="19" ry="8" fill="#000" opacity=".45"/><ellipse cx="30" cy="-14" rx="19" ry="8" fill="#000" opacity=".45"/><path d="M{-8*side},-10 L{-16*side},34 L{4*side},38 Z" fill="#000" opacity=".28"/><ellipse cx="0" cy="92" rx="50" ry="16" fill="#000" opacity=".3"/><ellipse cx="{38*side}" cy="26" rx="18" ry="22" fill="#fff" opacity=".14"/></g>
<path d="M-46,-32 Q-30,-42 -14,-32" stroke="{hair}" stroke-width="7" fill="none"/><path d="M14,-32 Q30,-42 46,-32" stroke="{hair}" stroke-width="7" fill="none"/>
<path d="M-42,-13 Q-30,-22 -17,-12 Q-30,-6 -42,-13Z" fill="#e9e2d8"/><path d="M42,-13 Q30,-22 17,-12 Q30,-6 42,-13Z" fill="#e9e2d8"/><circle cx="{-29+3*side}" cy="-14" r="5.4" fill="#1c1410"/><circle cx="{30+3*side}" cy="-14" r="5.4" fill="#1c1410"/>
<path d="M-24,62 Q0,72 24,60 Q0,56 -24,62Z" fill="#7a2f2a"/></g>
<path d="M-84,-26 C-100,-150 100,-160 84,-26 C74,-66 52,-84 20,-82 C-20,-80 -62,-76 -84,-26 Z" fill="{hair}"/></g>'''

def bokeh(k, cols, x0=0, x1=1280, y0=0, y1=720, r=(12, 46), op=(.12, .5), f='b3'):
    return f'<g filter="url(#{f})">' + ''.join(f'<circle cx="{random.uniform(x0,x1):.0f}" cy="{random.uniform(y0,y1):.0f}" r="{random.uniform(*r):.0f}" fill="{random.choice(cols)}" opacity="{random.uniform(*op):.2f}"/>' for _ in range(k)) + '</g>'

def lg(i, stops, v=True):
    return f'<linearGradient id="{i}" x2="{0 if v else 1}" y2="{1 if v else 0}">' + ''.join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in stops) + '</linearGradient>'

S = {}
S['harbour'] = wrap(f'<defs>{lg("s",[(0,"#06141f"),(.55,"#0f3a4c"),(1,"#0a1c28")])}</defs><rect width="1280" height="720" fill="url(#s)"/>'
    + ''.join(f'<rect x="{x}" y="{430-h}" width="{w}" height="{h+20}" fill="#0a2230"/>' for x, w, h in [(0,90,70),(90,60,120),(160,130,60),(300,70,150),(380,120,90),(520,60,180),(590,140,70),(1060,90,150),(1150,130,100)])
    + bokeh(46, ['#ffb35c','#ffd59a','#ff7a45','#7fd6e8'], y0=330, y1=450, r=(4,15), op=(.4,.95))
    + '<rect y="450" width="1280" height="270" fill="#071923"/>' + bokeh(40, ['#ffb35c','#ff7a45','#7fd6e8'], y0=460, y1=700, r=(4,20), op=(.12,.4), f='b9')
    + person(850, 260, 1.45, '#f0b27d', '#5a3022', '#120d0c', '#0c1a24', '#4d6f78', 1))
S['salt'] = wrap(f'<defs>{lg("s",[(0,"#d4e6f3"),(.5,"#fbfdff"),(1,"#f3eee6")])}</defs><rect width="1280" height="720" fill="url(#s)"/><path d="M0,360 L230,250 L400,330 L640,220 L880,340 L1080,262 L1280,350 L1280,400 L0,400Z" fill="#c4d7e6"/><path d="M0,390 H1280 V720 H0Z" fill="#fdfdfb"/>'
    + ''.join(f'<path d="M{x},720 L{640+(x-640)*.12:.0f},392" stroke="#d9dfe2" stroke-width="3"/>' for x in range(-900, 2200, 190))
    + person(820, 330, 1.05, '#d99a6c', '#8a5236', '#241713', '#b3202a', '#e8434a', -1, True), grain=.05)
S['market'] = wrap('<rect width="1280" height="720" fill="#2a0d3a"/>'
    + ''.join(f'<rect x="{random.randint(-20,1240)}" y="{random.randint(0,560)}" width="{random.randint(40,170)}" height="{random.randint(20,130)}" rx="6" fill="{random.choice(["#ff3d7f","#ffd23f","#22e0c4","#5a5cff","#ff8b2b","#f5f0ff","#c21dff"])}" opacity="{random.uniform(.45,.95):.2f}"/>' for _ in range(74))
    + bokeh(60, ['#ffd23f','#ff3d7f','#22e0c4','#fff'], r=(6,34), op=(.25,.8)) + person(610, 300, 1.25, '#e9a678', '#8a3d5a', '#1c0e18', '#263b9c', '#ffb02e', 1)
    + person(940, 330, 1.2, '#f3bd93', '#7a3c4c', '#3a1220', '#0f7d74', '#28d7bd', -1, True))
S['faceleft'] = wrap(f'<defs>{lg("s",[(0,"#e9b27a"),(1,"#7c3f2c")],False)}</defs><rect width="1280" height="720" fill="url(#s)"/>' + bokeh(22, ['#ffe2b0','#fff1d6'], r=(20,90), op=(.15,.45), f='b9')
    + person(330, 330, 2.0, '#f6c79c', '#b0673f', '#2a150e', '#ece4d8', '#ffffff', 1, True))
S['dusk'] = wrap(f'<defs>{lg("s",[(0,"#2c2350"),(.45,"#c2506a"),(.72,"#ffb36b"),(1,"#6a2f3f")])}</defs><rect width="1280" height="720" fill="url(#s)"/><circle cx="900" cy="410" r="120" fill="#ffe6b0" filter="url(#b9)"/><path d="M0,470 C260,380 420,440 640,430 S1060,370 1280,450 V720 H0Z" fill="#3b1c33"/><path d="M0,560 C300,500 700,560 1280,520 V720 H0Z" fill="#1d0f1e"/>'
    + person(760, 330, 1.05, '#d88c5c', '#4a2030', '#1a0c14', '#241226', '#a14455', 1) + person(1000, 350, 1.0, '#efb184', '#6b3040', '#250f18', '#402040', '#d86a5a', -1, True))
S['lantern'] = wrap('<rect width="1280" height="720" fill="#050506"/><circle cx="900" cy="430" r="190" fill="#7a3f10" filter="url(#b30)" opacity=".55"/><circle cx="900" cy="430" r="60" fill="#ffc067" filter="url(#b30)"/><path d="M870,380 h60 l14,96 h-88z" fill="#ffd58c" opacity=".9"/><path d="M864,372 h72 v10 h-72z M856,476 h88 v12 h-88z" fill="#1d120a"/><path d="M900,300 v72" stroke="#2a1a10" stroke-width="5"/>'
    + person(1080, 330, 1.0, '#b8713d', '#120a08', '#060404', '#0a0808', '#5e3414', -1))
S['kite'] = wrap(f'<defs>{lg("s",[(0,"#1f6fa8"),(1,"#f3d9a4")])}</defs><rect width="600" height="900" fill="url(#s)"/><path d="M400,90 L500,210 L390,350 L300,200Z" fill="#e8402f"/><path d="M400,90 L390,350 M300,200 L500,210" stroke="#7d1a12" stroke-width="5"/><path d="M390,350 C420,480 300,520 290,640" stroke="#fff" stroke-width="4" fill="none"/>' + person(280, 610, .82, '#c98656', '#7c452b', '#1b100c', '#274b2f', '#5f9a5c', 1), 600, 900)
for k, v in S.items(): (OUT/f'{k}.svg').write_text(v)
