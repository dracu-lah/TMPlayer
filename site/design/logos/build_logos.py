#!/usr/bin/env python3
"""Draws the nine TMPlayer logo concepts and the page that shows them.

Every mark is hand-written SVG geometry below, in a 100 by 100 box. The wordmarks are Poppins
outlines (site/public/fonts) turned into paths with fontTools, so no file needs the font to render.
Run: python3 site/design/logos/build_logos.py
Writes logo-NN-<slug>.svg (light lockup), variants/ (dark lockup, icons, mono, favicon, TV banner)
and index.html.
"""
import math
import os

from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

HERE = os.path.dirname(os.path.abspath(__file__))
FONTS = os.path.join(HERE, '..', '..', 'public', 'fonts')
VAR = os.path.join(HERE, 'variants')

LIGHT = dict(ink='#101216', text='#101216', primary='#1b64da', primary2='#5b8ff0',
             mid='#5b8ff0', soft='#9dc4ff', tint='#d9e6ff', berry='#a63f68',
             amber='#f0a92e', on_primary='#ffffff', teal='#3fc4a3')
DARK = dict(ink='#f2f4f8', text='#f2f4f8', primary='#9dc4ff', primary2='#d4e4ff',
            mid='#6f9fe6', soft='#3d6aa8', tint='#1b3a5f', berry='#ff9cc2',
            amber='#ffd27a', on_primary='#0b1a33', teal='#86e0c8')
TILE_LIGHT = '#ffffff'
TILE_DARK = '#14171d'
THEMED_BG, THEMED_FG = '#d9e6ff', '#06305f'


def mono(color):
    return {k: color for k in LIGHT}


def n(v):
    s = f'{v:.2f}'.rstrip('0').rstrip('.')
    return '0' if s in ('-0', '') else s


# ---------------------------------------------------------------- type

_fonts = {}


def font(weight):
    if weight not in _fonts:
        _fonts[weight] = TTFont(os.path.join(FONTS, f'poppins-{weight}.woff2'))
    return _fonts[weight]


def glyph(ch, weight, size, x, y):
    f = font(weight)
    gs = f.getGlyphSet()
    name = f.getBestCmap()[ord(ch)]
    pen = SVGPathPen(gs, ntos=n)
    s = size / 1000
    gs[name].draw(TransformPen(pen, (s, 0, 0, -s, x, y)))
    return pen.getCommands(), gs[name].width * s


def wordmark(text, weight, size, baseline, color, tracking=0.0, tweak=None, accent=None):
    """Returns (svg, width). tweak(i, cx) gives an extra transform per glyph."""
    out, x = [], 0.0
    cap = size * font(weight)['OS/2'].sCapHeight / 1000
    for i, ch in enumerate(text):
        d, adv = glyph(ch, weight, size, x, baseline)
        fill = accent[1] if accent and i < accent[0] else color
        t = tweak(i, x + adv / 2, baseline, cap) if tweak else ''
        out.append(f'<path fill="{fill}"{t} d="{d}"/>')
        x += adv + tracking * size
    return ''.join(out), x - tracking * size


PIXEL_FONT = {
    'T': ['11111', '00100', '00100', '00100', '00100', '00100', '00100'],
    'M': ['10001', '11011', '10101', '10101', '10001', '10001', '10001'],
    'P': ['11110', '10001', '10001', '11110', '10000', '10000', '10000'],
    'L': ['10000', '10000', '10000', '10000', '10000', '10000', '11111'],
    'A': ['01110', '10001', '10001', '11111', '10001', '10001', '10001'],
    'Y': ['10001', '10001', '01010', '00100', '00100', '00100', '00100'],
    'E': ['11111', '10000', '10000', '11110', '10000', '10000', '11111'],
    'R': ['11110', '10001', '10001', '11110', '10100', '10010', '10001'],
}


def pixel_word(text, top, unit, color, accent=None):
    d, x = [], 0.0
    for i, ch in enumerate(text):
        rows = PIXEL_FONT[ch]
        for r, row in enumerate(rows):
            c = 0
            while c < 5:
                if row[c] == '1':
                    run = c
                    while run < 5 and row[run] == '1':
                        run += 1
                    d.append((i, f'M{n(x + c * unit)},{n(top + r * unit)}h{n((run - c) * unit)}v{n(unit)}h{n(-(run - c) * unit)}z'))
                    c = run
                else:
                    c += 1
        x += 6 * unit
    groups = {}
    for i, seg in d:
        fill = accent[1] if accent and i < accent[0] else color
        groups.setdefault(fill, []).append(seg)
    svg = ''.join(f'<path fill="{f}" d="{"".join(s)}"/>' for f, s in groups.items())
    return svg, x - unit


