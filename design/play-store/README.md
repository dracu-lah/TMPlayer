# Play Store listing art

The Google Play listing set. On 2026-12-07 it was redrawn in the system of the Google TV phone listing
(`design/store-references/ANALYSIS.md`). The owner preferred that system to the earlier tonal set, which
is still in git history. Nothing here is uploaded: the user picks the images and uploads them in the
Play Console. Open `index.html` (static, relative images) to see the whole set.

Every file stays PNG, at the size it was drawn, and is never recompressed (Play takes PNG; see
docs/agents/screenshots.md). Captions are English only; localised sets come later.

## Which file goes in which slot

| Play Console slot | File | Size | Notes |
| --- | --- | --- | --- |
| App icon | `icon-512.png` | 512 x 512, 32 bit PNG | Unchanged since 2026-12-05. The mark on its own surface, square: Play rounds the corners |
| Feature graphic | `feature-graphic-tv.png` (chosen by the user, 2026-12-07) | 1024 x 500, 24 bit PNG, no alpha | TV-led. `feature-graphic.png` is the phone-led alternative and is not uploaded |
| Phone screenshots 1 to 8 | `phone/01-home.png` ... `phone/08-private.png` | 1080 x 1920 (9:16) | Upload in number order: the first three show most |
| 7 inch tablet screenshots | `tablet-7/01-home.png` ... `04-subtitles.png` | 1920 x 1080 (16:9) | |
| 10 inch tablet screenshots | `tablet-10/01-home.png` ... `04-subtitles.png` | 2560 x 1440 (16:9) | Same design, drawn from the 10 inch captures |
| Android TV banner | `tv-banner.png` | 1280 x 720, 24 bit PNG, no alpha | Unchanged since 2026-12-05. Shows the app name, as Play asks |
| Android TV screenshots | `tv/01-home.png` ... `tv/06-search.png` | 1920 x 1080, 24 bit PNG | Unaltered captures of the TV layout, with no frame, caption or backdrop. Unchanged by the 2026-12-07 redraw |

Play's limits, checked:

- Phone: 320 to 3,840 px per side, and the long side at most twice the short one.
- Tablets: 16:9. The 7 inch sides are 320 to 3,840 px; the 10 inch sides are 1,080 to 7,680 px.
- TV banner: 1280 x 720.
- Feature graphic: 1024 x 500 with no alpha, focal point central, nothing important in the outer
  7 per cent (kept clear of the outer 12 per cent here).

Re-check the Console's own preview before upload.

## The system

