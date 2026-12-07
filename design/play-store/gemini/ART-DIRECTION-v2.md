# TMPlayer Play screenshots with Gemini: art direction v2 (sample round)

Owner feedback (2026-12-07): the Google TV glow set (archived in `archive/`) reads as AI generated. What he named: glow outlines and the colour strip, tiny UI text inside lifted cards and the device, saturated gradient backgrounds and mixed hues, generic typography and spacing. He wants the feel of "Apple making screenshots for Android apps", and the official Google ones. This round tests three directions on two shots each; he picks one, then the whole set follows.

Sources: `design/store-references/ANALYSIS.md` and a look at the listings in `design/store-references/img/` (git-ignored, style only, nothing copied): Apple TV and Apple Music (device centred, caption on top), Apple Podcasts, Sports, Invites, Final Cut Camera, Freeform (bare UI), Google Photos, Files, Messages, Clock (tonal flat ground, thin outline phone, medium caption with the key phrase in the primary tone).

## What made the old set look generated, and the rule that replaces it

| Old tell | Rule now |
| --- | --- |
| Glow outline, lifted glow cards | No glow, no neon edge, no lifted or floating cards. The screen sits inside the device at full size. |
| Multicolour strip, mixed hues | One background colour per set. One accent tone, used on one word. |
| Gradient and near-black wash | Flat fill, no gradient, no blur, no vignette, no noise. |
| Tiny UI text inside cards | Whole screen, as large and crisp as the canvas allows, never shrunk into a collage. |
| Generic type and spacing | A fixed measured grid (below): same caption position, same size, same device position on every shot. One neutral sans (Inter or SF Pro style), bold or medium, never light. |

## Rules common to all three

- The real capture is the only source of the screen (Play needs the real app). Every word, poster and icon inside the screen stays exactly as captured. Only the outer screen corners are rounded to follow the device.
- One caption per shot, 3 to 6 words, two lines, centred at the top. "video", never "film" or "movie". No real titles, no other brand's logo, no "New", "#1", "Free", ratings or laurels, no em or en dashes.
- Status bar inside the screen: 9:30, wifi, signal, full battery, no carrier, no notifications. Home only in this round: the player shot has none, because the player hides the system bar and its own title row is at the top.
- No decorative shapes, no hands, no rooms, no second device, no watermark.
- Canvas 1080 x 1920 (9:16). The capture is 1080 x 2400 (9:20), so a whole device 78 percent of the canvas height tall comes out about 66 percent of the width. Apple's own sets use a taller canvas where it is 78 percent wide; Play caps phone shots at 2:1, so this kit keeps the Apple height, top and bottom, and lets the width follow.

## A: Apple dark (references: Apple TV, Final Cut Camera)

| Item | Value |
| --- | --- |
| Background | flat `#000000`, nothing else |
| Device | whole, realistic, dark graphite `#1D1E21`, hairline lighter frame edge `#3A3C40` so it reads on black, thin even bezels, punch-hole camera, no brand mark, no iPhone notch |
| Device geometry | centred, top at 18 percent, bottom at 96 percent of the height, width about 66 percent |
| Screen | the real capture at full size, nothing lifted |
| Caption | top centred, two lines: bold first line, regular second line; each 3.2 percent of the height (about 61 px), line height 1.3; first line starts at 7 percent from the top |
| Colour | text `#FFFFFF`, one accent word `#79D0F5` |
| Shadow, glow | none |

## B: Apple light (references: Apple Music, Podcasts, Sports)

| Item | Value |
| --- | --- |
| Background | flat `#F2F2F2` |
| Device | whole, light silver `#D8D9DC` frame, thin black bezel `#101012`, punch-hole camera, no brand mark |
| Device geometry | same as A |
| Shadow | one soft neutral grey drop shadow: black 12 percent, blur 30 to 40 px, offset about 10 px down; the only shading in the picture |
| Caption | same as A, text `#1D1D1F`, one accent word `#00677F` |

## C: Google calm (references: Photos, Files, Messages, Clock)

| Item | Value |
| --- | --- |
| Background | flat pale tonal tint `#E8F3F7` (white `#FFFFFF` is the fallback) |
| Device | thin flat vector outline, no fill, stroke about 1.2 percent of the device width, `#1F2A30`, flat punch-hole dot, no shadow |
| Device geometry | width 68 percent, centred, top at 22 percent, runs off the bottom edge (about 2.5 percent of its height cropped, the bottom control row stays fully visible) |
| Caption | top centred, two lines, plain medium weight (500) on both, 4 percent of the height (about 77 px), line height 1.25, first line at 7 percent from the top |
| Colour | text `#1B1B1F`, key phrase in the primary tone `#00677F` |
| Shadow, glow, strip | none |

## Never, all directions

No glow, no neon edge, no colour strip, no gradient, no blur, no floating cards, no decorative shapes, no extra devices, no watermark, no logos, no text other than the caption and what is already in the capture.

## After the pick

Claude rewrites the full prompt set (8 phone shots, tablets, feature graphic) in the chosen direction with the same grid, and builds the checklist from the first results. Anything that still drifts from the capture after two tries is taken from the code-rendered set in `design/play-store/`. Tablets and TV stay bare or code-rendered unless the owner says otherwise (Play's tablet rule: no extra text that is not part of the app experience).