# ---------------------------------------------------------------- helpers

def poly(pts, fill, join=0, extra=''):
    p = ' '.join(f'{n(x)},{n(y)}' for x, y in pts)
    s = f' stroke="{fill}" stroke-width="{join}" stroke-linejoin="round"' if join else ''
    return f'<polygon points="{p}" fill="{fill}"{s}{extra}/>'


def shift(pts, dx, dy=0):
    return [(x + dx, y + dy) for x, y in pts]


def rounded_poly(pts, d):
    """Closed path through pts with each corner cut back by d and bridged with a quadratic curve."""
    k = len(pts)
    segs = []
    for i in range(k):
        v, p, q = pts[i], pts[i - 1], pts[(i + 1) % k]

        def toward(a, b, dist):
            L = math.hypot(b[0] - a[0], b[1] - a[1])
            return (a[0] + (b[0] - a[0]) * dist / L, a[1] + (b[1] - a[1]) * dist / L)
        segs.append((toward(v, p, d), v, toward(v, q, d)))
    out = f'M{n(segs[0][2][0])},{n(segs[0][2][1])}'
    for a, v, b in segs[1:] + segs[:1]:
        out += f'L{n(a[0])},{n(a[1])}Q{n(v[0])},{n(v[1])} {n(b[0])},{n(b[1])}'
    return out + 'Z'


def lerp(c1, c2, t):
    a = [int(c1[i:i + 2], 16) for i in (1, 3, 5)]
    b = [int(c2[i:i + 2], 16) for i in (1, 3, 5)]
    return '#' + ''.join(f'{round(x + (y - x) * t):02x}' for x, y in zip(a, b))


def knockout(u, shapes):
    """A mask that is white except where shapes (drawn black) cut through."""
    return (f'<mask id="{u}" maskUnits="userSpaceOnUse" x="-20" y="-20" width="140" height="140">'
            f'<rect x="-20" y="-20" width="140" height="140" fill="#fff"/>{shapes}</mask>')


# ---------------------------------------------------------------- the nine marks
# Each takes (palette, is_mono, id prefix) and returns (defs, body) in a 100 by 100 box.

def m01_fader(p, is_mono, u):
    tri = [(42, 33), (68, 50), (42, 67)]
    rect = '<rect x="12" y="16" width="76" height="68" rx="20"/>'
    if is_mono:
        cut = poly(tri, 'none', 10).replace('stroke="none"', 'stroke="#000"')
        return knockout(f'{u}k', cut), f'<g mask="url(#{u}k)" fill="{p["ink"]}">{rect}</g>'
    defs = (f'<linearGradient id="{u}a" x1="0" y1="0" x2="1" y2="1">'
            f'<stop offset="0" stop-color="{p["primary"]}"/><stop offset="1" stop-color="{p["primary2"]}"/></linearGradient>'
            f'<linearGradient id="{u}f" gradientUnits="userSpaceOnUse" x1="44" y1="30" x2="50" y2="70">'
            f'<stop offset="0" stop-color="{p["on_primary"]}"/><stop offset=".55" stop-color="{p["on_primary"]}" stop-opacity=".9"/>'
            f'<stop offset="1" stop-color="{p["on_primary"]}" stop-opacity=".22"/></linearGradient>')
    pts = ' '.join(f'{x},{y}' for x, y in tri)
    body = (f'<g fill="url(#{u}a)">{rect}</g>'
            f'<polygon points="{pts}" fill="none" stroke="url(#{u}f)" stroke-width="10" stroke-linejoin="round"/>')
    return defs, body


