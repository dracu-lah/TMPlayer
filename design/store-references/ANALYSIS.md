# Store screenshot style study (2026-12-07)

Read-only study. Nothing here is shipped or copied into TMPlayer. Images live in img/ (git-ignored) and are shown in index.html. Colours were sampled with ImageMagick from a pixel near the top-left corner. Sizes and percentages are measured on the downloaded images (percent of shot height unless said otherwise), good to a few points.

## Sources
- Google Play, 13 listings: Photos, Files, Keep, Google TV, YouTube Music, Home, Clock, Messages, Gmail, Calendar, YouTube, Drive, YouTube on TV. Pixel-only apps were not tried.
- App Store, 11 listings: Apple TV, Music, Podcasts, Sports, Invites, Freeform, Shazam, Apple Store, Final Cut Camera, iMovie, Books. Clips skipped (no longer listed).
- Android TV: only YouTube on TV and the legacy Google TV TV set carry a TV set. Treat Google TV's as history.

## Google's guidance (fetched 2026-12-07)
- Android Developers blog, "Optimize your Play Store listing" (Oct 2022), "Use device imagery with caution": showing a physical device may make screenshots obsolete or alienate users; use screenshots and videos of just the app experience. Also: device-specific screenshots of primary flows, high quality, correct aspect ratio, avoid overloading with text (Play resizes, text can be cut), avoid time-sensitive copy.
- Device art generator page: do not use its graphics in the feature image or screenshots of a Play listing; the screenshot alone without framing is recommended.
- Play Console help "Add preview assets": phones 2 to 8 shots, PNG or JPEG, up to 8 MB, 320 to 3,840 px per side. Tablets and Chromebooks: at least 4, 16:9 or 9:16, 1,080 to 7,680 px, exclude additional text that is not part of the core app experience. Phone status bar: full battery and wifi, no operator or notifications. Feature graphic 1024 x 500, no alpha, focal point central, avoid cut-off zones, no heavy branding repeating the icon, avoid fine detail. Android TV: at least one screenshot, banner 1280 x 720 required. "No device frames, no extra text, only the app interface" is explicit only under Wear OS. The Android TV paragraph does not repeat it, so docs/play-store README's "Play's TV rule" wording is not found on that page; the TV convention (both Google TV sets are bare captures) is the reason to keep TV shots unaltered.
- App Store Connect: 1 to 10 screenshots per size. iPhone 6.9 class: 1260 x 2736, 1290 x 2796 or 1320 x 2868 portrait. iPad 13 inch: 2064 x 2752 or 2048 x 2732 portrait.

## Google Play, what the official apps do
- Background: flat tonal, one colour per set. White (Photos, Keep, Clock, Messages, Calendar, Drive), F8F9FA (Gmail), D3E3FD (Files), 212121 (YouTube). Gradients are the exception: Home pastel wash and YouTube Music one colour per shot walking the spectrum. Google TV is near black with a thin 4-colour strip. No photos or illustrations behind devices.
- Device frame: thin flat vector outline of a punch-hole phone (about 6 to 10 px stroke at 640 px tall), no shadow, no hands, no rooms. 11 of 13 sets draw it. YouTube uses a bare rounded card. YouTube on TV and the Google TV TV set use none.
- Device size: width 62 to 83%, top at 18 to 28% of the height. Photos, Keep, Clock, Home, YouTube Music end at 95 to 97%. Calendar, Gmail, Files, Messages, Drive bleed off the bottom.
- Caption: top centred, 2 lines, starting 6 to 9% from the top, 3.4 to 4.7% of height, Google Sans. Regular, medium or bold by app. Files adds a smaller blue second line. 3 to 8 words, one idea.
- Accent: Photos and Messages colour the key phrase in Google blue.
- Count and order: 4 to 8 phone shots, typically 6. Hook first (a claim or the home screen). Newest or AI features last.
- Variety: the frame position stays almost constant. Variety is in what sits on or over it: floating UI cards leaving the frame (Photos 1, Gmail 2 to 5 zoomed cards over a blurred phone), full-bleed screen in the frame, screen with no frame, zoomed detail, multi-device collage (Messages 5), badge overlap, lock screen widget. No tilt and no hands in any of the 13.
- Material You cues: tonal surfaces without hard borders, pill nav indicator, big rounded buttons, tonal chips, round search bar, FAB. Shots come from a Pixel with a themed wallpaper, so each set shares one seed colour.
- Tablet: same system, caption top centred, one line, smaller, tablet outline, bottom cropped or full. Gmail's tablet hook moves the caption left and bleeds the device off the right.
- TV: YouTube on TV is 5 bare 16:9 captures, no frame, no caption, a visible focus ring.
- Text-light shots: Google TV 1, Gmail 6, YouTube on TV (all). No phone shot is text-free.

