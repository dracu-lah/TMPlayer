# App captures (G1): TMPlayer on an Android TV emulator

Real screen recordings of the promo build (`org.tmplayer.promo`, demo library, no Telegram account),
Android TV emulator (API 36, 1920x1080), D-pad keyevents over adb, `screenrecord` at 12 Mbit/s.
Files are gitignored; only this note is committed. Titles and chats are the invented demo catalog
(`PromoCatalog.kt`), no real titles. Screen recorder only writes frames when the picture changes, so a
static moment may be shorter than the key script.

## Clips

| Style / shot | File | Length | Shows |
| --- | --- | --- | --- |
| 01 S7, S8 (and 02 S3) | `01-sheru-boss/app-chats-focus.mp4` | 7.8 s | Chat list, focus ring walks Down from the tab bar into the chat cards, Right, back Up |
| 01 S7, S8 | `01-sheru-boss/app-chat-grid.mp4` | 7.8 s | Open a chat (OK): video grid, focus ring jumps right tile by tile |
| 01 S9, 02 S6, 03 S8 | `01-sheru-boss/app-playing.mp4` | 8.5 s | Player UI over a demo picture, bar ticking, controls on screen |
| 02 route (S1 to S5) | `02-tv-remote/app-route.mp4` | 9.4 s | Chats tab, Down x3 to a chat, OK, Right, OK: opens the video's page (Resume button) |
| 02 S7, 03 S9 | `02-tv-remote/app-seek.mp4` | 10.5 s | Hold Right on the seek bar: scrub thumbnails appear, time runs on |
| 03 S7, S8 | `03-family-skit/app-family-chat.mp4` | 11.7 s | Chat list, focus to Family Archive, OK, video grid, Right |
| 03 S10 (stand-in) | `03-family-skit/app-real-playing.mp4` | 7.0 s | Real ExoPlayer playback full screen of a generated gradient clip with a "Garden clip" title, no faces |
| 04 S2 (before) | `04-founder-reply/app-sideways-controls.mp4` | 9.5 s | Player controls over a picture lying on its side, focus Down then Right to the More button, OK |
| 04 S2 (before, real video) | `04-founder-reply/app-real-sideways.mp4` | 7.0 s | Real playback of a generated clip stored sideways (pixels turned), full screen, no UI |
| 04 S4, S5 | `04-founder-reply/app-rotate-fix.mp4` | 16 s | More options panel, Down to Rotate picture, OK, Down to "A quarter turn clockwise", OK: the picture turns upright (animated) |

## Gaps and honesty notes

- **The rotation turn is a fixture, not the real pipeline.** The real Rotate picture needs the real
  player and a Telegram sign in. For 04 the promo player was given a local patch (saved untracked as
  `promo-rotation-fixture.patch` here; not committed, source reverted): Rotate picture in More, and a
  picture that starts sideways and animates upright on the turn. The panel, the page, wording, focus
  and Rotate picture rows are the real UI; the turn itself is a view rotation. Disclose or re-shoot on
  a real TV before publishing as "the real fix".
- **No real video in the player UI.** The promo player draws a still demo picture with a stand-in clock
  and bar. Real playback (`app-real-*`) comes from the decode bench activity with generated clips and
  no controls. The wedding-like clip for 03 does not exist in the demo: the stand-in is a generic
  gradient clip.
- **The More button does nothing in the promo player**, so `app-sideways-controls` ends on the focused
  More button and `app-rotate-fix` starts with the panel already open: cut between them.
- **The promo opens the Open Videos grid for every chat** (Family Archive included), and the chat
  names are the demo's (Family Archive is shown, its avatar and the scrub thumbnails are small stock
  photos of people at a table). Crop or cover them if "no faces" must hold on screen.
- Shown titles (The Quiet Orbit, Harbour Lines, The Coast) are invented, film-like; script lines say
  "home video", so cover the grid titles or replace them with the user's own chat when the real TV
  shoot happens. The 02 "5 clicks" count is the real in-app presses (Down, Down, Down, OK, Right, OK =
  more than 5 from the chat tab); the Home of the TV launcher and the launch from the TMPlayer tile
  are not captured (the emulator's launcher is not TMPlayer's UI).
- Not captured: quick open from the TV home screen channel, volume control (#33), focus on Home's
  banner (#16), the real loading bar while the video starts (S6 of 02), subtitles.
- Re-run: build `./gradlew :app:assemblePromo -PpromoShots`; launch `org.tmplayer.promo/com.tmplayer.PromoCaptureActivity
  --ez tv true --ez no_new true --es screen chats|home` or `.PromoPlayerActivity --ez tv true --ez playing true [--ez menu true --ez sideways true]`.