def m02_echo(p, is_mono, u):
    def arc(r):
        a = math.radians(48)
        x, y1, y2 = 44 + r * math.cos(a), 50 - r * math.sin(a), 50 + r * math.sin(a)
        return f'M{n(x)},{n(y1)}A{r},{r} 0 0 1 {n(x)},{n(y2)}'
    c1 = p['ink'] if is_mono else p['primary']
    op = '' if is_mono else ' stroke-opacity=".5"'
    body = (poly([(20, 28), (52, 50), (20, 72)], p['ink'], 8)
            + f'<g fill="none" stroke-width="8" stroke-linecap="round">'
            f'<path stroke="{c1}" d="{arc(22)}"/><path stroke="{c1}"{op} d="{arc(34)}"/></g>')
    return '', body


def m03_colorforms(p, is_mono, u):
    c = (p['ink'],) * 3 if is_mono else (p['primary'], p['berry'], p['amber'])
    body = (f'<path fill="{c[0]}" d="M42,20A30,30 0 0 0 42,80Z"/>'
            + poly([(50, 21), (87, 50), (50, 79)], c[1], 4)
            + f'<circle cx="79" cy="23" r="7" fill="{c[2]}"/>')
    return '', body


def m04_phaser(p, is_mono, u):
    t0 = [(50, 18), (84, 50), (50, 82)]
    t1, t2 = shift(t0, -18), shift(t0, -36)
    cols = (p['ink'],) * 3 if is_mono else (p['soft'], p['mid'], p['primary'])
    defs = (knockout(f'{u}k1', poly(t0, '#000', 16))
            + knockout(f'{u}k2', poly(t1, '#000', 16) + poly(t0, '#000', 16)))
    body = (f'<g mask="url(#{u}k2)">{poly(t2, cols[0], 8)}</g>'
            f'<g mask="url(#{u}k1)">{poly(t1, cols[1], 8)}</g>' + poly(t0, cols[2], 8))
    return defs, body


def m05_slant(p, is_mono, u):
    outer = 'M24,14H58A24,24 0 0 1 58,62H42V86H24Z'
    counter = 'M46,27L66,38L46,49Z'
    g = 'transform="translate(-3 0) translate(50 50) skewX(-12) translate(-50 -50)"'
    body = f'<g {g}><path fill="{p["ink"]}" fill-rule="evenodd" d="{outer}{counter}"/>'
    if not is_mono:
        body += f'<path fill="{p["primary"]}" d="{counter}"/>'
    return '', body + '</g>'


def m06_pixel(p, is_mono, u):
    widths = [1, 3, 4, 6, 8, 6, 4, 3, 1]
    d = ''.join(f'M14,{14 + r * 8}h{w * 8}v8h{-w * 8}z' for r, w in enumerate(widths))
    blip = p['ink'] if is_mono else p['amber']
    return '', f'<path fill="{p["ink"] if is_mono else p["primary"]}" d="{d}"/><rect x="86" y="46" width="8" height="8" fill="{blip}"/>'


def m07_cove(p, is_mono, u):
    bubble = ('<rect x="12" y="14" width="76" height="62" rx="22"/>'
              '<polygon points="16,88 22,62 42,70" stroke-width="6" stroke-linejoin="round"/>')
    cuts = poly([(42, 30), (66, 45), (42, 60)], '#000', 6) + '<circle cx="86" cy="16" r="16" fill="#000"/>'
    main = p['ink'] if is_mono else p['primary']
    dot = p['ink'] if is_mono else p['amber']
    body = (f'<g mask="url(#{u}k)" fill="{main}" stroke="{main}">{bubble}</g>'
            f'<circle cx="86" cy="16" r="9" fill="{dot}"/>')
    return knockout(f'{u}k', cuts), body.replace('<rect ', '<rect stroke="none" ')


