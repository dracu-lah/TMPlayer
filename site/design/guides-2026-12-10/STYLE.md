# Style study: tmplayer.org refresh (2026-12-10)

References read with local headless Chromium (Playwright), computed styles only, a few page loads
each. Screenshots beside this file (`ref-*.png`). Nothing copied: no images, no text, no logos; the
numbers and patterns below are what we take.

| Reference | Screenshot | Why it is here |
| --- | --- | --- |
| m3.material.io (home, motion tokens, shape scale) | `ref-m3-home-1440.png`, `ref-m3-home-390.png`, `ref-m3-docs-390.png` | Token source: type scale, shape scale, motion |
| pixelos.net | `ref-pixelos-1440.png` | Device frame and hero feel |
| android.com | `ref-android-1440.png` | Product hero, nav, device row |
| store.google.com (phones) | `ref-store-google-1440.png` | Cards, radii, Google Sans Flex in production |
| developer.android.com | `ref-devandroid-1440.png` | Docs-style article layout |
| grapheneos.org | `ref-grapheneos-1440.png` | Open-source OS site, CSS-drawn Pixel frame |
| evolution-x.org | `ref-evolutionx-1440.png` | ROM site: dark hero, drifting colour blobs |
| lineageos.org | `ref-lineageos-1440.png` | ROM site: tonal bands, tilted device art |

## What each does well

**m3.material.io.** Hero inside one large rounded surface panel (radius 48 at the page edge, 24 on
inner cards) that sits on a slightly different ground, so sections read as panels, not stripes.
Type: Google Sans for display at weight 475, hero 96/96, 72 and 60 at smaller widths; display-l
57/64, display-m 45, display-s 36; headline 32/28/24; title-l 22, title-m 16/500; body 16/24 in
Google Sans Text; label 14/20 and 12/16 at 500. Radii counted on the page: 24 px (71 times), 4, 6,
16, 48. Motion: every transition is `cubic-bezier(0.2, 0, 0, 1)` at 200 ms (103) or 300 ms (24).
Tokens page: durations short 50/100/150/200, medium 250/300/350/400, long 450 to 600, extra long
700 to 1000; easings standard `(0.2,0,0,1)`, standard decelerate `(0,0,0,1)`, standard accelerate
`(0.3,0,1,1)`, emphasized decelerate `(0.05,0.7,0.1,1)`, emphasized accelerate `(0.3,0,0.8,0.15)`,
emphasized = the two-part path `0.05,0 0.133,0.06 0.167,0.4 / 0.208,0.82 0.25,1 1,1`. Shape scale:
0, 4, 8, 12, 16, 20 (large increased), 28, 32 (extra large increased), 48 (extra extra large),
full. Breakpoints 600, 960, 1294. Pill buttons, 56 px hero CTA with 24 px label.

**pixelos.net.** Google Sans Flex throughout: h1 60/72 at 600 with -0.5 px tracking, body 18/28.
Off-centre hero: words left, one Pixel-style phone right (thick black bezel, thin metal rim, punch
hole camera, side buttons), holding a real screen. Big soft "Monet" blobs in the corners, each
rotating 30 s linear, colours drawn from the wallpaper palette. The phone arrives with a
clip-path reveal over 1.1 s `cubic-bezier(0.77, 0.2, 0.05, 1)`. Wide tonal pill CTA. Warm
monochrome palette from one seed: the page is all tones of one hue.

**android.com.** Centered kinetic headline 60/72 weight 400 at -1.5 px tracking, quiet nav (16 px
text links, one dark filled pill on the right). Devices in a row below, cut by the fold, each a
real product render with a real screen. Radii 48 (sections), 16, 8, full. No shadows.

**store.google.com.** Google Sans Flex in production (7,000 nodes). h2 76/84 at 500, -1 px. Card
radius 24 (329) and 28 (174), pills (100 px), surfaces `#F9F9F9` and white, tonal chips
`#D3E3FD`. One elevation shadow only (M3 level 1). Transitions 200 to 300 ms.

