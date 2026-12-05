# Review panel, round 1 (T12b, 2026-12-05)

Four read-only reviewers looked at the images only, in parallel, each with a short persona brief:
(A) first-time user, buyer and ASO; (B) TV living room user and developer (checked the promo
source too); (C) Play policy and legal; (D) QA and accessibility (thumbnails at 25 per cent).
Findings merged below; one fix pass followed (memory: review loop cap). No second round was run.

## Fixed in this pass

| Image | Who | Sev. | Finding | Fix |
| --- | --- | --- | --- | --- |
| phone/08 | C, A, D | high | "Private by design" and "Nothing is ever sent" claim more than is true (opt in sync file, sign out backup, sponsored message signals are writes) | Caption is now "Your chats stay yours." with the allowed wording "It never sends, forwards, joins or marks anything read" |
| phone/03 search | A, D | high | Slot 3 was one result in a black void, with "No chats are added yet" | Dropped from the phone set; slot 2 is now the chat grid ("Every chat, a library."); search stays in the TV set |
| phone/02 lifestyle | A | high | A mood photo in slot 2 shows no product | Moved to slot 3; slots 1 and 2 are real UI |
| phone/04 | A, B | medium | "Pick up on any device" over a one phone detail page | Now "Resume where you stopped." with sync as the subline |
| tv/05 detail | B, C | high | File name row reads like a release name (`...2160p.WEB-DL.DDP5.1.HEVC.mkv`) | Left out of the TV set (TV shots must stay unaltered, so no crop) |
| tv/*.png | C | medium | RGBA files; Play wants 24 bit PNG for these | Alpha channel dropped losslessly, same pixels |
| tv order | B | medium | Strongest first | Home, chat, series, player, subtitles, search |
| tablet 01 | D, B | high | Subline ran into the tilted tablet's bezel | Scene pushed down and scaled, firmer scrim |
| tablet 02, 03 | A, D | medium | Device and the Season chip cut by the canvas bottom | Smaller device, whole frame visible |
| scenes, captions | D | medium | Subline contrast on photos near 3:1 | Subline white at 88 per cent and a darker top scrim |
| feature-graphic | D, A | low | Tagline edge on mid tone skin | Firmer scrim on the right |

## Not fixed: needs an app or demo data change (outside this task's files)

| Image | Who | Sev. | Finding | Suggested fix |
| --- | --- | --- | --- | --- |
| phone/01, phone/07, tv/01, tablet 01, feature-graphic-tv | B, C, D | medium | The demo carousel says "Film" under Monsoon Express (public copy says "video") | Change the promo metadata type label, then recapture |
| tv/05 (dropped), phone/04 | C | low | "PG-13" rating on demo data | Drop the rating from the promo metadata |
| several | B, C | low | Demo chat names "Cinema Lounge" and "Anime Vault" lean towards the wording the project avoids | Rename the demo chats in PromoCatalog |
| tv/04 player, tablet player | B | high (TV) | The player's demo picture (`demo_coast`) is itself a hand holding a phone, with a red dot; looks like a recording of a phone | Swap the promo player's picture for a plain landscape frame and recapture |
| tv/04 | B | low | The player clock shows the emulator's live time (17:49) | Set the emulator clock before capture, or hide the clock in the promo player |
| icon-512, tv-banner | C | low | The icon's accent is #2AABEE, the same hex as Telegram's brand blue | A lawyer or the user decides; a slightly different blue removes the doubt |
| all | C | low | Confirm the promo art (Monsoon train, ISS picture) licences and that demo titles and names are invented | docs/promo-art/CREDITS.md; T13 |
| home captures | D | low | The "D" avatar of the demo account reads like a personal initial | Optional: a neutral avatar in the promo build |

## Not changed, by decision

| Image | Who | Finding | Why kept |
| --- | --- | --- | --- |
| captions | A | Never say "Telegram" | The project keeps Telegram's name out of graphics; the short and full descriptions say it, with "unofficial" |
| phone/03, tablet 01, scenes | A, D | Device UI inside photos is too small to read | They are mood images; every other slot shows readable UI |
| phone/07 | B, D | The generated TV is about 1.6:1, so the 16:9 capture is slightly squeezed; bottom labels near the bezel | Regenerate the room with a 16:9 screen in a later pass if the user keeps this slot |
| tablet 01 | B | The generated tablet looks like an iPad | Regenerate with an Android style tablet if the user keeps this slot |
| art/scenes/laptop-grid | D | Green tinted keyboard light (generation artefact), sparse grid | Not in the store set; regenerate before using it on the site |
| phone/06 | A | A settings list is plainer than the player | Kept: it shows the most subtitle and sound options in one readable screen |

## Demo data fix and recapture (T12c, 2026-12-05)

The "Not fixed" rows above that needed an app or demo data change are done in the promo build only
(the real app and its strings are untouched):

| Finding | Fix |
| --- | --- |
| "Film" label, "Movies" rows | `app/src/promo/java/com/tmplayer/PromoWording.kt`: a promo-only English overlay (tag `en-x-promo`) that reads "Video" and "Videos"; every other string falls back to the real English |
| PG-13 and other rating tags | `PromoCatalog` certifications are empty, and the canned TMDB answers carry no rating |
| "Cinema Lounge", "Anime Vault", "Nature Docs" | Renamed to "Open Videos", "Animation Club", "Nature Videos" in `PromoCatalog` (the demo folder "Films" is now "Shows") |
| Player picture was a hand holding a phone | The promo player and its scrub thumbnails use the plain harbour backdrop; "Weekend Clips" uses the workshop picture; the TV channel card for the lighthouse video uses the harbour backdrop |
| Live TV clock | `PromoPlayerActivity` pins the controls' clock to 9:41 |
| Demo account name "filmfan" | Now "videofan" (Android promo and desktop fixture) |

Still open: the icon accent (see the T12c hand-off), `tv-home-screen` (the launcher's Recently added
row needs a TV emulator image; the Pixel 6 AVD has no TV launcher), the onboarding pictures under
`ui/src/jvmMain/resources/onboarding/` and `app/src/main/res` (they still carry the old chat names).
Site and README shots are made by `tools/site-shots.py` and `scripts/annotate-shot.py`.