def m08_pebble(p, is_mono, u):
    d = rounded_poly([(22, 9), (94, 50), (22, 91)], 22)
    rot = 'transform="rotate(-6 50 50)"'
    if is_mono:
        return '', f'<path {rot} fill="{p["ink"]}" d="{d}"/>'
    defs = (f'<radialGradient id="{u}b" cx="34" cy="26" r="70" gradientUnits="userSpaceOnUse">'
            f'<stop offset="0" stop-color="{p["primary2"]}"/><stop offset=".75" stop-color="{p["primary"]}"/>'
            f'<stop offset="1" stop-color="{lerp(p["primary"], "#3a2a8f", .35)}"/></radialGradient>'
            f'<radialGradient id="{u}t" cx="72" cy="68" r="30" gradientUnits="userSpaceOnUse">'
            f'<stop offset="0" stop-color="{p["teal"]}" stop-opacity=".75"/>'
            f'<stop offset="1" stop-color="{p["teal"]}" stop-opacity="0"/></radialGradient>'
            f'<linearGradient id="{u}h" x1="0" y1="0" x2="0" y2="1">'
            f'<stop offset="0" stop-color="#fff" stop-opacity=".55"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>')
    body = (f'<ellipse cx="54" cy="91" rx="26" ry="3.5" fill="{p["ink"]}" fill-opacity=".12"/>'
            f'<g {rot}><path fill="url(#{u}b)" d="{d}"/><path fill="url(#{u}t)" d="{d}"/>'
            f'<path fill="url(#{u}h)" transform="translate(9 9) scale(.62)" d="{rounded_poly([(28, 16), (80, 44), (28, 60)], 18)}"/></g>')
    return defs, body


def m09_naive(p, is_mono, u):
    body_d = ('M20,30C40,27 64,29 82,30C87,31 88,35 87,40C88,55 87,70 86,78C85,83 82,85 77,84'
              'C60,85 38,86 22,84C17,84 14,81 15,76C14,62 15,46 15,37C15,32 16,30 20,30Z')
    screen = ('M26,39C38,38 52,38 63,39C66,40 67,42 67,45C67,55 68,64 66,70C66,73 64,74 61,74'
              'C50,75 38,75 28,74C25,74 24,72 24,69C24,60 23,50 24,43C24,40 24,39 26,39Z')
    knobs = ''.join(f'M71.5,{y}a4.5,4.5 0 1 0 9,0a4.5,4.5 0 1 0 -9,0Z' for y in (46, 62))
    tri = poly([(40, 47), (55, 56.5), (40, 66)], p['ink'] if is_mono else p['text'], 5)
    ant = (f'<path fill="none" stroke="{p["ink"]}" stroke-width="6" stroke-linecap="round" '
           f'd="M42,30Q37,20 29,12M56,30Q62,21 71,13"/>')
    main = p['ink'] if is_mono else p['primary']
    out = ant + f'<path fill="{main}" fill-rule="evenodd" d="{body_d}{screen}{knobs}"/>'
    if not is_mono:
        out += (f'<path transform="translate(1.6 1.4)" fill="{p["tint"]}" d="{screen}"/>'
                f'<path transform="translate(1.2 1.2)" fill="{p["amber"]}" d="{knobs}"/>')
    return '', out + tri


# ---------------------------------------------------------------- concepts

LL = 'https://www.logolounge.com/trend/2026-logo-trend-report'
KITTL = 'https://www.kittl.com/blogs/logo-design-trends-2026-dsi/'
VP = 'https://www.vistaprint.com/hub/logo-design-trends'
LOVART = 'https://www.lovart.ai/blog/logo-design-trends-2027'


def tw_slant(i, cx, base, cap):
    if i != 2:
        return ''
    return f' transform="translate({n(cx)} {n(base)}) skewX(-14) translate({n(-cx)} {n(-base)})"'


JIT = [(-3, 0), (2, -1.2), (-1.5, 1), (3, 0), (-2, -1.4), (1.5, 1), (-2.5, 0), (2, -1)]


def tw_naive(i, cx, base, cap):
    a, dy = JIT[i % len(JIT)]
    return f' transform="translate(0 {dy}) rotate({a} {n(cx)} {n(base - cap / 2)})"'


