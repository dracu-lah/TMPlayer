# Credits and licences (T4, 2026-12-10)

## Stock video (Mixkit, Mixkit Stock Video Free License: free for commercial use, no attribution required, no resale of the clip itself)

Mixkit's pages name no individual author; the credit is "Mixkit".

| Id | File | Clip | Source URL | Author | Licence |
| --- | --- | --- | --- | --- | --- |
| S1 | public/assets/stock/trailer-S1.mp4 | Hands of a person typing on a cell phone | https://mixkit.co/free-stock-video/hands-of-a-person-typing-on-a-cell-phone-4915/ (file https://assets.mixkit.co/videos/4915/4915-1080.mp4) | Mixkit | Mixkit Stock Video Free License |
| S2 | public/assets/stock/trailer-S2.mp4 | Bright orange sunset on beach | https://mixkit.co/free-stock-video/bright-orange-sunset-on-beach-2168/ (file https://assets.mixkit.co/videos/2168/2168-1080.mp4) | Mixkit | Mixkit Stock Video Free License |
| S2 (vertical) | public/assets/stock/short-04-S2.mp4, short-05-S2.mp4 | Aerial view of the beautiful turquoise waves crashing on the shore | https://mixkit.co/free-stock-video/aerial-view-of-the-beautiful-turquoise-waves-crashing-on-the-51500/ (file https://assets.mixkit.co/videos/51500/51500-1080.mp4) | Mixkit | Mixkit Stock Video Free License |

## Generated video (Google Gemini API, model `gemini-omni-1.2-flash`)

Veo 3.1 preview models were shut down in the Gemini API on 2026-10-22; Omni is Google's documented replacement. Files: `public/assets/veo/trailer-V1.mp4`, `trailer-V2.mp4`, `trailer-V3.mp4`, `short-04-V4.mp4`, `short-05-V5.mp4`. Prompts are the ones in `scripts/`. Generated with the project's own API key, under Google's Gemini API terms; the clips carry Google's SynthID mark, so disclose "AI generated" where a platform asks.

## Sound effects (Kenney, CC0 1.0, https://creativecommons.org/publicdomain/zero/1.0/)

