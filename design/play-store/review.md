# Review, 2026-12-07 redraw

Every image checked by eye at full size against the rules in README.md and the plan in
`design/store-references/ANALYSIS.md`. The 2026-12-05 review panel and its demo data fixes (T12b,
T12c) are in git history; the promo data they fixed is what these captures show. A second pass the
same day fixed the four review points listed under "Second pass" at the end.

Columns: **Cap.** caption 3 to 6 words, one idea, about 4 per cent of the height, medium weight, key
phrase in the primary tone. **Edges** nothing important clipped or in an edge zone. **Status** a
drawn status bar reads 9:30 with wifi and a full battery (n/a where no device is drawn). **Copy**
no film, movie, real title, brand, rating, price, Free or New in the art's own text.

## Phone, 1080 x 1920

| Shot | Cap. | Edges | Status | Copy | Notes |
| --- | --- | --- | --- | --- | --- |
| 01 home | yes, 5 words, 76 px (4.0%) | yes | 9:30 | yes | Device 62% wide, ends at 97%. The floating card is the same capture's Continue watching card at 1.37x; its bottom edge sits close under the title because the bottom bar starts just below |
| 02 chat | yes, 4 words, 76 px (4.0%) | yes | 9:30 | yes | The first poster row now starts under the floating chat header, as on a phone with its status bar (second pass). Two demo videos have no poster art on purpose (plain colour tiles, the app's generated cover). No "New" badge |
| 03 plays | yes, 4 words | yes | n/a (bare screen) | yes | The player as a bare rounded screen, bleeding off the bottom; off centre by 24 px |
| 04 resume | yes, 4 words, 76 px (4.0%), left aligned | yes | 9:30 (icons off the right edge with the device) | yes | One of the 2 sublines: "With sync on, on your TV and computer too.", now 38 px in #57492F on the amber (7.7:1, was 32 px at 5.7:1); caption 20 px higher and the device and card 40 and 23 px lower so the larger subline clears the device's corner. The zoomed card bleeds off the right edge with the device. The empty band left of the device is by design (Gmail's pattern) |
| 05 downloads | yes, 3 words, 76 px (4.0%) | yes | 9:30 on both | yes | The only tilt (6 degrees, front device, soft shadow so the two outlines separate). Every demo file name is plain now ("Coding from Zero - Lesson 04 - Files.mp4", "Skybound Academy - 03 1080p.mkv"), so no part of the Downloads list reads like a release, whatever shows |
| 06 subtitles | yes, 5 words | yes | 9:30 | yes | The real subtitle sheet (from the landscape player) raised over the Subtitles and audio settings, so subtitles and sound are both in view |
| 07 screens | yes, 4 words, 76 px (4.0%) | yes | n/a (cards) | yes | Whole TV Home, tablet loader and phone chat screens as cards over a blurred phone screen; the phone card is the fixed chat capture, with no "New" badge. The blurred screen reads as a soft smudge rather than a device; the tops of the TV's third and fourth titles meet the phone card's top edge (as before) |
| 08 private | statement, not a caption: 124 px (6.5%), 3 lines, low left | yes | 9:30 | yes | The second subline: "A PIN and a kids lock. It never sends, forwards, joins or marks anything read.", now 40 px in #D4F1FF (7.9:1, was 36 px at 7.3:1) on 3 lines instead of 4. The device shows the top of Privacy and lock only: further down that page names Telegram, now off the canvas |

Captions: every phone caption is 76 px, 4.0 per cent of the height (rule: at least 3.4); 08's
statement is 124 px. Sublines: 2 of 8 (04, 08). Backdrops: 5 light (01, 02, 04, 05, 07), 3 dark (03, 06, 08). Device
outline on 6 of 8 (01, 02, 04, 05, 06, 08), as 11 of Google's 13 sets do; Google's device art page
recommends screenshots alone, so this stays a soft point.

## Tablets, 7 inch 1920 x 1080 and 10 inch 2560 x 1440

| Shot | Cap. | Edges | Status | Copy | Notes |
| --- | --- | --- | --- | --- | --- |
| 01 home | yes, one line, 46 px (4.3%) | yes | 9:30 | yes | Tablet 75% wide, cropped at the bottom |
| 02 plays | yes, 4 words, left column at 72 px (6.7%) | yes | 9:30 (icons off the right edge) | yes | Larger than 4% because it stands alone in its column, as Gmail's tablet hook does. The 10 inch chat grid had one row of posters and a black screen below, so this slot shows the loader ("Resuming from 13:54") on both sizes instead of the library |
| 03 series | yes, 4 words | yes | n/a (card) | yes | The real episodes panel (two seasons, watched, stopped, playing, up next) over the blurred player of the same video. The series page itself was not used: it shows the metadata source's logo |
| 04 subtitles | none, by design | yes | n/a | yes | Bare 16:9 capture, player with the subtitle sheet. The 7 inch one is captured at 280 dpi (at 320 the sheet fills the screen) |

Play asks tablet shots to leave out text that is not part of the app; Google's own tablet sets keep
a one-line caption, so 3 of 4 carry one (soft point, as before).

## TV, 1920 x 1080, unaltered

| Shot | Notes |
| --- | --- |
| 01 home | Focus ring on the first Continue watching card. Fresh capture (second pass): the course is "Coding from Zero" |
| 02 chat | Focus ring on the first poster. Fresh capture without the "New" badge on Harbour Lines (second pass) |
| 03 next | New in this set, replaces the series page (that page shows the metadata source's logo). "Play now" focused |
| 04 player | The controls' clock now reads 9:30 (promo player pin, was 9:41) |
| 05 subtitles | English focused |
| 06 search | Search "harbor lines" in a chat, four results, first focused |

## Feature graphics, 1024 x 500, no alpha

| File | Notes |
| --- | --- |
| feature-graphic-tv.png (chosen) | Redrawn in the second pass only for the TV's renamed course card. Flat light blue tone. Name and line at 7% from the left, the TV and phone end at 93%; the lifted card is the TV's own Continue watching card. Central weight is right of centre because the text takes the left; nothing important in the outer 7%. Little fine detail apart from the phone's small Home, which is texture, not message |
| feature-graphic.png | Dark navy. Phone with the player bleeding off the bottom (not important content), one card. Alternative only |

## Second pass, 2026-12-07

- **Phone 02, first row under the header: a capture artefact, not an app bug.** The captures hide the
  system bars (`--ez nobars true`). Hidden, the status bar's inset is 0 but the camera cutout's is
  not: the floating Back and title (placed by `safeDrawing`) stayed clear of the cutout while the grid
  (placed by `statusBars`) moved up under them. The app never hides the bars on this screen; with
  the status bar showing, the same build on the same 1080 x 2400 emulator draws the grid clear of the
  header, exactly as the fixed capture does. Fix in the promo fixture only: the phone chat screen pads
  the cutout's top inset when the bars are hidden (`PromoCaptureActivity`).
- **Demo names.** `PromoCatalog` names every file plainly: "The Quiet Orbit (2024) 2160p.mkv",
  "Harbour Lines S01E03 1080p.mkv", "Skybound Academy - 03 1080p.mkv", "Wild Coasts S01E01
  2160p.mkv"; the course is "Coding from Zero" (no language name). No group tag, source or codec
  word. Chats and folders were already invented and neutral. The iOS promo build used to clean the
  names itself (`PromoNames`); that is gone now the shared names are plain.
- **"New" badge.** The promo build takes `--ez no_new true` (capture.py passes it on every shot) and
  then draws no "New" badge on a show tile. The app is unchanged. Phone 02, phone 07 and TV 02 are
  fresh captures without it.
- **Device outlines** stay on 6 of 8 phone shots, as Google's own sets.
- **Sublines** of 04 and 08 larger and higher in contrast (see the table).

Re-rendered: phone 02, 04, 05, 07, 08, TV 01 and 02 (fresh captures), feature-graphic-tv. The rest
are unchanged.

## Open for the owner

- Nothing from the first pass. The online subtitle demo (player, not in the store art) still lists
  release-style subtitle names ("The.Coast.S01E04.1080p.WEB.H264"), as a subtitle site names them.