CONCEPTS = [
    dict(num='01', slug='fader', name='Fader', mark=m01_fader, r=42,
         trend='Faders', source='LogoLounge 2026 Logo Trend Report', url=LL,
         why='The screen and play you have now, redrawn as one monoline play that fades into the screen: the gradient is a layer, the knocked out outline is the mark.',
         word=dict(text='TMPlayer', weight=600)),
    dict(num='02', slug='echo', name='Echo', mark=m02_echo, r=41,
         trend='Echo Arcs', source='LogoLounge 2026 Logo Trend Report', url=LL,
         why='A play button sending two arcs outward: the video reaching the TV, the desktop and the phone from one place.',
         word=dict(text='TMPlayer', weight=500, tracking=.01)),
    dict(num='03', slug='colorforms', name='Colorforms', mark=m03_colorforms, r=40,
         trend='Colorforms', source='LogoLounge 2026 Logo Trend Report', url=LL,
         why='Three toy-block shapes, a half disc, a play and a dot, held apart by negative space; friendly, Bauhaus, and it survives one colour because the gaps carry it.',
         word=dict(text='tmplayer', weight=600, lower=True)),
    dict(num='04', slug='phaser', name='Phaser', mark=m04_phaser, r=46,
         trend='Phasers', source='LogoLounge 2026 Logo Trend Report', url=LL,
         why='The play shown as three staged frames, like a flipbook: motion built into the still mark, ready to animate frame by frame.',
         word=dict(text='TMPlayer', weight=600, accent=2)),
    dict(num='05', slug='slant', name='Slant P', mark=m05_slant, r=44,
         trend='Slant Break', source='LogoLounge 2026 Logo Trend Report', url=LL,
         why='A heavy upright wordmark where only the P leans forward, and the P alone is the icon, its counter a play triangle.',
         word=dict(text='TMPLAYER', weight=700, tracking=-.01, tweak=tw_slant)),
    dict(num='06', slug='pixel', name='Pixel', mark=m06_pixel, r=45,
         trend='Pixel Sharp', source='Vistaprint, 10 logo design trends for 2026', url=VP,
         why='A play built on the screen grid, with one amber pixel as the playhead and a matching bitmap wordmark: crisp at 16 px by design.',
         word=dict(pixel=True, text='TMPLAYER')),
    dict(num='07', slug='cove', name='Chat Cove', mark=m07_cove, r=50,
         trend='Coves', source='Kittl, logo design trends 2026', url=KITTL,
         why='A speech bubble with the play bitten out of it and a cove for an unread dot: videos that already sit in your own chats, said without any messenger\'s logo.',
         word=dict(text='TMPlayer', weight=500)),
    dict(num='08', slug='pebble', name='Pebble', mark=m08_pebble, r=42,
         trend='Roll Over', source='LogoLounge 2026 Logo Trend Report', url=LL,
         why='A soft, rolled play you want to press, with tactile light and an aurora tint as layers; the flat pebble underneath is the whole mark.',
         word=dict(text='tmplayer', weight=600, lower=True)),
    dict(num='09', slug='naive', name='Naive TV', mark=m09_naive, r=48,
         trend='Naive marks', source='Kittl, logo design trends 2026', url=KITTL,
         why='A hand-drawn TV set with a play on screen and a slightly off-register print: human, warm, and it says TV, the hardest platform, first.',
         word=dict(text='TMPlayer', weight=600, tweak=tw_naive)),
]

# Ranked best first; the reason is shown on the page.
RANKING = [
    ('07', 'Tells the real story (your chats, a play) in two shapes, holds at 16 px and in one colour, and looks like nothing else in the video category.'),
    ('05', 'The most ownable: a letter only TMPlayer has, a bold wordmark that reads from the sofa, and a P icon that works in any mask.'),
    ('01', 'The safe evolution of today\'s screen and play, so users recognise it, with the fade as an optional layer.'),
    ('09', 'The warmest and the most TV-first, but the antennas and knobs blur below 24 px, so it needs a simpler small size.'),
    ('02', 'Clear and calm, but arcs beside a play read as casting or a podcast, so it is less ownable.'),
    ('04', 'Good for motion, but the stacked frames read as fast forward at small sizes.'),
    ('03', 'Charming and distinct, yet abstract: nothing says video until you see the play.'),
    ('06', 'Crisp at 16 px, but pixel looks are a fashion that dates quickly and the bitmap wordmark is hard to read on TV.'),
    ('08', 'The 3D treatment is lovely, but with the layers off it is a generic play button anyone could own.'),
]


# ---------------------------------------------------------------- composition

def mark_group(c, p, is_mono, uid, transform=''):
    defs, body = c['mark'](p, is_mono, uid)
    t = f' transform="{transform}"' if transform else ''
    return f'<defs>{defs}</defs>' if defs else '', f'<g{t}>{body}</g>'


