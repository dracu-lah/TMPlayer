# Play Store listing art

Draft set for the Google Play listing (T12, 2026-12-05). Nothing is uploaded: the user picks and
uploads in the Play Console. Open `index.html` (static, relative images) to see the whole set.
Every file here stays PNG, at the size it was drawn, never recompressed (Play takes PNG; see
docs/agents/screenshots.md). English captions only; localised sets come later.

## Which file goes in which slot

| Play Console slot | File | Size | Notes |
| --- | --- | --- | --- |
| App icon | `icon-512.png` | 512 x 512, 32 bit PNG | The launcher mark on its own surface, square: Play rounds the corners |
| Feature graphic | `feature-graphic-tv.png` (chosen by the user, 2026-12-07; `feature-graphic.png` is the unused alternative) | 1024 x 500, 24 bit PNG, no alpha | Nothing important near the edges |
| Phone screenshots 1 to 8 | `phone/01-home.png` ... `phone/08-private.png` | 1080 x 1920 (9:16) | Upload in number order: the first three show most |
| 7 inch tablet screenshots | `tablet-7/01-home.png` ... `04-subtitles.png` | 1920 x 1080 (16:9) | |
| 10 inch tablet screenshots | `tablet-10/01-home.png` ... `04-subtitles.png` | 2560 x 1440 (16:9) | Same design, larger |
| Android TV banner | `tv-banner.png` | 1280 x 720, 24 bit PNG, no alpha | Shows the app name, as Play asks |
| Android TV screenshots | `tv/01-home.png` ... `tv/06-search.png` | 1920 x 1080, 24 bit PNG | Unaltered captures of the TV layout: no frame, no caption (Play's TV rule); only the unused alpha channel dropped |

Play's limits checked against: phone 320 to 3,840 px per side and the long side at most twice the
short one; tablets 16:9 or 9:16 (7 inch sides 320 to 3,840 px, 10 inch 1,080 to 7,680 px); TV
banner 1280 x 720; feature graphic 1024 x 500. Re-check the Console's own preview before upload.

## Captions (one idea per image)

| # | Phone | Tablet |
| --- | --- | --- |
| 1 | All your videos. One home. | All your videos. One home. (tablet on a lap) |
| 2 | Every chat, a library. | Every season, in order. |
| 3 | Tap, and it plays. (phone in a hand) | Tap, and it plays. |
| 4 | Resume where you stopped. | Subtitles your way. |
| 5 | Download for later. | |
| 6 | Subtitles and sound, your way. | |
| 7 | Made for the big screen. (living room TV) | |
| 8 | Your chats stay yours. | |

Rules every caption follows (docs/distribution/play.md, store-text.md): no badges, ratings,
laurels, prices or "Free" stickers, no "Best", "#1", "Top", "New" or "Sale", "video" never "film"
or "movie", no real titles, no Telegram name, logo or look.

## Where each picture comes from

- **App screens:** the `promo` build (`./gradlew :app:assemblePromo -PpromoShots`, package
  com.tmplayer.promo) and its demo library (invented videos, the build's own openly licensed art, a
  "Demo" account that signs in to nothing), on the `tmplayer_promo` Pixel 6 emulator, headless.
  `tools/capture.py` sets each form factor with `wm size` and `wm density` (phone 1080x2400 at 420,
  7 inch 1920x1200 at 320, 10 inch 2560x1600 at 320, TV 1920x1080 at 320 with the TV layout
  forced, the way the site's TV shots are taken), turns system demo mode on, hides the system bars
  inside the app (`--ez nobars true`) and writes PNGs to `build/shots/` (outside git). No real
  phone, TV or account.
- **Status bar:** drawn in `src/shot.js` (9:41, signal, wifi, full battery; no carrier,
  notification or alarm). The captures have no system bar or gesture area at all.
- **Backdrops and rooms:** Gemini (`gemini-3-pro-image`), from the generic prompts in
  `prompts.md` only; nothing else was sent. Raw answers in `art/raw/`. Rejected: the first
  `scene-phone-hand-tall` (a visible seam across the frame), regenerated with a reworded prompt.
- **Lifestyle scenes:** `tools/composite.py` finds the green screen, maps our capture onto its four
  corners by a perspective transform, keeps the screen's own shape as the mask, removes green spill
  and adds a faint glare. Output in `art/scenes/` at the scene's full size.
- **Layout:** `src/shot.html` and `src/shot.js`, the captions in `src/shots.js`, the site's Poppins
  font. `tools/render.py` serves the repository locally and renders each image with Chromium
  headless at its exact size, then checks the size.

## Rebuild

```sh
./gradlew :app:assemblePromo -PpromoShots --max-workers=12 -q
emulator -avd tmplayer_promo -port 5558 -no-window -no-audio -gpu host &
python3 -I design/play-store/tools/capture.py --apk app/build/outputs/apk/promo/app-promo.apk
python3 design/play-store/tools/composite.py        # needs Pillow and numpy
python3 -I design/play-store/tools/render.py
python3 -I design/play-store/tools/gen.py <name>    # only to make new art; sends prompts.md text
```

The generated art is original; its licence line belongs in THIRD_PARTY_NOTICES.md (T13).
