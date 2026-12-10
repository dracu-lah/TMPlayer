# Video scripts (T3 of private/plans/VIDEO-PLAN-2026-12-10.md)

Drafts for the user's approval, written 2026-12-10 in a hands-free run. Nothing is rendered or
voiced before the user approves them; edit the scripts here and the asset tasks follow.

| Script | Length | Format | Matches |
| --- | --- | --- | --- |
| [trailer.md](trailer.md) | 60.0 s | 1920x1080, 16:9 | YouTube channel trailer, site |
| [short-04-wont-play.md](short-04-wont-play.md) | 27.0 s | 1080x1920, 9:16 | Instagram post 04 |
| [short-05-how-it-works.md](short-05-how-it-works.md) | 22.0 s | 1080x1920, 9:16 | Instagram post 05 |
| [short-06-open-source.md](short-06-open-source.md) | 22.0 s | 1080x1920, 9:16 | Instagram post 06 |

## Asset totals (for T4 and T5)

| Asset type | Count | Ids | Used in |
| --- | --- | --- | --- |
| Veo clips (8 s each, part used) | 5 | V1, V2, V3 (16:9); V4, V5 (9:16) | trailer: V1 to V3; 04: V4; 05: V5 |
| Stock clips (Pexels or Pixabay) | 2 | S1 phone on a sofa, S2 beach clip (picture inside the player) | trailer: S1, S2; 04: S2; 05: S2 |
| App captures, TV | 8 | C1 Home, C2 QR sign in, C3 chat list, C4 media grid, C5 player playing, C6 scrub, C7 subtitle picker, C8 show page | trailer: C1 to C8; 05 and 06: C2 |
| App captures, phone | 3 | C9 player with audio list, C10 chat list, C11 player playing | 04: C9; 05: C10, C11 |
| Web captures | 2 | C12 GitHub repository page, C13 tmplayer.org language menu | 06 |
| Clay art stills (existing, no new generation) | 10 | A1 to A10, paths in each script | all four |
| Kinetic type scenes | 9 | K1 to K7, E1 (16:9 end card), E2 (9:16 end card) | all four |
| Sound effects (CC0, unique) | 20 | X1 to X20, list below | all four |
| Music beds (Lyria) | 4 | one prompt per script | all four |
| Voice reads (TTS) | 4 | one read per script, several takes each | all four |

Captures in total: 13 unique (C2 is reused three times). Veo: 5. Stock: 2. SFX: 20 unique, 46 placements.

### Sound effects (CC0, Freesound or Pixabay; licence and URL per file in assets/CREDITS.md)

| Id | Sound | Search keywords |
| --- | --- | --- |
| X1 | TV remote button click | `remote control button click` |
| X2 | TV power on hum, soft | `tv turn on`, `crt power on soft` |
| X3 | Soft clay pop | `soft pop`, `bubble pop ui` |
| X4 | Soft confirm chime | `ui confirm chime soft` |
| X5 | D-pad focus tick | `ui tick soft`, `menu navigation click` |
| X6 | OK click, firm | `button press click` |
| X7 | Soft whoosh | `soft whoosh transition` |
| X8 | Scrub ticks | `scroll ticks`, `ratchet ui` |
| X9 | Chip pop, short and bright | `ui pop short` |
| X10 | Soft lock click | `padlock click soft` |
| X11 | Counter tick roll | `counter ticking`, `slot ticks fast` |
| X12 | Sparkle | `magic sparkle short` |
| X13 | Double tap on glass | `phone screen tap` |
| X14 | Soft error blip | `ui error soft` |
| X15 | Low electrical hum | `room tone hum low` |
| X16 | Very short record scratch stop | `record scratch short` |
| X17 | Success ding | `success ding ui` |
| X18 | Soft tap | `ui tap soft` |
| X19 | Soft thump | `soft thump impact` |
| X20 | Light keyboard taps | `keyboard typing light` |

## Facts and numbers (checked 2026-12-10)