def lockup_parts(c, p, uid):
    defs, mark = mark_group(c, p, False, uid)
    w = c['word']
    gap = 22
    if w.get('pixel'):
        unit = 42 / 7
        word, ww = pixel_word(w['text'], 50 - 21, unit, p['text'])
    elif w.get('lower'):
        size = 70
        base = 50 + size * font(w['weight'])['OS/2'].sxHeight / 2000
        word, ww = wordmark(w['text'], w['weight'], size, base, p['text'], w.get('tracking', 0))
    else:
        size = 60
        base = 50 + size * font(w['weight'])['OS/2'].sCapHeight / 2000
        acc = (w['accent'], p['primary']) if w.get('accent') else None
        word, ww = wordmark(w['text'], w['weight'], size, base, p['text'], w.get('tracking', 0),
                            w.get('tweak'), acc)
    width = 100 + gap + ww + 6
    return defs + mark + f'<g transform="translate({100 + gap} 0)">{word}</g>', width


def svg(w, h, inner, title='TMPlayer'):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {n(w)} {n(h)}" width="{n(w)}" height="{n(h)}" '
            f'role="img"><title>{title}</title>{inner}</svg>\n')


def icon(c, p, bg, is_mono=False, scale=None, rx=0):
    s = scale if scale is not None else min(33 / c['r'], .66)
    defs, g = mark_group(c, p, is_mono, 'i', f'translate(54 54) scale({n(s)}) translate(-50 -50)')
    r = f' rx="{rx}"' if rx else ''
    return svg(108, 108, f'<rect width="108" height="108"{r} fill="{bg}"/>' + defs + g)


def write(path, text):
    with open(path, 'w', encoding='utf-8') as fh:
        fh.write(text)


def build():
    os.makedirs(VAR, exist_ok=True)
    for c in CONCEPTS:
        base = f"{c['num']}-{c['slug']}"
        inner, w = lockup_parts(c, LIGHT, 'l')
        write(os.path.join(HERE, f'logo-{base}.svg'), svg(w, 100, inner))
        inner_d, wd = lockup_parts(c, DARK, 'd')
        write(os.path.join(VAR, f'{base}-lockup-dark.svg'), svg(wd, 100, inner_d))
        defs, g = mark_group(c, LIGHT, False, 'm')
        write(os.path.join(VAR, f'{base}-mark.svg'), svg(100, 100, defs + g))
        defs, g = mark_group(c, mono('#000000'), True, 'm')
        write(os.path.join(VAR, f'{base}-mono.svg'), svg(100, 100, defs + g))
        write(os.path.join(VAR, f'{base}-icon-light.svg'), icon(c, LIGHT, TILE_LIGHT))
        write(os.path.join(VAR, f'{base}-icon-dark.svg'), icon(c, DARK, TILE_DARK))
        write(os.path.join(VAR, f'{base}-icon-themed.svg'), icon(c, mono(THEMED_FG), THEMED_BG, True))
        write(os.path.join(VAR, f'{base}-favicon.svg'),
              icon(c, DARK, TILE_DARK, scale=min(47 / c['r'], 1.08), rx=24))
        sc = min(232 / wd, .82)
        tx, ty = (320 - wd * sc) / 2, (180 - 100 * sc) / 2
        tv = (f'<rect width="320" height="180" fill="{TILE_DARK}"/>'
              f'<g transform="translate({n(tx)} {n(ty)}) scale({n(sc)})">{lockup_parts(c, DARK, "t")[0]}</g>')
        write(os.path.join(VAR, f'{base}-tv-banner.svg'), svg(320, 180, tv))
    write(os.path.join(HERE, 'index.html'), page())


# ---------------------------------------------------------------- page

