# Review, 2026-12-07

Every picture opened at full size and checked against the owner's decisions of 2026-12-07 and the
App Store plan in `design/store-references/ANALYSIS.md`. Captures: the promo build of `main` at
c6604fe31 (plain demo names, `--ez no_new true`, bars hidden), `scripts/ios-store-pictures.py` on
emulator-5558.

Columns: **Cap.** top centred (unless the layout says), a bold and a regular line, 3 to 6 words per
line, size as a share of the height, accent keyword. **Ground** the decided ground and shadow rule.
**Status** 9:41 with signal, wifi and a full battery where a status bar shows. **Copy** no film,
movie, real title, Telegram name, logo or look, other brand's logo, rating, laurel, Free, New, #1 or
price, in the picture's own text or in the capture.

## iPhone 6.9 inch, 1320 x 2868

| Shot | Cap. | Ground | Status | Copy | Notes |
| --- | --- | --- | --- | --- | --- |
| 01 hook | bottom centred, white, 5 + 5 words, 78 px (2.7%), no accent (white on the photo, as Freeform) | black fallback | none (the player hides it) | yes | **Waits for the photo** (`design/ios-art/out/hook-iphone.png`). Until then the drawn phone lies on its side on black with the landscape player; the top 35% and the band above the caption are empty, which is fine for a placeholder but weaker than the other five. The marker is in these notes only, never in the picture. The keying was proved with a synthetic plate (a tilted green quad and a grey "finger"): the capture lands on the quad, the finger stays in front, no green fringe |
| 02 library | 4 + 4 words, 78 px (2.7%), "a library." in #1B64DA | F2F2F2, device 78% wide, top at 19%, bottom at 94%, soft shadow 13% black 36 px | 9:41 | yes | The chat grid of "Open Videos" (an invented chat). Two tiles are the app's plain colour covers (no art on purpose). Home indicator below the floating bar |
| 03 plays | 4 + 5 words, "it plays." in #79D0F5 | black, no shadow | 9:41 in a strip of the player's own top colour | yes | The portrait player over the demo frame; the title "The Coast", "S01E04 · Nature Videos" are invented |
| 04 home | none | bare, full bleed | 9:41 over Home's picture | yes | Home as it opens: the hero (an invented title), Continue watching, the floating bar. No frame and no home indicator (it sat on the floating bar's edge). The hero line reads "Video · 2022", not "Film" |
| 05 subtitles | left aligned, white, 3 + 4 words, 92 px (3.2%, a statement, larger than the others on purpose) | brand blue #1B64DA (the site's primary), one colour, no shadow | 9:41 over the page's empty top band | yes | The real subtitle page (tracks, timing, look, size, position); the phone bleeds about 9% off the bottom. "Malayalam" and "English" are the demo's track labels |
| 06 screens | the four words are the picture; one regular line below, 5 words, "every screen." in #1B64DA | F2F2F2 | n/a | yes | Text light: four glyphs drawn for the purpose (phone, tablet, TV, laptop: flat near-black bodies, brand blue screens, a play mark), each beside its word. No maker's design: the phone's pill is generic, the laptop has no notch or logo |

Only 01 to 03 show in search: the hook, the library, the player.

## iPad 13 inch, 2752 x 2064 landscape

| Shot | Cap. | Ground | Status | Copy | Notes |
| --- | --- | --- | --- | --- | --- |
| 01 hook | bottom centred, white, 5 + 5 words, 58 px (2.8%) | black fallback | 9:41 Tue Jan 9, wifi, 100% | yes | **Waits for the photo** (`hook-ipad.png`). Fallback: the drawn iPad Pro with Home and the sidebar on black |
| 02 home | 5 + 5 words, "One home." in #1B64DA | F2F2F2, iPad 73% wide, soft shadow | 9:41 | yes | Home scrolled to its rows (Continue watching, Recently added, a chat's row), the sidebar on the left. The account bubble "D" floats top right, as in the app |
| 03 series | 4 + 6 words, "in order." in #79D0F5 | black, no shadow | 9:41 | yes | The series page **without** the metadata switch: with it the page credits its metadata source with that service's logo, and no scroll removes it on the iPad. So the episodes read "Episode 1" to "Episode 4" and the header is the blurred backdrop, not the full poster page |
| 04 player | none | bare, full bleed | none (iOS hides it in the player) | yes | The landscape player with its controls |

## Sizes and format

- iPhone 1320 x 2868, iPad 2752 x 2064 landscape: both are sizes App Store Connect takes (6.9 inch
  class: 1260 x 2736, 1290 x 2796 or 1320 x 2868; 13 inch iPad: 2064 x 2752 or 2752 x 2064). 1320 x
  2868 was kept over 1290 x 2796 because the source and docs already used it and it is the newest
  6.9 inch phone. The iPad set is landscape because the brief asks for a landscape iPad render and
  the sidebar layout; AltStore reads each picture's width and height from the source.
- PNG, 24 bit RGB (alpha dropped losslessly: App Store Connect takes no alpha), at the size drawn,
  never recompressed.

## Open points for the owner

- The two photos. Prompts in PROMPTS.md (copy buttons in index.html). If Gemini will not keep the
  screen green, ask for a plain black screen and write the four corners into `src/shots.js`.
- Landscape iPad pictures in AltStore and SideStore were not seen on a device: if they show small,
  2064 x 2752 portrait is the fallback (the renderer only needs a new size and positions).
- Fonts: the captions use Poppins, the site's face, not SF Pro (Apple's own sets use SF). The status
  bar is drawn in Poppins too.
- The captures are Android renders of the shared screens (Roboto, Android controls); a Mac capture
  should replace them (docs/IOS.md).
