# Gemini prompts (2 photos)

Tool: Gemini image generation (the owner runs them; Claude cannot generate). Use the largest size
Gemini offers (the 2K or 4K option where there is one): the photo is scaled up to the store size,
and a small one goes soft. Save the PNG, full size, as `design/ios-art/out/hook-iphone.png` and
`design/ios-art/out/hook-ipad.png`, then run `python3 -I design/ios-art/tools/render.py iphone-01
ipad-01`: the hooks switch from the black fallback to the photo by themselves. Art direction:
ART-DIRECTION.md (the block below repeats it). `index.html` has both prompts with a copy button.

Compositing: the renderer keys out the flat `#00FF00` screen, finds its four corners and warps our
real capture onto them under the photo, so a fingertip over the glass stays in front. A plain black
screen works too, with the corners written by hand (ART-DIRECTION.md, last section).

## 1. iPhone hook

Use: iPhone picture 1 (`iosApp/screenshots/iphone/01-hook.png`, 1320 x 2868), the first one seen in
search; the player is composited onto the screen, the caption "Every video, ready to play." sits on
the bottom of the frame.

```
Use case: the opening picture of a video player app's store listing. A black and white photo of a hand holding a phone sideways to watch a video; the app's own screen is composited onto the phone's screen afterwards, and a white caption is set on the bottom of the frame afterwards.
Asset type: one photograph, PNG, no transparency.
Subject: one adult hand (only the hand and part of the forearm, no face, no body) holding a plain modern smartphone sideways in landscape, as if watching a video, thumb and fingers holding the two short ends. The screen faces the camera almost straight on (less than 10 degrees of tilt). The phone is a generic slab with thin, even black bezels and rounded corners and a small black pill-shaped camera cutout near the left short edge of the screen; no logo, no visible camera bump, no buttons on the front. The whole screen is one flat, evenly lit, pure chroma green #00FF00 with no reflection, glare, gradient, picture, icons or text; a fingertip may overlap the screen edge a little, the four screen corners stay visible.
Style: black and white documentary photograph, natural and quiet, shallow depth of field, fine film grain, soft contrast. Everything is greyscale except the phone screen, which stays pure #00FF00 green.
Composition: portrait 9:16, the largest size available (2160 x 3840 ideal, at least 1536 x 2730). The phone is about 70 percent of the image width, its screen a rounded rectangle about 2.17 times as wide as it is tall, the screen's centre at 40 percent of the height. Keep the hand and the phone inside the central 76 percent of the width (the outer 12 percent on each side is cropped). The bottom 25 percent of the frame is calm, dark and empty (an out-of-focus lap or room) for a caption.
Lighting: soft window light from the upper left, gentle falloff, no hard shadows; the green screen is flat and not lit by the room.
Background: an out-of-focus living room in the evening, dark greys, nothing recognisable, no television showing a picture, no posters, no text.
Constraints: no text, no letters, no numbers, no logos, no brand marks, no maker's design details, no watermark, no face, no real person, no jewellery with marks, no extra devices, no green anywhere except the screen, sharp screen edges.
```

## 2. iPad hook

Use: iPad picture 1 (`iosApp/screenshots/ipad/01-hook.png`, 2752 x 2064 landscape); Home with the
sidebar is composited onto the screen, the caption sits on the bottom of the frame.

```
Use case: the opening picture of a video player app's tablet store listing. A black and white photo of hands holding a tablet in landscape on a lap; the app's own screen is composited onto the tablet's screen afterwards, and a white caption is set on the bottom of the frame afterwards.
Asset type: one photograph, PNG, no transparency.
Subject: two adult hands (only hands and part of the forearms, no face, no body) holding a plain modern tablet in landscape, resting it on a lap, the screen facing the camera almost straight on (less than 10 degrees of tilt). The tablet is a generic slab with thin, even black bezels, softly rounded corners and a small dark camera dot centred in the top long bezel; no logo, no keyboard, no pencil, no case. The whole screen is one flat, evenly lit, pure chroma green #00FF00 with no reflection, glare, gradient, picture, icons or text; a thumb may overlap the screen edge a little, the four screen corners stay visible.
Style: black and white documentary photograph, natural and quiet, shallow depth of field, fine film grain, soft contrast. Everything is greyscale except the tablet screen, which stays pure #00FF00 green.
Composition: landscape 4:3, the largest size available (2752 x 2064 ideal, at least 2048 x 1536). The tablet is about 66 percent of the image width, its screen a rounded rectangle 4:3 (1.33 times as wide as tall), the screen's centre at 42 percent of the height. Keep the hands and the tablet inside the central 86 percent of the width and away from the top edge. The bottom 20 percent of the frame is calm, dark and empty (out-of-focus knees and blanket) for a caption.
Lighting: soft window light from the upper left, gentle falloff, no hard shadows; the green screen is flat and not lit by the room.
Background: an out-of-focus sofa and living room in the evening, dark greys, nothing recognisable, no television showing a picture, no posters, no text.
Constraints: no text, no letters, no numbers, no logos, no brand marks, no maker's design details, no watermark, no face, no real person, no jewellery with marks, no extra devices, no green anywhere except the screen, sharp screen edges.
```