## App Store, what the official apps do
- Background: flat per set. F2F2F2 on Music, Podcasts, Sports, Store, Books. Black on Apple TV and iMovie. Saturated colour per shot on Shazam. Invites, Freeform 2 to 6 and Final Cut Camera use the app's own UI full bleed. No photo behind a device except the Freeform hook.
- Frame: photographic render of the current iPhone with Dynamic Island, whole device visible, soft grey shadow on light sets (10 to 15% black, blur 30 to 40 px), none on black sets. iPad: iPad Pro render, landscape, with shadow.
- Size: device 78 to 80% of width, top at 18 to 20%, bottom at 95 to 97%.
- Caption: top centred, 2 lines, 6 to 8% from the top, 2.5 to 3% of height. Bold sentence plus regular second line, or one weight with an accent-coloured keyword in the app tint (Podcasts purple, Books orange, Store cyan). 4 to 8 words.
- Count and order: 3 to 8 shots. Only the first 3 show in search. Hook first.
- Variety: weaker than Google. Variety comes from content. Freeform opens with one black-and-white photo of a hand holding the phone with a white caption at the bottom, then five caption-free full-bleed UI shots.
- iPad: real iPad layout with sidebar on Music and Podcasts.
- Text-light shots: Apple TV 4, Freeform 2 to 6, Invites, Final Cut Camera, iMovie.

## Where the current TMPlayer set departs (facts for the owner)
- Photo scenes: phone 03 (hand), phone 07 (living room TV), tablet 01 (hands on lap), both feature graphic candidates. None of the 13 Google sets uses a photo, hand or room. Apple uses one photo hook (Freeform).
- Outline on 6 of 8 phone shots and 3 of 4 tablet shots. Google's own sets do this (11 of 13), but the Device art page recommends screenshots alone.
- Captions on every tablet shot. Play asks to exclude text that is not core app experience. Google's own tablet shots keep a one-line caption, so this is a soft point.
- Status bar clock 9:41 is Apple's marketing time. Google's Android sets use 9:30.
- Title plus subtitle on all 8 phone shots. Google uses a subtitle on 2 of 13 sets.
- Dark glow backgrounds are close to YouTube Music's colour walk. Google's flat tonal light sets and Material You tint are not used yet.
- Matches: top-centre captions of 3 to 6 words, hook first, one idea per shot, no prices, ratings or time-sensitive text, TV set as unaltered captures.