def card(c):
    b = f"{c['num']}-{c['slug']}"
    v = f'variants/{b}'
    rank = [k for k, _ in RANKING].index(c['num']) + 1
    return f'''
<article class="card" id="c{c['num']}">
  <header class="card-head">
    <span class="num">{c['num']}</span>
    <h2>{c['name']}</h2>
    <span class="rank" title="Recommendation rank">#{rank}</span>
  </header>
  <p class="trend">Trend: <a href="{c['url']}">{c['trend']}</a>, {c['source']}</p>
  <p class="why">{c['why']}</p>

  <div class="lockups">
    <div class="panel on-light"><img src="logo-{b}.svg" alt="{c['name']} lockup on light"></div>
    <div class="panel on-dark"><img src="{v}-lockup-dark.svg" alt="{c['name']} lockup on dark"></div>
  </div>

  <div class="navmock">
    <img src="logo-{b}.svg" alt="">
    <nav><span>Features</span><span>Download</span><span>Support</span></nav>
    <span class="cta">Get the app</span>
  </div>

  <div class="row small">
    <figure><div class="tab"><img src="{v}-favicon.svg" width="16" height="16" alt=""><span>TMPlayer</span></div><figcaption>16 favicon</figcaption></figure>
    <figure><canvas class="zoom" width="16" height="16" data-src="{v}-favicon.svg"></canvas><figcaption>16 at 4x</figcaption></figure>
    <figure><img class="squircle" src="{v}-icon-light.svg" width="48" height="48" alt=""><figcaption>48</figcaption></figure>
    <figure><img class="squircle" src="{v}-icon-dark.svg" width="48" height="48" alt=""><figcaption>48 dark</figcaption></figure>
    <figure><img class="monoicon" src="{v}-mono.svg" width="48" height="48" alt=""><figcaption>mono</figcaption></figure>
    <figure><img class="circle" src="{v}-icon-themed.svg" width="48" height="48" alt=""><figcaption>themed</figcaption></figure>
  </div>

  <div class="row big">
    <figure><img class="squircle" src="{v}-icon-light.svg" width="192" height="192" alt=""><figcaption>192 light, squircle</figcaption></figure>
    <figure class="safe"><img class="circle" src="{v}-icon-dark.svg" width="192" height="192" alt=""><figcaption>192 dark, circle, safe zone</figcaption></figure>
  </div>

  <figure class="tv"><img src="{v}-tv-banner.svg" width="320" height="180" alt=""><figcaption>Android TV banner 320 x 180</figcaption></figure>
</article>'''