Packs: Interface Sounds (https://kenney.nl/assets/interface-sounds), UI Audio (https://kenney.nl/assets/ui-audio), Impact Sounds (https://kenney.nl/assets/impact-sounds), Digital Audio (https://kenney.nl/assets/digital-audio). Author: Kenney (kenney.nl). No attribution needed, given anyway.

| Id | File | Source pack | Original file |
| --- | --- | --- | --- |
| X1 | public/assets/sfx/X1-remote-click.ogg | interface-sounds | click_001.ogg |
| X2 | public/assets/sfx/X2-tv-power-hum.ogg | digital-audio | powerUp1.ogg |
| X3 | public/assets/sfx/X3-clay-pop.ogg | interface-sounds | drop_002.ogg |
| X4 | public/assets/sfx/X4-confirm-chime.ogg | interface-sounds | confirmation_001.ogg |
| X5 | public/assets/sfx/X5-dpad-tick.ogg | interface-sounds | tick_001.ogg |
| X6 | public/assets/sfx/X6-ok-click.ogg | interface-sounds | click_003.ogg |
| X7 | public/assets/sfx/X7-whoosh.ogg | interface-sounds | minimize_005.ogg |
| X8 | public/assets/sfx/X8-scrub-ticks.ogg | interface-sounds | scroll_001.ogg |
| X9 | public/assets/sfx/X9-chip-pop.ogg | interface-sounds | select_002.ogg |
| X10 | public/assets/sfx/X10-lock-click.ogg | interface-sounds | toggle_001.ogg |
| X11 | public/assets/sfx/X11-counter-roll.ogg | interface-sounds | scroll_004.ogg |
| X12 | public/assets/sfx/X12-sparkle.ogg | interface-sounds | glass_002.ogg |
| X13 | public/assets/sfx/X13-glass-tap.ogg | impact-sounds | impactGlass_light_000.ogg |
| X14 | public/assets/sfx/X14-error-blip.ogg | interface-sounds | error_004.ogg |
| X15 | public/assets/sfx/X15-low-hum.ogg | digital-audio | lowRandom.ogg |
| X16 | public/assets/sfx/X16-scratch-stop.ogg | interface-sounds | scratch_001.ogg |
| X17 | public/assets/sfx/X17-success-ding.ogg | interface-sounds | confirmation_002.ogg |
| X18 | public/assets/sfx/X18-soft-tap.ogg | ui-audio | mouseclick1.ogg |
| X19 | public/assets/sfx/X19-soft-thump.ogg | impact-sounds | impactGeneric_light_000.ogg |
| X20 | public/assets/sfx/X20-keyboard-taps.ogg | ui-audio | click2.ogg |

## Pictures

- Clay art `public/assets/art/A*.png`: the project's own post art from `site/design/social/`, copied unchanged.
- Captures: stills from the project's own screenshots (`site/public/screenshots/`, `design/tv-signin/`) and screenshots of https://tmplayer.org/ and https://github.com/dracu-lah/TMPlayer taken 2026-12-10 (signed out).
- Fonts and the logo come from their own folders (see `public/fonts`, `site/design/logos`).

## Styles set (G2, 2026-12-10): generated footage, music, SFX

All media below is gitignored (`public/assets/footage/**`, `public/audio/*`, `public/assets/sfx-styles`); re-download or regenerate from this list.

### Generated footage

Google Gemini API, model `gemini-omni-1.2-flash`, Interactions API (`POST /v1beta/interactions`, `response_format` video, 9:16, 1080p, 6 s). 19 shots, 2 takes each, the better take kept as `public/assets/footage/<style>/gen-<shot>.mp4`. Details, prompts and issues: `public/assets/footage/GENERATED.md`. Carries Google's SynthID mark; disclose "AI generated" where a platform asks.

### Music (Mixkit Stock Music Free License)

Licence checked on https://mixkit.co/license/#musicFree on 2026-12-10: commercial and non-commercial use, social media video posts, YouTube (claims go to team@mixkit.co), online ads allowed; not allowed in CDs, DVDs, TV or radio broadcast, video games; no remixing into a music-only track, no claiming as own. No login, no attribution needed. Files are the site's 256 kbps preview mp3s (the download endpoint answers 403 without a session). Picked from titles and tags, not yet auditioned by ear: the user should listen, alternates in brackets.

| File | Track | Author | Source |
| --- | --- | --- | --- |
| `public/audio/music-styles/01-sheru-boss.mp3` | Thunder (318, hip hop; G4 replaced Arab Nights 460, which read as a parody of the setting; the drop is at 20.155 s in the file) | Arulo | https://assets.mixkit.co/music/318/318.mp3 |
| `public/audio/music-styles/02-tv-remote.mp3` | Sweet September (lo-fi hip-hop; alternate Smooth Grooves 101) | Arulo | https://mixkit.co/free-stock-music/sweet-september-282/ |
| `public/audio/music-styles/03-family-skit.mp3` | India (alternate Wedding Song 03, 389) | Arulo | https://mixkit.co/free-stock-music/india-205/ |
| `public/audio/music-styles/04-founder-reply.mp3` | Sleepy Cat (lo-fi) | Alejandro Magaña (A. M.) | https://mixkit.co/free-stock-music/sleepy-cat-135/ |

### SFX (Mixkit Sound Effects Free License)

Licence page https://mixkit.co/license/#sfxFree (checked 2026-12-10, only the restrictions paragraph could be read: do not redistribute an item on its own, as stock, in a tool or template, or with source files; do not claim as own or register on a rights service; commercial use in videos is the licence's purpose). Not committed. Files `public/assets/sfx-styles/<name>.mp3` from `https://assets.mixkit.co/active_storage/sfx/<id>/<id>-preview.mp3`; Mixkit item id in brackets, author is Mixkit (item pages list none).

- remote and clicks: remote-drop-click (3088), switch-click (2582), metal-button-push (1830), light-switch (2579)
- gavel and table slam stand ins (no gavel on Mixkit): wood-hard-hit-slam (2182), drum-deep-impact (563), short-bass-hit (2299), big-cinematic-impact (788), whoosh-deep-impact (1143)
- crowd: restaurant-crowd-murmur (444), big-crowd-talking-loop (364), crowd-cheering-victory (462), crowd-laugh (424)
- kitchen: gas-stove-hum-kitchen (1831), kettle-boiling-steam (1817, stands in for the pressure cooker), extractor-fan-kitchen (1833), frying-pan-kitchen (123)
- fan hum stand ins: low-electricity-hum-fan-standin (2132), refrigerator-hum-fan-standin (1837)
- room tone: room-tone-loop (3199), room-tone-cinematic (3080)
- whoosh: whoosh-air (1489), whoosh-fast-transition (1492), whoosh-fast (1490)
- other: typing-laptop-keyboard (2531), metal-plate-drop (3158)

## Style videos (G4, 2026-12-10): fonts and pictures

Fonts in `public/fonts/`, all SIL Open Font License 1.1, licence texts in `public/fonts/licenses/`:

| File | Font | Source |
| --- | --- | --- |
| `AnekMalayalam.ttf` | Anek Malayalam (variable: width, weight) | https://github.com/google/fonts/tree/main/ofl/anekmalayalam |
| `AnekLatin.ttf` | Anek Latin (variable) | https://github.com/google/fonts/tree/main/ofl/aneklatin |
| `Cinzel.ttf` | Cinzel (variable weight) | https://github.com/google/fonts/tree/main/ofl/cinzel |
| `TikTokSans.ttf` | TikTok Sans (variable) | https://github.com/google/fonts/tree/main/ofl/tiktoksans |
| `MonaSans.ttf` | Mona Sans (variable: width, weight) | https://github.com/google/fonts/tree/main/ofl/monasans |
| `MonaspaceNeon.ttf` | Monaspace Neon (variable) | https://github.com/githubnext/monaspace |

Pictures: `public/assets/footage/04-founder-reply/issue34.png` is a screenshot of TMPlayer's own
GitHub issue #34 (`tools/styles/issue_shot.py`), with the requester's name and avatar blurred. The
phone chat in 03 is drawn in code (`src/styles/PhoneChat.tsx`), not a real app.

## Lion boss character, video 01 (2026-12-10)

Original character ("Bhai"), designed for TMPlayer; not the Sheru Bhai character and no part of its reels.
Stills: Google Gemini API, model `gemini-3-pro-image` (`generateContent`, 1K): the committed references
`public/assets/footage/01-sheru-boss/char-ref-*.png` and the gitignored keyframes `char-kf-*.png`. Clips:
model `gemini-omni-1.2-flash`, Interactions API, image-to-video from those keyframes, 9:16, 1080p,
`char-<beat>.mp4` (gitignored). Voice: `gemini-3.8-flash-tts`, voice Algenib, lines and a laugh in
`public/audio/vo-user/01-sheru-boss/boss2/` (gitignored). Generated with the project's own API key under
Google's Gemini API terms; images and clips carry SynthID, so disclose "AI generated" where a platform asks.
Prompts: `tools/styles/boss_char_prompts.json`; details and picks: `public/assets/footage/01-sheru-boss/CHARACTER.md`.

## Tamil mass-intro reel (style 05, 2026-12-16)

- Music: Mixkit "Thunder" (318, Arulo), Mixkit Stock Music Free License, same file as style 01 (`public/audio/music-styles/01-sheru-boss.mp3`), cut so its drop (20.155 s in the file) lands at 9.0 s. No commercial film song is in the render.
- SFX: whistle, riser and sub boom are synthesised by `tools/styles/tamil_sfx.py` (original, no licence); the crowd cheer and hits are the Mixkit files already listed for the styles set.
- Font: Noto Sans Tamil (SIL OFL 1.1), `public/fonts/NotoSansTamil.ttf`, note in `public/fonts/licenses/OFL-notosanstamil.txt`.
- Components: remocn `impact-shake` and `anamorphic-flare` (shadcn registry, copied into `src/components/remocn`).
- Voice: Gemini TTS (Charon), Tamil, AI generated; label the post as AI-generated or altered.
- Logo: `art/player.svg` (the current intro mark) rendered to `public/assets/art/tmplayer-logo.png`.
- Trend references (not used in the render): `refs/tamil/` is gitignored, see `refs/tamil/REFS.md`.