**developer.android.com.** Docs: left nav, article column, right "on this page" list, tonal code
and callout blocks. The model for our guide pages.

**grapheneos.org.** Proves a CSS-drawn Pixel frame reads as a real phone: 8 px black bezel, 3 px
grey rim, round camera, two side buttons. Plain, fast. Weak: flat hero, dense nav.

**evolution-x.org.** Dark first: near-black navy ground, very blurred colour blobs drifting 20 to
30 s, outlined pill buttons, one accent word in the headline. Weak: low contrast body, all-caps nav.

**lineageos.org.** Tonal bands in the brand teal, a tilted phone shape as hero art. Weak: thin
Roboto Light headline reads dated.

## Synthesis: what we use

Palette: the app's own Material 3 scheme (`ui/.../theme/Palette.kt`, `TmSchemes`), seed hue
Telegram blue-teal. Light: primary `#00677F`, on-primary white, primary-container `#B6EAFF`,
secondary `#4C616B`, secondary-container `#CFE6F1`, tertiary `#5D5B7D`, tertiary-container
`#E3DFFF`, surface `#F6FAFD`, containers `#F0F4F8 / #EAEEF2 / #E4E9EC / #DEE3E7`, on-surface
`#171C1F`, on-surface-variant `#40484C`, outline `#70787D`, outline-variant `#C0C8CD`. Dark:
primary `#79D0F5`, on-primary `#003546`, primary-container `#004D64`, secondary `#B4CAD6`,
tertiary `#C6C2EA`, surface `#0C0E10`, containers `#15181B / #1A1D20 / #23272A / #2D3134`,
on-surface `#F2F4F5`, on-surface-variant `#AEB5BB`. The old site blue `#1B64DA` stays only in the
clay art and the social cards. Theme follows the system (prefers-color-scheme) with the header
toggle; dark is polished as the first-class look.

Type: Google Sans Flex (OFL 1.1, on Google Fonts since 2025-11), self-hosted, one variable file per
subset (latin, latin-ext, vietnamese), weight axis 400 to 700. Other scripts fall back to the
system UI face, as before. Code: the system monospace stack (Google Sans Code was not added: one
more file for two code spans). Scale (CSS px, fluid between 390 and 1440):

| Role | Size / line | Weight | Tracking |
| --- | --- | --- | --- |
| hero (display) | clamp(44, 7vw, 88) / 1.04 | 560 | -0.025em |
| page h1 | clamp(36, 5vw, 57) / 1.1 | 540 | -0.02em |
| h2 (display-s to m) | clamp(28, 3.4vw, 45) / 1.15 | 520 | -0.015em |
| h3 (title-l) | 22 / 28 | 520 | 0 |
| lede (body-xl) | clamp(18, 1.6vw, 22) / 1.5 | 400 | 0 |
| body | 16 / 1.6 (prose 17 / 1.65) | 400 | 0 |
| label | 14 / 20 | 520 | 0.01em |
| small label | 12 / 16 | 520 | 0.02em |

Shape: the M3 scale as tokens `--shape-xs 4, s 8, m 12, l 16, li 20, xl 28, xli 32, xxl 48, full`.
Cards 28 (xl), media inside cards 20, inset band panels 48 (xxl, 32 on a phone), chips and buttons
full, code and small tiles 12. No sixth invented radius.

Space: a 4 px grid; gutters 16 (under 600), 24 (600 to 959), 32 to 48 (960 and up), as the app's
`Gutter`. Bands 96 to 128 apart on desktop, 64 on a phone.

Surfaces and elevation: separation by tone, never a border plus a shadow. Bands alternate the
surface with an inset rounded panel in surface-container-low (m3.material.io). Cards are M3 filled
cards in surface-container; on hover a state layer (8 per cent on-surface) and a 2 px lift. One
shadow level only, for floating devices and the open menu.

Nav: 64 px top bar, logo left, four text links with an M3 pill state layer, one filled pill
"Download" on the right, the icon buttons (GitHub, language, theme) as 40 px round tonal buttons.
On scroll the bar takes surface-container with a blur-free solid fill.

