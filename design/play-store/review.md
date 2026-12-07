# Review, 2026-12-07 redraw (Google TV system)

I checked every image by eye at full size against README.md ("The system") and the Play rules. The
earlier tonal set, its second pass and the 2026-12-05 review are in git history. The demo data fixes
those passes made (plain demo names, no "New" badge, the phone chat grid clear of the header) are in
the captures used here.

Columns:

- **Cap.:** a white, centred, regular weight caption of 3 to 6 words, never clipped and not in the edge
  zone.
- **Card:** the lifted section, how much larger it is than in the device, and its tone. The crop is
  never upscaled past 1.03x of its capture pixels.
- **Glow:** the outline sits outside the section and hides nothing in it.
- **Copy:** no film, movie, real title, brand, rating, price, Free or New in the art's own text.

## Phone, 1080 x 1920

Device 900 base units wide. A capture pixel is drawn at 0.777 in the device.

| Shot | Cap. | Card | Glow | Copy | Notes |
| --- | --- | --- | --- | --- | --- |
| 01 home | yes, 5 words, 2 lines, centred under the mark | none | n/a | yes | A wall of real crops: 3 tablet Continue watching cards, 5 TV chat tiles and 4 phone poster cards, drawn at 0.62 to 0.95 of their capture pixels, so they are crisp. All four tones are in the strip. No device, as Google TV's first shot |
| 02 chat | yes, 4 words | First poster row, 1.24x, blue | yes | yes | Two demo videos have no poster art on purpose: they show the app's own generated cover |
| 03 plays | yes, 4 words | Transport row, 1.19x, violet | yes | yes | Video on video: the card is the same frame as the screen behind it, so only the glow and the larger size set it apart. Weaker than the others |
| 04 resume | yes, 4 words | Continue watching, 1.17x, coral | yes | yes | The crop ends above the meta line, with 34 px of card fill under it so the nav pill does not show. A sliver of the original row shows under the card in the bottom 30 px |
| 05 downloads | yes, 3 words | One download card, 1.27x, amber | yes | yes | The promo build has no in-progress download, so the card is the finished "Lesson 3, Coding from Zero" download (see "Open for the owner") |
| 06 subtitles | yes, 4 words; the longest caption, side padding 30 | Track list and timing, 1.19x, white | yes | yes | The full-screen phone subtitle sheet (new `picker` capture). Only subtitles are shown: "sound" is not pictured |
| 07 screens | yes, 4 words | none | n/a | yes | A drawn TV (TV Home), a tablet (loader) and a phone (a chat), each with its own real capture. There is no brand look |
| 08 private | yes, 4 words | App lock group (PIN, allowed chats), 1.29x, green | yes | yes | The card is placed so "APP LOCK" stays readable above it, and it covers the page's paragraph that names Telegram |

The phone status bar reads 9:30 with wifi and a full battery on every drawn phone.

## Tablets, 7 inch 1920 x 1080 and 10 inch 2560 x 1440

Device 1360 base units wide at y 175. A capture pixel is drawn at 0.676 (7 inch) or 0.507 (10 inch).

| Shot | Cap. | Card (7 / 10 inch) | Glow | Copy | Notes |
| --- | --- | --- | --- | --- | --- |
| 01 home | yes, one line, 5 words | Continue watching, 1.24x / 1.30x, blue | yes | yes | The 10 inch card shows 5 cards with titles; the 7 inch crop ends on the thumbnails, so it shows no titles |
| 02 plays | yes, 4 words | Resume panel (poster, title, "Resuming from 13:54"), 1.14x on both, violet | yes | yes | The loader of the same video |
| 03 series | yes, 4 words | Episodes panel, 1.24x / 1.38x, coral | yes | yes | The original panel continues under the card's bottom edge (S1 E5 or E6 peeks out). It reads as the list going on, but it is visible |
| 04 subtitles | none, by design | none | n/a | yes | A bare full-bleed 16:9 capture of the player with the subtitle sheet, as the brief asks |

Where the tablets depart from the brief: the device sits higher than on the phone, so its bottom bezel
shows inside the frame and is only just cut by the edge. When the device was lower, the cards covered
too much of the screen. The bezel is cut on both sizes, so it still reads as "cropped at the bottom",
but only just.

## Feature graphics, 1024 x 500, 24 bit, no alpha

| File | Notes |
| --- | --- |
| feature-graphic-tv.png (chosen) | Black ground with a four-tone strip and haze. The mark and "Your videos, on every screen." start at x 130 (12.7 per cent). A drawn TV with TV Home ends at x 900 (88 per cent). Its Continue watching row is lifted at 1.37x of the TV's scale, in blue, and overlaps the TV's lower left corner. Nothing important is in the outer 12 per cent. Fine detail is the small TV Home, which is texture, not message |
| feature-graphic.png | The phone-led alternative: the same text, and a phone with a chat's videos and its first poster row lifted at 1.36x, in blue. The phone runs off the bottom edge, which only cuts the lower posters |

## TV, 1920 x 1080

Unchanged in this redraw (not re-rendered; the files are byte for byte as on main).

## Compared with the previous tonal set

The tonal set used light pastel grounds, outline devices and a two-tone caption with a subline. This set
is darker and more uniform. Each shot points the eye at one real section, so it reads as one product line
with the Google TV listing the owner liked. The cost is that it is less varied from shot to shot, and
the phone set no longer has a subline to say that it syncs to TV and computer (shot 7 shows it instead).

## Open for the owner

- **Shot 5:** the lifted card is a finished download, not one in progress. Showing a progress bar would
  need a demo in-progress state in the promo build (`downloads_demo`).
- **Shot 6:** the caption says "and sound", but only subtitles are pictured. Option: "Subtitles, your
  way." (3 words).
- **Shot 3:** the transport card over the same video frame is the weakest lift. Option: lift the top
  bar (title and the lock/fit buttons) instead.
- **Tablets:** the bottom bezel shows (see above). Moving the device lower means smaller cards, or
  cards that cover most of the screen.
