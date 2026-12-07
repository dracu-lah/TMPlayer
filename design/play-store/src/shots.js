// Every store image: id, exact size, output path under design/play-store, tone (the backdrop,
// see TONES in shot.js), caption and items (see shot.js). Captures are named <form>/<name> under
// build/shots (tools/capture.py) and are never recoloured. Square brackets mark the caption's key phrase.
// English only for now. One idea per image, strongest first. Positions are in base units: 1080
// wide for the phone, 1920 for both tablets, 1024 for the feature graphic.
window.SHOTS = [
  // Phone, 1080x1920 (9:16), Play phone slots 1 to 8.
  {"id": "phone-01", "size": [1080, 1920], "out": "phone/01-home.png", "tone": "blue",
   "caption": {"text": "All your videos. [One home.]", "y": 120, "size": 76},
   "items": [
     {"type": "phone", "shot": "phone/home.png", "x": 265, "y": 372, "w": 670},
     {"type": "card", "shot": "phone/home.png", "src": [20, 1625, 690, 540], "x": 50, "y": 1336, "w": 560, "radius": 30, "z": 2}
   ]},
  {"id": "phone-02", "size": [1080, 1920], "out": "phone/02-chat.png", "tone": "teal-wash",
   "caption": {"text": "Every chat, [a library.]", "y": 120, "size": 76},
   "items": [
     {"type": "phone", "shot": "phone/chat.png", "x": 108, "y": 420, "w": 864}
   ]},
  {"id": "phone-03", "size": [1080, 1920], "out": "phone/03-plays.png", "tone": "violet-dark",
   "caption": {"text": "Tap, and [it plays.]", "y": 120, "size": 76},
   "items": [
     {"type": "bare", "shot": "phone/player.png", "x": 100, "y": 330, "w": 929, "radius": 64}
   ]},
  {"id": "phone-04", "size": [1080, 1920], "out": "phone/04-resume.png", "tone": "amber",
   "caption": {"text": "Resume where [you stopped.]", "x": 80, "y": 120, "w": 640, "size": 76, "align": "left",
               "sub": "With sync on, on your TV and computer too."},
   "items": [
     {"type": "phone", "shot": "phone/detail.png", "x": 440, "y": 400, "w": 800},
     {"type": "card", "shot": "phone/detail.png", "src": [30, 1320, 1050, 540], "x": 90, "y": 1347, "w": 1040, "radius": 36, "z": 2}
   ]},
  {"id": "phone-05", "size": [1080, 1920], "out": "phone/05-downloads.png", "tone": "coral",
   "caption": {"text": "Download [for later.]", "y": 120, "size": 76},
   "items": [
     {"type": "phone", "shot": "phone/detail.png", "x": 50, "y": 360, "w": 605},
     {"type": "phone", "shot": "phone/downloads.png", "x": 455, "y": 820, "w": 605, "rotate": 6, "z": 2, "shadow": true}
   ]},
  {"id": "phone-06", "size": [1080, 1920], "out": "phone/06-subtitles.png", "tone": "navy-dark",
   "caption": {"text": "Subtitles and sound, [your way.]", "y": 120, "size": 76},
   "items": [
     {"type": "phone", "shot": "phone/settings-subtitles.png", "x": 160, "y": 470, "w": 760},
     {"type": "card", "shot": "phone-land/picker.png", "src": [0, 0, 1230, 790], "x": 100, "y": 1000, "w": 880, "radius": 36, "z": 2}
   ]},
  {"id": "phone-07", "size": [1080, 1920], "out": "phone/07-screens.png", "tone": "grey",
   "caption": {"text": "Made for [every screen.]", "y": 120, "size": 76},
   "items": [
     {"type": "bare", "shot": "phone/home.png", "x": 170, "y": 330, "w": 740, "radius": 64, "blur": 22, "opacity": 0.45},
     {"type": "card", "shot": "tv/home.png", "src": [0, 0, 1920, 1050], "x": 60, "y": 500, "w": 960, "radius": 22, "z": 2},
     {"type": "card", "shot": "tablet-7/loader.png", "x": 60, "y": 1120, "w": 700, "radius": 22, "z": 3},
     {"type": "card", "shot": "phone/chat.png", "x": 700, "y": 1010, "w": 320, "radius": 34, "z": 4}
   ]},
  {"id": "phone-08", "size": [1080, 1920], "out": "phone/08-private.png", "tone": "primary-dark",
   "items": [
     {"type": "icon", "src": "../../../site/public/logo.svg", "x": 80, "y": 130, "w": 180},
     {"type": "text", "text": "Your chats\nstay\n[yours.]", "x": 80, "y": 860, "w": 700, "size": 124, "lh": 1.08},
     {"type": "text", "text": "A PIN and a kids lock. It never sends, forwards, joins or marks anything read.", "x": 80, "y": 1290, "w": 500, "size": 36, "weight": 400, "lh": 1.4, "color": "sub"},
     {"type": "phone", "shot": "phone/settings-privacy.png", "x": 630, "y": 1420, "w": 560}
   ]},

  // 7 inch tablet, 1920x1080 (16:9).
  {"id": "tab7-01", "size": [1920, 1080], "out": "tablet-7/01-home.png", "tone": "green",
   "caption": {"text": "All your videos. [One home.]", "y": 64, "size": 46},
   "items": [
     {"type": "tablet", "shot": "tablet-7/home.png", "x": 240, "y": 176, "w": 1440}
   ]},
  {"id": "tab7-02", "size": [1920, 1080], "out": "tablet-7/02-plays.png", "tone": "violet",
   "caption": {"text": "Tap, and [it plays.]", "x": 120, "y": 390, "w": 540, "size": 72, "align": "left"},
   "items": [
     {"type": "tablet", "shot": "tablet-7/loader.png", "x": 720, "y": 90, "w": 1400}
   ]},
  {"id": "tab7-03", "size": [1920, 1080], "out": "tablet-7/03-series.png", "tone": "teal-dark",
   "caption": {"text": "Every season, [in order.]", "y": 64, "size": 46},
   "items": [
     {"type": "bare", "shot": "tablet-7/episodes.png", "x": 160, "y": 170, "w": 1600, "radius": 28, "blur": 14, "opacity": 0.5},
     {"type": "card", "shot": "tablet-7/episodes.png", "src": [1238, 64, 668, 1082], "x": 1000, "y": 170, "w": 520, "radius": 44, "z": 2}
   ]},
  {"id": "tab7-04", "size": [1920, 1080], "out": "tablet-7/04-subtitles.png",
   "items": [
     {"type": "bare", "shot": "tablet-7-wide/picker.png", "x": 0, "y": 0, "w": 1920, "radius": 0}
   ]},

  // 10 inch tablet, 2560x1440 (16:9): the same design, larger, from the 10 inch captures.
  {"id": "tab10-01", "size": [2560, 1440], "out": "tablet-10/01-home.png", "tone": "green",
   "caption": {"text": "All your videos. [One home.]", "y": 64, "size": 46},
   "items": [
     {"type": "tablet", "shot": "tablet-10/home.png", "x": 240, "y": 176, "w": 1440}
   ]},
  {"id": "tab10-02", "size": [2560, 1440], "out": "tablet-10/02-plays.png", "tone": "violet",
   "caption": {"text": "Tap, and [it plays.]", "x": 120, "y": 390, "w": 540, "size": 72, "align": "left"},
   "items": [
     {"type": "tablet", "shot": "tablet-10/loader.png", "x": 720, "y": 90, "w": 1400}
   ]},
  {"id": "tab10-03", "size": [2560, 1440], "out": "tablet-10/03-series.png", "tone": "teal-dark",
   "caption": {"text": "Every season, [in order.]", "y": 64, "size": 46},
   "items": [
     {"type": "bare", "shot": "tablet-10/episodes.png", "x": 160, "y": 170, "w": 1600, "radius": 28, "blur": 14, "opacity": 0.5},
     {"type": "card", "shot": "tablet-10/episodes.png", "src": [1744, 88, 803, 1388], "x": 1020, "y": 170, "w": 480, "radius": 34, "z": 2}
   ]},
  {"id": "tab10-04", "size": [2560, 1440], "out": "tablet-10/04-subtitles.png",
   "items": [
     {"type": "bare", "shot": "tablet-10-wide/picker.png", "x": 0, "y": 0, "w": 1920, "radius": 0}
   ]},

  // Feature graphic 1024x500 (no alpha): the chosen TV-led one, and a phone-led alternative.
  {"id": "feature-graphic-tv", "size": [1024, 500], "out": "feature-graphic-tv.png", "tone": "blue-deep",
   "items": [
     {"type": "mark", "x": 72, "y": 176, "size": 40},
     {"type": "text", "text": "Your videos,\n[on every screen.]", "x": 72, "y": 250, "w": 300, "size": 27, "lh": 1.28},
     {"type": "tv", "shot": "tv/home.png", "x": 400, "y": 82, "w": 520},
     {"type": "card", "shot": "tv/home.png", "src": [90, 740, 450, 318], "x": 336, "y": 286, "w": 196, "radius": 10, "z": 3},
     {"type": "phone", "shot": "phone/home.png", "x": 846, "y": 198, "w": 108, "z": 2}
   ]},
  {"id": "feature-graphic", "size": [1024, 500], "out": "feature-graphic.png", "tone": "navy-dark",
   "items": [
     {"type": "mark", "x": 72, "y": 176, "size": 40},
     {"type": "text", "text": "Your videos,\n[on every screen.]", "x": 72, "y": 250, "w": 300, "size": 27, "lh": 1.28},
     {"type": "phone", "shot": "phone/player.png", "x": 610, "y": 56, "w": 200},
     {"type": "card", "shot": "phone/home.png", "src": [20, 1625, 690, 540], "x": 480, "y": 262, "w": 190, "radius": 12, "z": 2}
   ]},

  // Android TV banner 1280x720 (no alpha) and the 512 icon: drawn 2026-12-05 and kept as they are;
  // render.py draws a "keep" entry only when it is named.
  {"id": "tv-banner", "size": [1280, 720], "out": "tv-banner.png", "keep": true,
   "items": [{"type": "banner", "bg": "../art/raw/wide-violet.jpg"}]},
  {"id": "icon-512", "size": [512, 512], "out": "icon-512.png", "keep": true,
   "items": [{"type": "app-icon"}]}
];