- **Ground:** near black (#050507).
- **Strip:** a thin strip along the top edge, 0.55 per cent of the height. It uses two of the app's
  accent tones, or all four on the first phone shot and the feature graphics, with a faint haze
  fading out under it. The tones are the dark theme primaries in
  `ui/src/shared/kotlin/com/tmplayer/ui/theme/Palette.kt`: blue #79D0F5, violet #D6BAFF,
  coral #FFB68D and green #65DCA8, plus amber #F0BF5E and white for two glows.
- **Caption:** large, centred, white (#F2F4F5), Poppins regular, 3 to 6 words.
  - Phone: 2 lines at 86 px.
  - Tablets: one line at 54 base units.
- **Device:** a plain vector device lower in the frame and cropped by the bottom edge: a thin grey rim,
  a black bezel and the real capture. The phone gets a punch-hole camera, a side key and a status bar
  reading 9:30 with wifi and a full battery; the TV gets a low foot. There is no brand look.
- **Glow card:** one real section of the same capture, lifted out over its own place.
  - Size: 1.15 to 1.4 times its size in the device. The crop itself is never upscaled past 1.03.
  - Outline: a 3.5 px line (4 px on the 10 inch set) in one accent tone, just outside the crop so it
    never covers the section, with a soft glow in the same tone and a deep shadow.
  - Each shot lifts a different section with a different tone.
- **No photos, no generated art, no recolouring.** No other brand's name, logo or look, no Google
  colours and no Google TV mark.

## Captions and layouts

| # | Phone caption | Device | Lifted card (tone) |
| --- | --- | --- | --- |
| 1 | Your videos, on every screen. | No device. A wall of real cards (tablet Continue watching, TV chat tiles, phone poster cards) above the mark | none, all four tones in the strip |
| 2 | Every chat, a library. | A chat's videos | The first poster row (blue) |
| 3 | Tap, and it plays. | The player | The transport row (violet) |
| 4 | Resume where you stopped. | Home | Continue watching (coral) |
| 5 | Download for later. | Downloads | One download card (amber) |
| 6 | Subtitles and sound, your way. | The subtitle sheet | Its track list and timing (white) |
| 7 | Made for every screen. | A drawn TV, tablet and phone, each with its own real capture | none |
| 8 | Your chats stay yours. | Privacy and lock | The App lock group: PIN and allowed chats (green) |

| # | Tablet caption, 7 and 10 inch | Device | Lifted card (tone) |
| --- | --- | --- | --- |
| 1 | All your videos, one home. | Home | Continue watching (blue) |
| 2 | Tap, and it plays. | The loader | The resume panel (violet) |
| 3 | Every season, in order. | The player | The episodes panel (coral) |
| 4 | none | none: the player with the subtitle sheet, bare and full bleed | none |

TV order: Home, a chat's videos, the next-up card, player, subtitles, search in a chat. The series
page is left out because it credits its metadata source with that service's logo.

Feature graphics: the mark and "Your videos, on every screen." sit on the left, inside the safe zone.
`feature-graphic-tv.png` has a drawn TV with TV Home and its Continue watching row lifted in blue;
`feature-graphic.png` has a phone with a chat's videos and its first poster row lifted.

Every caption follows the rules in docs/distribution/play.md, store-text.md and ANALYSIS.md:

- 3 to 6 words, and no subline.
- No badges, ratings, laurels, prices, "Free", "Best", "#1", "Top", "New" or "Sale".
- "video", never "film" or "movie".
- No real titles.
- No Telegram or other brand's name, logo or look.
- No em or en dashes.

## How it is made

- **App screens:**
  - The `promo` build (`./gradlew :app:assemblePromo -PpromoShots`, package com.tmplayer.promo) and its
    demo library: invented videos, the build's own openly licensed art, and a "Demo" account that signs
    in to nothing.
  - They run on the `tmplayer_promo` Pixel 6 emulator, headless. No real phone, TV or account.
  - `tools/capture.py` sets each form factor with `wm size` and `wm density`:

    | Form | Size | Density |
    | --- | --- | --- |
    | Phone | 1080x2400 | 420 |
    | 7 inch | 1920x1200 | 320 |
    | 10 inch | 2560x1600 | 320 |
    | Bare 7 inch | 1920x1080 | 280 |
    | Bare 10 inch | 2560x1440 | 320 |
    | TV (TV layout forced) | 1920x1080 | 320 |

  - It hides the system bars inside the app (`--ez nobars true`) and leaves the "New" badge off the show
    tiles (`--ez no_new true`).
  - It writes PNGs to `build/shots/`, outside git. Phone shot 6 uses the phone `picker` capture (the
    subtitle sheet, full screen).
- **Drawing:**
  - `src/shot.html` and `src/shot.js` draw the images; `src/shots.js` lists every image (size, strip,
    caption, items in base units, glow crops in capture pixels).
  - `tools/render.py` serves the repository locally and renders each image with Chromium headless at its
    exact size. It checks the size and drops the alpha channel of the feature graphics and the banner.
  - It copies the TV captures only when run with no ids or with `tv`.
  - The icon and banner entries are marked `keep` and are drawn only when named.
- `art/raw/wide-violet.jpg` is the banner's backdrop from 2026-12-05, kept so the banner can be drawn
  again unchanged.

## Rebuild

```sh
./gradlew :app:assemblePromo -PpromoShots
emulator -avd tmplayer_promo -port 5558 -no-window -no-audio -gpu host &
python3 -I design/play-store/tools/capture.py --serial emulator-5558 --apk app/build/outputs/apk/promo/app-promo.apk
python3 -I design/play-store/tools/render.py phone-01 phone-02 ...   # name the ids; no ids also re-copies tv/
```

After a new capture, check every glow crop in `src/shots.js` against the new capture: the crops are
in capture pixels and move if the app's layout moves.