Buttons: filled (primary), tonal (secondary-container), outlined, text; 48 px high (56 for the hero
CTA), 24 px side padding, label 15/500. Press: the M3 Expressive shape morph, the pill's radius
eases to 12 px over 150 ms on the fast spatial spring and back on release; no scale on the site
(motion.md keeps press scale in the apps).

Footer: one rounded surface-container-low panel (48 radius top corners), topical columns
(Product, Platforms, Guides, Formats, Compare, Community), the legal line under a hairline.

Devices: one family drawn in CSS around real screenshots (no renders, no logos): Pixel-style
phone (radius 13 per cent of width, 2.6 per cent black bezel, 1 px light rim, round punch hole,
two side keys), tablet (same language, 4 per cent bezel, landscape), laptop (screen with 3 per
cent bezel, a thin base with a notch), TV (2 per cent bezel, slim stand). Shadow: one soft
`0 24px 48px -12px` tinted with the on-surface colour at 30 per cent, plus a 1 px inner rim.

Motion (tokens in `styles.css`, rules in `docs/agents/motion.md`):
- Durations: M3 short and medium only for UI (100, 150, 200, 300, 400); 500 to 700 for one-shot
  entrances; idle loops 8 to 60 s.
- Curves: `--ease-standard (0.2,0,0,1)`, `--ease-decel (0.05,0.7,0.1,1)` for arrivals,
  `--ease-accel (0.3,0,0.8,0.15)` for exits, `--ease-emphasized` as a `linear()` of the two-part
  path, and the M3 Expressive springs as `linear()` curves: fast spatial (damping 0.6, stiffness
  800, a small overshoot) for press shape morphs, default spatial (0.8, 380) for cards and
  sheets, effects (1.0, 1600) for colour and opacity.
- Hero: lines rise 0.35 em on emphasized decelerate, 70 ms apart; the headline is never hidden
  (no opacity from zero), so it stays the first paint. Devices arrive on the default spring,
  staggered 90 ms, the largest one without a fade (it can be the LCP).
- Idle: each device floats on its own path (6 to 14 px, 7 to 11 s, its own phase), pointer
  parallax on a mouse (depth 4 to 14 px), scroll parallax on touch through
  `animation-timeline: scroll()`, all paused off screen; background blobs rotate 60 s.
- Scroll reveals: `animation-timeline: view()` where supported, the existing IntersectionObserver
  otherwise.
- Page to page: cross-document View Transitions (`@view-transition { navigation: auto }`), the
  hub card art and the guide's head art share a `view-transition-name`.
- Accordion: height animates with `interpolate-size: allow-keywords` and `::details-content`.
- Reduced motion: no transform, no loops, no view transitions; fades only, 0 to 150 ms.

## What we do not do

- No WebGL, three.js, video above the fold or autoplaying clips in the hero (LCP and TV sticks).
- No glassmorphism or backdrop blur over content; no gradient text; no neon glows (evolution-x).
- No all-caps navigation, no thin light headline weights (lineageos).
- No rendered device mockups with brand logos, no fake app UI: only our real screenshots.
- No drop shadows at all (user, 2026-12-10): cards, buttons, menus, dialogs, devices and pictures
  are separated by tone (surface, surface-container low to highest, primary-container for
  emphasis) and a 1 px outline-variant hairline where a panel floats. Focus rings, the skeleton
  shimmer and a device's 1 px inner rim stay, as they are not decoration.
- No glows, radial gradients, blurred blobs, background shapes or mesh gradients anywhere (user,
  2026-12-10: they read as generated, not as Material 3). The page ground is the flat surface.
- No colour outside the app's scheme (ui/.../theme/Palette.kt, TmSchemes, light and dark): no
  invented accent roles; the only other colours are a partner's own brand (Buy Me a Coffee).
- No idle or time-based motion on pictures or devices (no float, bob, settle or slide-in): a picture
  moves only with the scroll, a few pixels, and runs back when the reader scrolls back.
- No scroll-jacking, no JS animation library, no layout-property animation on hot paths.
- No copy of any reference's images, text, icons or layouts one to one.
