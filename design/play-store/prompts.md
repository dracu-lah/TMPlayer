# Prompts sent to Gemini for the store art (2026-12-05)

Every prompt that left this machine is below, word for word, and nothing else was sent: no
screenshot, no app picture, no chat, no name, no account data. `tools/gen.py` reads this file and
sends the paragraph under each heading to the Gemini image model (`gemini-3-pro-image`, 2K) with
the ratio in brackets; the answer is saved as it came in `art/raw/<name>.png`. The app's own
screens are composited onto the green screens afterwards, on this machine (`tools/composite.py`).

Rules for any new prompt: generic art direction only (light, texture, a scene with a blank flat
green screen), no brand, no logo, no text, no real person's face, no real place.

## Backdrops (one hue per image, Apple style)

### bg-violet (9:16)

Abstract background for a premium mobile app advertisement. Deep near-black ink at the edges, one large soft glow of violet and indigo light rising from the lower centre like light through frosted glass, very subtle fine film grain, gentle smooth gradients, lots of calm empty space. No objects, no shapes with hard edges, no text, no letters, no logo, no people.

### bg-teal (9:16)

Abstract background for a premium mobile app advertisement. Deep near-black ink at the edges, one large soft glow of teal and cyan light coming from the upper left like dawn light through haze, very subtle fine film grain, smooth gradients, lots of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

### bg-amber (9:16)

Abstract background for a premium mobile app advertisement. Deep warm near-black at the edges, one large soft glow of amber and copper light from the lower right like a lamp seen through silk, very subtle fine film grain, smooth gradients, lots of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

### bg-rose (9:16)

Abstract background for a premium mobile app advertisement. Deep near-black plum at the edges, one large soft glow of rose and magenta light in the upper centre, like stage light in fog, very subtle fine film grain, smooth gradients, lots of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

### bg-green (9:16)

Abstract background for a premium mobile app advertisement. Deep near-black ink at the edges, one large soft glow of emerald and mint light from the lower left like light under water, very subtle fine film grain, smooth gradients, lots of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

### wide-violet (16:9)

Wide abstract background for a premium app advertisement on a tablet or a television. Deep near-black ink at the edges, a long soft horizon of violet and indigo light across the lower third, like light through frosted glass, very subtle fine film grain, smooth gradients, a lot of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

### wide-amber (16:9)

Wide abstract background for a premium app advertisement on a tablet or a television. Deep warm near-black at the edges, a soft glow of amber and copper light on the right half, like a lamp through silk, very subtle fine film grain, smooth gradients, a lot of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

### wide-teal (16:9)

Wide abstract background for a premium app advertisement on a tablet or a television. Deep near-black ink at the edges, a soft glow of teal and cyan light on the left half, like dawn through haze, very subtle fine film grain, smooth gradients, a lot of calm empty space. No objects, no hard edges, no text, no letters, no logo, no people.

## Lifestyle scenes (the screen is a flat green screen, our capture goes on it later)

### scene-phone-hand (16:9)

Photograph, close up: a hand holding a plain black modern smartphone sideways in landscape orientation, seen from slightly behind the shoulder, in a cosy room with warm window light in the evening, shallow depth of field, soft bokeh in the background. The whole phone screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle with no reflections, no glare and no content. Thin even black bezels, no camera bump visible, no brand, no logo, no text anywhere. Natural hand with five fingers, no face visible, no rings or tattoos. Calm, premium, realistic.

### scene-phone-hand-tall (9:16)

Vertical photograph: a hand holding a plain black modern smartphone sideways in landscape orientation in the lower half of the frame, seen from slightly behind the shoulder, in a cosy room with warm window light in the evening; above the phone the same softly blurred room continues naturally up to the ceiling, one continuous photograph with no bands, borders or seams. Shallow depth of field. The whole phone screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle with no reflections, no glare and no content. Thin even black bezels, no brand, no logo, no text anywhere. Natural hand with five fingers, no face visible, no rings or tattoos. Calm, premium, realistic.

### scene-tv-living (16:9)

Photograph of a calm modern living room in the evening: a large flat television mounted on a plain wall above a low wooden sideboard, a soft sofa edge and a blanket in the foreground out of focus, warm lamp light, a plant. The whole television screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle seen nearly straight on, with no reflections and no content. Thin black bezel, no brand, no logo, no text, no people, no pictures on the walls with any text. Realistic, premium interior photography.

### scene-tv-living-tall (9:16)

Vertical photograph of a calm modern living room in the evening: a large flat television mounted on a plain wall in the lower middle of the frame, above a low wooden sideboard, the soft edge of a sofa and a blanket in the foreground out of focus, warm lamp light, a plant; the upper third of the frame is a calm plain wall in soft shadow with nothing on it. The whole television screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle seen nearly straight on, with no reflections and no content. Thin black bezel, no brand, no logo, no text, no people. Realistic, premium interior photography.

### scene-tablet-lap (16:9)

Photograph: a plain black tablet held in landscape on a person's lap on a sofa, seen from above at a gentle angle, knitted blanket, warm afternoon light, shallow depth of field. The whole tablet screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle with no reflections and no content. Thin even bezels, no brand, no logo, no text, no face visible, natural hands with five fingers. Calm, premium, realistic.

### scene-phone-tray (16:9)

Photograph: a plain black smartphone standing in landscape on a small wooden bed tray on a made bed with soft linen sheets, a cup of tea beside it, morning window light, shallow depth of field. The whole phone screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle facing the camera nearly straight on, with no reflections and no content. Thin even bezels, no brand, no logo, no text, no people. Calm, premium, realistic.

### scene-laptop-desk (16:9)

Photograph: an open plain silver laptop on a light wooden desk by a window, a small plant and a notebook beside it, soft daylight, shallow depth of field, seen from the front at a slight angle. The whole laptop screen is a perfectly flat, evenly lit, pure chroma key green (#00FF00) rectangle with no reflections and no content. No brand, no logo, no text, no keyboard letters readable, no people. Calm, premium, realistic.
