# TMPlayer clay imagery: art direction

Reference (user, 2026-12-07): the hero images on https://milescanner.com/ (landing/hero-card1..5.webp,
card1.webp): glossy soft 3D toy objects on one bold flat colour, one key light, a soft contact shadow.
Copies for study only live in the scratchpad, never in the repo (not ours to ship).

In Gemini, attach 3 or 4 files from `design/clay/reference/` (milescanner hero images, style reference only, not
for shipping, git-ignored) and start the chat with: "Use the attached images only as a style reference (material,
lighting, colour blocking, softness). Create a new, different object in that style." Then paste this block at the
top of EVERY prompt, word for word:

> Style: soft glossy 3D toy clay render, like a premium app illustration. One single object group,
> chunky rounded forms, thick bevels, smooth satin plastic and clay material with a gentle sheen,
> tiny fingerprint-free surface, no texture noise. Camera: eye level, slightly from above (about 15
> degrees), object centred, three-quarter view. Light: one soft key light from the top left, soft fill
> from the right, gentle rim light, soft blurred contact shadow directly under the object. Background:
> one flat solid colour fill edge to edge (the colour is given in the prompt), no gradient, no
> pattern, no vignette. Canvas: square 1254 x 1254 px. Margin: the object fills about 62 percent of
> the canvas, at least 12 percent empty space on every side. Never: no text, no letters, no numbers,
> no logos, no brand marks, no people, no faces, no real titles, no watermark, no extra objects.

Palette (hex), one background per image so the set reads as a family:
- TMPlayer blue `#1B64DA` (brand), sky blue `#79D0F5` (app accent)
- Warm sun `#FFB800`, orange `#FF7A1A`, red `#E5262B`, green `#12A150`, violet `#7B4DFF`
- Object colours stay in the palette; white and cream `#F4EFE6` for neutral parts; ink `#0D0E10` for screens.

Rules from the project (AGENTS.md):
- Say video, never film or movie: no popcorn, no clapperboard, no film reel, no cinema motifs.
- No other brand's logo or look-alike (no Telegram paper plane, no VLC cone, no YouTube play-in-red-rectangle).
  A plain play triangle on a screen or disc is fine.
- Words go in the app and site, never in the image, so every language works.

After generating (the asset-prompts skill, step 4), check each file:
- same angle and light as the others, edges inside the canvas, no text, readable silhouette at 48 px;
- regenerate the outlier, do not retouch around it.
Save as `design/clay/out/<NN>-<name>.png` (full size, no recompression). Shipping files (WebP, 2x of the
widest CSS width, width and height set) are made after you drop the PNGs here.
Background removal for transparent uses is a separate step per asset (the site and app can also use the
coloured tile as is, with rounded corners drawn by the UI).
