# Play Store listing art

The Google Play listing set, redrawn on 2026-12-07 from the style study in
`design/store-references/ANALYSIS.md` (the plan under "What to do for TMPlayer"). Nothing is
uploaded: the user picks and uploads in the Play Console. Open `index.html` (static, relative
images) to see the whole set. Every file here stays PNG, at the size it was drawn, never
recompressed (Play takes PNG; see docs/agents/screenshots.md). English captions only; localised
sets come later.

## Which file goes in which slot

| Play Console slot | File | Size | Notes |
| --- | --- | --- | --- |
| App icon | `icon-512.png` | 512 x 512, 32 bit PNG | Unchanged since 2026-12-05. The mark on its own surface, square: Play rounds the corners |
| Feature graphic | `feature-graphic-tv.png` (chosen by the user, 2026-12-07) | 1024 x 500, 24 bit PNG, no alpha | TV-led. `feature-graphic.png` is the phone-led alternative, not uploaded |
| Phone screenshots 1 to 8 | `phone/01-home.png` ... `phone/08-private.png` | 1080 x 1920 (9:16) | Upload in number order: the first three show most |
| 7 inch tablet screenshots | `tablet-7/01-home.png` ... `04-subtitles.png` | 1920 x 1080 (16:9) | |
| 10 inch tablet screenshots | `tablet-10/01-home.png` ... `04-subtitles.png` | 2560 x 1440 (16:9) | Same design, from the 10 inch captures |
| Android TV banner | `tv-banner.png` | 1280 x 720, 24 bit PNG, no alpha | Unchanged since 2026-12-05. Shows the app name, as Play asks |
| Android TV screenshots | `tv/01-home.png` ... `tv/06-search.png` | 1920 x 1080, 24 bit PNG | Unaltered captures of the TV layout: no frame, caption or backdrop; only the unused alpha channel dropped |

Play's limits checked against: phone 320 to 3,840 px per side and the long side at most twice the
short one; tablets 16:9 (7 inch sides 320 to 3,840 px, 10 inch 1,080 to 7,680 px); TV banner
1280 x 720; feature graphic 1024 x 500 with no alpha, focal point central, nothing important in
the outer 7 per cent. Re-check the Console's own preview before upload.

## Captions and layouts (one idea per image)

| # | Phone (backdrop) | Layout |
| --- | --- | --- |
| 1 | All your videos. **One home.** (light blue) | Device outline, a real Continue watching card from the same capture floats over its left edge |
| 2 | Every chat, **a library.** (teal wash) | Large device, bleeding off the bottom |
| 3 | Tap, and **it plays.** (dark violet) | The player as a bare rounded screen, no outline, off centre |
| 4 | Resume where **you stopped.** (amber) | Caption left, subline "With sync on, on your TV and computer too.", half a device off the right edge, the zoomed Resume card over its own spot |
| 5 | Download **for later.** (coral) | Two devices overlapping, the front one tilted 6 degrees (the only tilt) |
| 6 | Subtitles and sound, **your way.** (dark navy) | Device bleeding off the bottom, the real subtitle sheet raised over it |
| 7 | Made for **every screen.** (cool grey) | Real TV, tablet and phone screens as cards over a blurred phone screen |
| 8 | Your chats stay **yours.** (primary container) | Brand shot: the icon, a three line statement low left, subline "A PIN and a kids lock. It never sends, forwards, joins or marks anything read.", a small device off two edges |

| # | Tablet, 7 and 10 inch (backdrop) | Layout |
| --- | --- | --- |
| 1 | All your videos. **One home.** (light green) | One line caption, landscape tablet outline cropped at the bottom |
| 2 | Tap, and **it plays.** (light violet) | Caption in a left column, tablet bleeding off the right |
| 3 | Every season, **in order.** (dark teal) | The real episodes panel as a card over the blurred player |
| 4 | none | The player with the subtitle sheet, bare, full bleed |

TV order: Home, a chat's videos, the next-up card, player, subtitles, search in a chat. The series
page is left out because it credits its metadata source with that service's logo.

Feature graphics: the name with the mark and "Your videos, **on every screen.**" on the left; on
the right a TV outline with the TV Home capture, one real Continue watching card lifted off it and
a small phone with the phone Home (`feature-graphic-tv.png`), or one phone with the player and a
card (`feature-graphic.png`).

Rules every caption follows (docs/distribution/play.md, store-text.md, ANALYSIS.md): 3 to 6 words,
top centred unless the layout says otherwise, about 4 per cent of the height, medium weight, the
key phrase (bold above) in the backdrop's primary tone, a subline on at most 2 of the 8 phone
shots; no badges, ratings, laurels, prices or "Free", "Best", "#1", "Top", "New" or "Sale";
"video" never "film" or "movie"; no real titles; no Telegram or other brand's name, logo or look.

## How it is made

- **No photos, no generated art.** Backdrops are flat or soft-gradient Material 3 container tones
  drawn in CSS by Chromium (`TONES` in `src/shot.js`), one per shot, taken from the app's own
  accent families in `ui/src/shared/kotlin/com/tmplayer/ui/theme/Palette.kt` (the default
  #79D0F5 / #00677F family, teal, violet, amber, orange, emerald), lightened or deepened for a
  ground. The app has no dynamic colour, so the captures are never recoloured: only what is around
  them takes the tone.
- **App screens:** the `promo` build (`./gradlew :app:assemblePromo -PpromoShots`, package
  com.tmplayer.promo) and its demo library (invented videos, the build's own openly licensed art, a
  "Demo" account that signs in to nothing), on the `tmplayer_promo` Pixel 6 emulator, headless.
  `tools/capture.py` sets each form factor with `wm size` and `wm density` (phone 1080x2400 at
  420, 7 inch 1920x1200 at 320, 10 inch 2560x1600 at 320, the bare 16:9 tablet shots at 1920x1080
  at 280 and 2560x1440 at 320, TV 1920x1080 at 320 with the TV layout forced), hides the system
  bars inside the app (`--ez nobars true`), leaves the show tiles' "New" badge off (`--ez no_new
  true`, promo build only) and writes PNGs to `build/shots/` (outside git). The demo library's file
  names are plain (title and year, episode code, resolution), with no group tag, source or codec
  word. The promo player pins its clock to 9:30. No real phone, TV or account.
- **Device outlines and status bar:** drawn in `src/shot.js`: a thin flat outline with no shadow
  (about 2 per cent of a phone's width, as Google's own sets), a punch-hole camera, and a status bar
  reading 9:30 with wifi, signal and a full battery; no carrier, notification or alarm.
- **Layout:** `src/shot.html` and `src/shot.js` draw, `src/shots.js` lists every image (size,
  tone, caption, items in base units). The site's Poppins font. `tools/render.py` serves the
  repository locally and renders each image with Chromium headless at its exact size, checks the
  size, drops the alpha channel of the feature graphics and the banner, and copies the TV captures.
  The icon and banner entries are marked `keep` and are drawn only when named.
- `art/raw/wide-violet.jpg` is the banner's backdrop from 2026-12-05, kept so the banner can be
  drawn again unchanged. The 2026-12-05 photo scenes and their tools are in git history.

## Rebuild

```sh
./gradlew :app:assemblePromo -PpromoShots
emulator -avd tmplayer_promo -port 5558 -no-window -no-audio -gpu host &
python3 -I design/play-store/tools/capture.py --serial emulator-5558 --apk app/build/outputs/apk/promo/app-promo.apk
python3 -I design/play-store/tools/render.py          # or: render.py phone-03 tab7-02 ...
```
