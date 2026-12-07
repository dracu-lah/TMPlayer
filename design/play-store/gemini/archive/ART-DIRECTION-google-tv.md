# TMPlayer Play screenshots with Gemini: art direction

Reference (owner, 2026-12-07): the Google TV listing on Google Play (`design/store-references/img/play-googletv/p01..p06.png`,
git-ignored, style only, never copy a word, logo or app screen from it). Analysis: `design/store-references/ANALYSIS.md`.

## The key rule

Google Play requires screenshots to show the real app. Gemini must NOT invent the interface. Every prompt is an IMAGE-EDIT
prompt: the owner attaches the REAL capture (file named in the prompt, from `inputs/`) and Gemini only adds the black background,
the top strip, the caption, the device outline, the lifted glow card and the glow. Every pixel of the captured UI, every word and
icon in it stays unchanged. The first constraint of every prompt is, word for word:

> Use the attached screenshot as the only source of the app screen. Do not redraw, restyle, translate or add any UI, text, posters or icons. Copy the lifted card from the attached screenshot exactly.

Gemini may still alter small text. Any shot where the UI drifted (a changed word, a redrawn poster, a new icon, a moved button) must be
redone, or replaced by the code-rendered shot of the same slot in `design/play-store/` (phone/, tablet-7/, tablet-10/, feature-graphic*.png).

## The look (reused word for word in every prompt)

> Style: flat, calm app-store screenshot in the look of a Google TV Play listing. Near-black background. A thin multicolour strip along the very top edge (about 0.6 percent of the canvas height, full width, a smooth horizontal gradient through four colours: teal #79D0F5, violet #7B4DFF, coral #FF7A1A, green #12A150; the strip fades softly into the black over the next 5 percent of the height). One large centred white caption in a clean geometric sans (regular weight, like Poppins or Google Sans, not bold, not italic), pure white #FFFFFF, about 5.5 percent of the canvas height per line, line height 1.2, no shadow. A plain flat vector device outline, dark grey #2B2D31, thin stroke (about 2 percent of the device width), rounded corners (about 9 percent of the device width for a phone), a small punch-hole camera, no shadow, no reflection, no hands, no photo of a real device. ONE section of the app screen is lifted out as a larger rounded card (corner radius about 4 percent of the card width) with a thin glowing outline (about 3 px) in the glow colour given in the prompt and a soft outer glow of the same colour (about 40 px blur, 60 percent opacity); the card overlaps the device edge. Everything inside the device and inside the card is the real app capture, untouched.

- Strip colours (four, TMPlayer tones): teal #79D0F5, violet #7B4DFF, coral #FF7A1A, green #12A150. Not Google's blue, red, yellow, green set.
  The order rotates per shot (given in each prompt) so the set does not look stamped.
- Background: near-black #050506, flat.
- Glow colours per shot (all different): teal #79D0F5, violet #7B4DFF, amber #FFB800, coral #FF7A1A, green #12A150, red #E5262B, blue #1B64DA
  (phone 02 to 08); tablets teal, violet, green, coral; feature graphics teal and amber.
- Caption: white #FFFFFF, regular weight, 5 to 6 percent of the canvas height per line (phone two lines, tablet one line), centred.
  3 to 6 words, from `design/play-store/README.md`. Subline (smaller, light grey #B8BCC4) only on phone 04 and phone 08.
  Tablet 04 has no caption in the README set: "Subtitles, your way." was added for this look, change it if you prefer none.
- Device: plain vector outline, set low and cropped at the bottom of the canvas; status bar 9:30, wifi, signal, full battery,
  no carrier, no notifications.
- Lifted card: one section of the same capture, 1.2 times larger, rounded, glow outline, overlapping the device edge.
- Shot 01 is a wall of rounded poster tiles (cut from the real chat grid) plus the TMPlayer icon and one line. Shot 07 is a phone plus a big-screen outline.

## Rules from the project (AGENTS.md, play.md)

- "video", never "film" or "movie". No real titles (the demo captures use invented ones). No Telegram or other brand's name, logo or look.
- No "New", "#1", "Free", "Best", "Top", "Sale", ratings, laurels, prices. No Google TV mark, Chromecast or remote.
- No em dash or en dash anywhere.

## Sizes

| Slot | Canvas | Files |
| --- | --- | --- |
| Phone 01 to 08 | 1080 x 1920 (9:16) | `out/phone-NN-name.png` |
| 7 inch tablet 01 to 04 | 1920 x 1080 (16:9) | `out/tab7-NN-name.png` |
| 10 inch tablet 01 to 04 | 2560 x 1440 (16:9), ask for the highest resolution | `out/tab10-NN-name.png` |
| Feature graphic | 1024 x 500, no transparency | `out/feature-graphic-tv.png`, `out/feature-graphic.png` |

Gemini may not return the exact pixel size. Ask for the largest, save it as it is, and tell Claude: no re-encoding is done here, and
a size Play rejects is fixed by redoing the shot or using the code-rendered one.

## Owner check after every output (compare with the capture side by side)

1. Same poster art on every tile, same colours, same crops.
2. Same words: every label, title, tag, time and number in the device and in the card is letter for letter the capture's.
3. Same icons, same buttons, same order and spacing, nothing added, nothing missing, nothing translated.
4. The lifted card is exactly that section of the capture, only larger.
5. Caption is exactly the one in the prompt, with no em or en dash. No extra text, badge, logo or watermark.
6. Status bar 9:30, no carrier. Edges inside the canvas, nothing important in the outer 7 percent of a feature graphic.
7. Anything changed: regenerate. Still drifting after 2 tries: use the code-rendered shot of that slot.