## What to do for TMPlayer
Rules for every shot: "video" never "film" or "movie", no real titles (promo build's invented library only), no Telegram or other brand's logo or look, no ratings, laurels, "Free", "New", "#1", captions of 3 to 6 words, no em or en dashes. Take captures from the promo build. Take the system (background logic, frame logic, caption logic), not a specific picture.

Prerequisite for Material You: capture the same screens with 4 or 5 seed colours (a wallpaper giving teal, violet, coral, amber, blue) if the promo build's dynamic colour switch works. If not, apply the palette to the backdrops only, never to a faked UI. Settle this first.

### Android phone, 8 shots, 1080 x 1920
System: flat tonal surfaces (5 light, 3 dark), thin flat outline device at 62 to 78% width where used, caption top centred at 6 to 8% from the top, about 4% height, medium weight, key phrase in primary. Status bar 9:30, full battery and wifi.
1. Hook, floating card. Light tonal surface (seed A). "All your videos. One home." Device 64% wide, top at 22%. One real "Continue watching" card cropped from the Home capture, 1.3x, floats over the left edge (Photos 1 pattern).
2. Cropped device, bleed. Pastel two-tone wash (seed B). "Every chat, a library." Device 80% wide, top at 26%, bleeds off the bottom.
3. Screen only, rounded card, no outline. Flat dark tonal surface (seed C). "Tap, and it plays." Player capture as a rounded rectangle, 86% wide, slightly off centre. No hand, no room.
4. Zoomed detail. Light surface (seed D). "Resume where you stopped." left aligned. Resume button and progress bar as a 1.8x detail card top right, half a device bleeding off the right edge beneath.
5. Two devices, one tilted (the only tilt). Seed E. "Download for later." Back capture straight, front one rotated 6 degrees, both 56% wide. Google never tilts: owner's call.
6. Dark tonal with a sheet. Navy tonal surface. "Subtitles and sound, your way." Device bleeding off the bottom, the real subtitle sheet raised to the middle.
7. Floating cards over a blurred screen. Cool grey. "Made for every screen." Phone capture blurred behind, three real UI cards (phone, tablet, TV tile) lifted at 1.2x. Replaces the living-room photo.
8. Brand and trust. Flat primary container tone. App icon top left, 3-line statement low left ("Your chats stay yours."), small device bottom right bleeding off two edges. Text light.

### Android tablet (7 and 10 inch), 4 shots, 16:9 (1920 x 1080 and 2560 x 1440)
1. Flat light tonal surface, one-line caption top centred, landscape tablet outline cropped at the bottom.
2. Caption in a left column, tablet outline bleeding off the right edge.
3. Dark tonal surface, zoomed card (series detail panel) over a blurred tablet, no outline.
4. Bare capture, no caption, no outline, full bleed (player with subtitle sheet).

### Android TV, 6 shots, 1920 x 1080
Unaltered captures: no frame, caption, background or overlay, visible focus ring on every shot. Variety from screens only: Home with Continue watching, chat library, series page, player, subtitles, search with keyboard. The 1280 x 720 banner is the one place for name and mark.

### Feature graphic, 1024 x 500
Central focal point, nothing important in the edge cut-off zones, little fine detail, no icon-like branding. Plan: flat primary container tone, one large real UI card centred and slightly cropped, phone and TV outlines behind at 60% opacity, no photo. (The owner chose feature-graphic-tv.png on 2026-12-07; this plan would restyle it.)

### iPhone 6.9 inch (1320 x 2868 or 1290 x 2796), 6 of up to 10
Current iPhone render with Dynamic Island, whole device visible, soft shadow, caption top centred in 2 lines (bold, then regular), accent keyword in the app tint, status bar 9:41. Only the first 3 show in search.
1. Photo hook, bottom caption. Black-and-white photo of a hand holding the phone, white bold caption bottom centre. The only photo.
2. Flat F2F2F2. "Every chat, a library." Device centred, 78% wide, soft shadow.
3. Black. "Tap, and it plays." Player in the device, no shadow, accent keyword.
4. Bare, no caption, no frame. App Home full bleed. Text light.
5. Saturated flat colour with one TMPlayer brand colour (not a rainbow). Bold white caption left aligned, device bleeding off the bottom, subtitles sheet.
6. Text-only device wall. "Phone. Tablet. TV. Computer." as four device glyphs drawn for the purpose, no other brand's logos.

### iPad (2064 x 2752 portrait or 2752 x 2064 landscape), 4 to 5 shots
Real iPad layout with sidebar.
1. Photo of a hand holding the iPad, bottom caption.
2. F2F2F2, landscape iPad render centred with soft shadow, caption top.
3. Black, series page, accent keyword.
4. Bare full-bleed player, no caption.

## Open questions for the owner
- Keep or drop the photo scenes (phone 03, 07, tablet 01, both feature graphics)? The plan removes them for Android and keeps one photo on iPhone and iPad only.
- Wanted: the tilted shot? 0 of 24 official sets tilt a device.
- Does the promo build support dynamic colour so the Material You seeds are real?