| Fact | Value | Source |
| --- | --- | --- |
| Downloads | 33,942, shown as "33.9K", said as "nearly thirty-four thousand" | `https://tmplayer-download-mirror.dracu.workers.dev/total` (what post 02 used) and the live home page stat |
| Platforms | 8: Android TV, Fire TV, Android, Windows, macOS, Linux, iPhone and iPad, Web (beta) | live home page "Runs on" |
| Languages | 22 | live home page stat (`site/src/lib/stats.ts`: the site's published catalogs). Post 06 said 13: that figure is stale |
| GitHub stars | 282 | `gh api repos/dracu-lah/TMPlayer` |
| Licence | GPL-3.0 | GitHub, site footer |
| Claims | starts within seconds; seek anywhere and it loads from there; series by season; continue watching; MKV, MP4, AVI, TS with subtitles and audio tracks; QR sign in with Telegram on the phone; no TMPlayer server, only TDLib; no ads of its own, Telegram's sponsored messages still appear in public channels | live home page copy |

T6 re-reads downloads and stars on the render day and updates the on-screen figure and the voice
line if they moved (the voice says "nearly thirty-four thousand" until the count passes 34,000).

## Shared rules for every script

### Copy

- TMPlayer is a player for the videos already in your own Telegram chats. "Video" only (never
  film or movie), no real titles, never "uploader", "movie channel" or "watch any movie". No
  em or en dashes anywhere (`grep -P '\x{2014}|\x{2013}'` must stay empty).
- No Telegram paper plane logo anywhere, and "Telegram" never leads a title as the product's name.
- Every "no ads of our own" carries the footnote about Telegram's sponsored messages (terms 3.2).

### End card (E1 16:9, E2 9:16)

On the #ADE1F6 card: the TMPlayer logo (`site/design/logos/`), `tmplayer.org` large,
`tmplayer.org/legal` small, "Unofficial, not affiliated with Telegram." at caption size, held for
the whole end card. Optional lines per script (guide link, GPL-3.0, source link). E1 holds 7 s so
YouTube end screen elements fit; E2 holds 4 s.

### Look

Card #ADE1F6, clay palette from `design/clay/ART-DIRECTION.md` (cream #F4EFE6, ink #0D0E10, sky
#79D0F5, teal #00677F, sun #FFB800, orange #FF7A1A, green #12A150, red #E5262B), Google Sans Flex
for all text. Motion: springs and 100 to 300 ms tweens as in `docs/agents/motion.md`; one 4 px
shake at most per video.

### Safe zones and captions

9:16: no text in the top 250 px or the bottom 400 px. 16:9: text inside the 90 % title safe area.
Burned-in captions follow the voice word by word (Remotion captions), plus one `.srt` per video;
the on-screen text column is separate from the captions and sits above them.

### Voice (TTS) markup

`(beat)` is about 0.3 s of silence, `(pause)` about 0.6 s. T5 turns them into the TTS tool's own
pause markup, or cuts silence in by hand if the tool ignores it. Several takes per read, best
picked per line. Pronunciation: TMPlayer "tee em player", tmplayer.org "tee em player dot org",
HEVC "aitch ee vee see", MKV "em kay vee", DTS "dee tee ess", GPL "gee pee ell".

### Veo

Every prompt ends with no text, no logos, no readable screen content. Screens are either turned
away or a flat even panel that T6 corner pins with an app capture. People are seen from behind,
as hands, or out of focus. Generate 2 takes per prompt and keep the better one.

### Capture setup

The promo flavor (`com.tmplayer.promo`) draws the app with demo content and no account:
`adb shell am start -n com.tmplayer.promo/com.tmplayer.PromoCaptureActivity --es screen <home|chats-first|signin-qr|media> [--ez tv true] [--es show "wild coasts"]`,
and `com.tmplayer.PromoPlayerActivity` for the player (extras listed at the top of
`app/src/promo/java/com/tmplayer/PromoPlayerActivity.kt`). Record with `adb shell screenrecord`
(TV 1920x1080, phone 1080x2400 cropped to 9:16). Web captures with local headless Chromium.

### Demo content (neutral, made up)

Chats on screen: "Family Archive", "Weekend Clips" ("Ladakh on Two Wheels, day 3"), "Nature
Videos" ("Wild Coasts", Season 1: "Cliffs", "Mangroves", "Warm Water"), "Study Hub" ("Coding
from Zero" lessons). Family Archive items wanted: "Beach trip 2024", "Asha's birthday", "Garden in
spring".

Gaps T4 must close or work around:

- `PromoCatalog.kt` gives "Family Archive" no videos today. Adding the three items is a promo only
  change in `app/src/promo/shared/com/tmplayer/promo/PromoCatalog.kt`, outside T4's `files:`.
  Fallback: use "Weekend Clips" and "Ladakh on Two Wheels, day 3" in C4, C10 and C11.
- Home's favourite rows include "Open Videos" and "Animation Club", whose posters look like a film
  library. C1 must not show them: crop to the neutral rows, or start the capture on `chats-first`.
- The player fixture's picture is a still from the demo catalog; where it reads as a film, T6
  composites stock S2 under the controls.

## Open questions for the user (defaults used until answered)

- Star count on screen (trailer shot 12, short 06 shot 5): it dates fast. Default: keep it, refresh
  on render day.
- Short 04 opens on "Telegram video won't play?", the same words as post 04. Default: keep, it is
  the search phrase people type.
- Voice: one voice for all four (default) or a second voice for the shorts.