def page():
    by_num = {c['num']: c for c in CONCEPTS}
    ranking = ''.join(
        f'<li><a href="#c{k}"><img src="variants/{k}-{by_num[k]["slug"]}-icon-dark.svg" width="22" height="22" alt="">'
        f'<b>{by_num[k]["name"]}</b></a> {why}</li>' for k, why in RANKING)
    cards = ''.join(card(c) for c in CONCEPTS)
    return f'''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>TMPlayer Logo Concepts</title>
<style>
@font-face {{ font-family: "Poppins"; font-weight: 400; src: url("../../public/fonts/poppins-400.woff2") format("woff2"); }}
@font-face {{ font-family: "Poppins"; font-weight: 600; src: url("../../public/fonts/poppins-600.woff2") format("woff2"); }}
:root {{
  --bg: #f0f3f8; --card: #ffffff; --ink: #101216; --muted: #545a64; --line: #dfe5ef;
  --primary: #1b64da; --dark: #14171d; --tile: #ffffff;
  font-family: "Poppins", Roboto, "Helvetica Neue", system-ui, sans-serif;
}}
* {{ box-sizing: border-box; }}
body {{ margin: 0; background: var(--bg); color: var(--ink); }}
.wrap {{ max-width: 1480px; margin: 0 auto; padding: 32px 16px 64px; }}
h1 {{ font-size: 28px; margin: 0 0 4px; }}
.lede {{ color: var(--muted); margin: 0 0 20px; font-size: 14px; max-width: 80ch; }}
.ranking {{ background: var(--card); border: 1px solid var(--line); border-radius: 16px; padding: 16px 20px; margin-bottom: 24px; }}
.ranking h2 {{ font-size: 16px; margin: 0 0 8px; }}
.ranking ol {{ margin: 0; padding-left: 22px; font-size: 13px; color: var(--muted); columns: 2; column-gap: 32px; }}
.ranking li {{ margin: 0 0 8px; break-inside: avoid; line-height: 1.5; }}
.ranking a {{ color: var(--ink); text-decoration: none; margin-right: 6px; }}
.ranking a b {{ margin-left: 6px; }}
.ranking li img {{ border-radius: 7px; vertical-align: middle; }}
.grid {{ display: grid; grid-template-columns: repeat(auto-fill, minmax(440px, 1fr)); gap: 20px; }}
.card {{ background: var(--card); border: 1px solid var(--line); border-radius: 20px; padding: 18px; display: flex; flex-direction: column; gap: 12px; min-width: 0; }}
.card-head {{ display: flex; align-items: baseline; gap: 10px; }}
.card-head h2 {{ font-size: 20px; margin: 0; flex: 1; }}
.num {{ font-size: 13px; color: var(--muted); font-variant-numeric: tabular-nums; }}
.rank {{ font-size: 12px; font-weight: 600; color: var(--primary); background: #d9e6ff; border-radius: 99px; padding: 2px 10px; }}
.trend {{ margin: 0; font-size: 13px; color: var(--muted); }}
.trend a {{ color: var(--primary); }}
.why {{ margin: 0; font-size: 13px; line-height: 1.5; min-height: 3em; }}
.lockups {{ display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }}
.panel {{ border-radius: 12px; height: 92px; display: grid; place-items: center; padding: 12px; }}
.panel img {{ max-width: 100%; max-height: 44px; }}
.on-light {{ background: #fff; border: 1px solid var(--line); }}
.on-dark {{ background: #101216; }}
.navmock {{ display: flex; align-items: center; gap: 12px; border: 1px solid var(--line); border-radius: 12px; padding: 10px 12px; background: #fff; }}
.navmock > img {{ height: 26px; }}
.navmock nav {{ display: flex; gap: 12px; flex: 1; justify-content: flex-end; font-size: 12px; color: var(--muted); }}
.cta {{ font-size: 12px; font-weight: 600; color: #fff; background: var(--primary); border-radius: 99px; padding: 5px 12px; white-space: nowrap; }}
.row {{ display: flex; gap: 10px; align-items: flex-end; flex-wrap: wrap; }}
.row.big {{ gap: 16px; }}
figure {{ margin: 0; display: flex; flex-direction: column; align-items: center; gap: 6px; }}
figcaption {{ font-size: 11px; color: var(--muted); text-align: center; }}
.squircle {{ border-radius: 22.4%; box-shadow: 0 0 0 1px var(--line); }}
.circle {{ border-radius: 50%; box-shadow: 0 0 0 1px var(--line); }}
.monoicon {{ background: #fff; border: 1px dashed var(--line); border-radius: 8px; }}
.safe {{ position: relative; }}
.safe::after {{ content: ""; position: absolute; top: 0; left: 50%; width: 192px; height: 192px; transform: translateX(-50%);
  background: radial-gradient(circle, transparent calc(30.56% - 1px), rgba(255, 210, 122, .9) calc(30.56% - 1px), rgba(255, 210, 122, .9) 30.56%, transparent 30.56%); pointer-events: none; }}
.tab {{ display: flex; align-items: center; gap: 6px; background: #dfe5ef; border-radius: 8px 8px 0 0; padding: 6px 10px; font-size: 12px; height: 48px; }}
.zoom {{ width: 48px; height: 48px; image-rendering: pixelated; box-shadow: 0 0 0 1px var(--line); }}
.tv img {{ width: 100%; max-width: 320px; height: auto; border-radius: 10px; }}
.notes {{ font-size: 12px; color: var(--muted); margin-top: 24px; }}
@media (max-width: 520px) {{ .grid {{ grid-template-columns: 1fr; }} .ranking ol {{ columns: 1; }} .lockups {{ grid-template-columns: 1fr; }} }}
</style>
</head>
<body>
<div class="wrap">
  <h1>TMPlayer logo concepts</h1>
  <p class="lede">Nine directions, each from a 2026 or 2027 trend (sources in <a href="reference/notes.md">reference/notes.md</a>).
  Every mark is drawn to work flat in one colour and inside a circle or squircle; gradients, light and texture are layers on top.
  The yellow ring on the dark 192 icon is Android's 66 of 108 safe zone.</p>
  <section class="ranking"><h2>Recommendation, best first</h2><ol>{ranking}</ol></section>
  <div class="grid">{cards}
  </div>
  <p class="notes">Generated by build_logos.py. Wordmarks are Poppins outlines (OFL), converted to paths.</p>
</div>
<script>
for (const cv of document.querySelectorAll('canvas.zoom')) {{
  const img = new Image();
  img.onload = () => {{ const x = cv.getContext('2d'); x.clearRect(0, 0, 16, 16); x.drawImage(img, 0, 0, 16, 16); }};
  img.src = cv.dataset.src;
}}
</script>
</body>
</html>
'''


if __name__ == '__main__':
    build()
