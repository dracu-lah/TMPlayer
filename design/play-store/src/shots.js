// Every store image: id, exact size, output path under design/play-store, strip (two of the accent
// tones in shot.js, or "all"), caption and items (see shot.js). Captures are named <form>/<name>
// under build/shots (tools/capture.py) and are never recoloured. A caption breaks where its "\n" is.
// English only for now. One idea per image, strongest first. Positions are in base units: 1080
// wide for the phone, 1920 for both tablets, 1024 for the feature graphic. A glow card's src is
// [x, y, width, height] in capture pixels; its scale over the device's is kept between 1.1 and 1.4.
//
// Phone device: x 90, y 470, 900 wide, so the screen starts at (120.6, 552.6) and a capture pixel
// is 0.777 base units. Tablet device: x 280, y 175, 1360 wide, the screen at (311.3, 240.0); a 7
// inch capture pixel is 0.676 base units, a 10 inch one 0.507.
window.SHOTS = [
  // Phone, 1080x1920 (9:16), Play phone slots 1 to 8.
  {"id": "phone-01", "size": [1080, 1920], "out": "phone/01-home.png", "strip": "all",
   "items": [
     // A wall of real cards: Continue watching pictures, chat tiles, poster cards, chat tiles.
     {"type": "tile", "shot": "tablet-10/home.png", "src": [214, 1188, 494, 276], "x": 18, "y": 64, "w": 470, "radius": 22},
     {"type": "tile", "shot": "tablet-10/home.png", "src": [729, 1188, 494, 276], "x": 514, "y": 64, "w": 470, "radius": 22},
     {"type": "tile", "shot": "tablet-10/home.png", "src": [1244, 1188, 494, 276], "x": 1010, "y": 64, "w": 470, "radius": 22},
     {"type": "tile", "shot": "tv/chats.png", "src": [96, 652, 834, 164], "x": -230, "y": 354, "w": 520, "radius": 16},
     {"type": "tile", "shot": "tv/chats.png", "src": [972, 456, 834, 164], "x": 316, "y": 354, "w": 520, "radius": 16},
     {"type": "tile", "shot": "tv/chats.png", "src": [972, 652, 834, 164], "x": 862, "y": 354, "w": 520, "radius": 16},
     {"type": "tile", "shot": "phone/chat.png", "src": [384, 942, 314, 472], "x": -110, "y": 484, "w": 270, "radius": 20},
     {"type": "tile", "shot": "phone/chat.png", "src": [42, 942, 316, 472], "x": 186, "y": 484, "w": 270, "radius": 20},
     {"type": "tile", "shot": "phone/chat.png", "src": [384, 286, 314, 472], "x": 482, "y": 484, "w": 270, "radius": 20},
     {"type": "tile", "shot": "phone/chat.png", "src": [724, 286, 314, 472], "x": 778, "y": 484, "w": 270, "radius": 20},
     {"type": "tile", "shot": "tv/chats.png", "src": [96, 848, 834, 164], "x": 40, "y": 915, "w": 520, "radius": 16},
     {"type": "tile", "shot": "tv/chats.png", "src": [972, 848, 834, 164], "x": 586, "y": 915, "w": 520, "radius": 16},
     {"type": "mark", "x": 0, "y": 1236, "w": 1080, "size": 92, "align": "center"},
     {"type": "text", "text": "Your videos,\non every screen.", "x": 0, "y": 1436, "w": 1080, "size": 86, "align": "center"}
   ]},
  {"id": "phone-02", "size": [1080, 1920], "out": "phone/02-chat.png", "strip": ["green", "blue"],
   "caption": {"text": "Every chat,\na library.", "y": 118, "size": 86},
   "items": [
     {"type": "phone", "shot": "phone/chat.png", "x": 90, "y": 470, "w": 900},
     {"type": "glow", "shot": "phone/chat.png", "src": [22, 266, 1036, 676], "x": 40, "y": 764, "w": 1000, "glow": "blue", "z": 2}
   ]},
  {"id": "phone-03", "size": [1080, 1920], "out": "phone/03-plays.png", "strip": ["blue", "violet"],
   "caption": {"text": "Tap, and\nit plays.", "y": 118, "size": 86},
   "items": [
     {"type": "phone", "shot": "phone/player.png", "x": 90, "y": 470, "w": 900},
     {"type": "glow", "shot": "phone/player.png", "src": [0, 1100, 1080, 290], "x": 40, "y": 1380, "w": 1000, "glow": "violet", "z": 2}
   ]},
  {"id": "phone-04", "size": [1080, 1920], "out": "phone/04-resume.png", "strip": ["violet", "coral"],
   "caption": {"text": "Resume where\nyou stopped.", "y": 118, "size": 86},
   "items": [
     {"type": "phone", "shot": "phone/home.png", "x": 90, "y": 470, "w": 900},
     {"type": "glow", "shot": "phone/home.png", "src": [0, 1620, 1080, 552], "padb": 34, "x": 50, "y": 1340, "w": 980, "glow": "coral", "z": 2}
   ]},
  {"id": "phone-05", "size": [1080, 1920], "out": "phone/05-downloads.png", "strip": ["coral", "green"],
   "caption": {"text": "Download\nfor later.", "y": 118, "size": 86},
   "items": [
     {"type": "phone", "shot": "phone/downloads.png", "x": 90, "y": 470, "w": 900},
     {"type": "glow", "shot": "phone/downloads.png", "src": [42, 1044, 996, 306], "x": 50, "y": 1342, "w": 980, "glow": "amber", "radius": 30, "z": 2}
   ]},
  {"id": "phone-06", "size": [1080, 1920], "out": "phone/06-subtitles.png", "strip": ["green", "blue"],
   "caption": {"text": "Subtitles and sound,\nyour way.", "y": 118, "size": 86, "pad": 30},
   "items": [
     {"type": "phone", "shot": "phone/picker.png", "x": 90, "y": 470, "w": 900},
     {"type": "glow", "shot": "phone/picker.png", "src": [0, 316, 1080, 776], "x": 40, "y": 760, "w": 1000, "glow": "white", "z": 2}
   ]},
  {"id": "phone-07", "size": [1080, 1920], "out": "phone/07-screens.png", "strip": ["blue", "violet"],
   "caption": {"text": "Made for\nevery screen.", "y": 118, "size": 86},
   "items": [
     {"type": "tv", "shot": "tv/home.png", "x": 70, "y": 420, "w": 940},
     {"type": "tablet", "shot": "tablet-7/loader.png", "x": 380, "y": 1110, "w": 640},
     {"type": "phone", "shot": "phone/chat.png", "x": 80, "y": 1030, "w": 350, "z": 2}
   ]},
  {"id": "phone-08", "size": [1080, 1920], "out": "phone/08-private.png", "strip": ["coral", "green"],
   "caption": {"text": "Your chats\nstay yours.", "y": 118, "size": 86},
   "items": [
     {"type": "phone", "shot": "phone/settings-privacy.png", "x": 90, "y": 470, "w": 900},
     {"type": "glow", "shot": "phone/settings-privacy.png", "src": [42, 436, 996, 650], "x": 40, "y": 899, "w": 1000, "glow": "green", "radius": 40, "z": 2}
   ]},

  // 7 inch tablet, 1920x1080 (16:9).
  {"id": "tab7-01", "size": [1920, 1080], "out": "tablet-7/01-home.png", "strip": ["green", "blue"],
   "caption": {"text": "All your videos, one home.", "y": 64, "size": 54},
   "items": [
     {"type": "tablet", "shot": "tablet-7/home.png", "x": 280, "y": 175, "w": 1360},
     {"type": "glow", "shot": "tablet-7/home.png", "src": [200, 800, 1720, 400], "padb": 16, "x": 240, "y": 704, "w": 1440, "glow": "blue", "z": 2}
   ]},
  {"id": "tab7-02", "size": [1920, 1080], "out": "tablet-7/02-plays.png", "strip": ["blue", "violet"],
   "caption": {"text": "Tap, and it plays.", "y": 64, "size": 54},
   "items": [
     {"type": "tablet", "shot": "tablet-7/loader.png", "x": 280, "y": 175, "w": 1360},
     {"type": "glow", "shot": "tablet-7/loader.png", "src": [0, 590, 1560, 590], "x": 216, "y": 598, "w": 1200, "glow": "violet", "z": 2}
   ]},
  {"id": "tab7-03", "size": [1920, 1080], "out": "tablet-7/03-series.png", "strip": ["violet", "coral"],
   "caption": {"text": "Every season, in order.", "y": 64, "size": 54},
   "items": [
     {"type": "tablet", "shot": "tablet-7/episodes.png", "x": 280, "y": 175, "w": 1360},
     {"type": "glow", "shot": "tablet-7/episodes.png", "src": [1240, 64, 680, 912], "x": 1130, "y": 250, "w": 568, "glow": "coral", "radius": 46, "z": 2}
   ]},
  {"id": "tab7-04", "size": [1920, 1080], "out": "tablet-7/04-subtitles.png",
   "items": [
     {"type": "bare", "shot": "tablet-7-wide/picker.png", "x": 0, "y": 0, "w": 1920, "radius": 0}
   ]},

  // 10 inch tablet, 2560x1440 (16:9): the same design, larger, from the 10 inch captures.
  {"id": "tab10-01", "size": [2560, 1440], "out": "tablet-10/01-home.png", "strip": ["green", "blue"],
   "caption": {"text": "All your videos, one home.", "y": 64, "size": 54},
   "items": [
     {"type": "tablet", "shot": "tablet-10/home.png", "x": 280, "y": 175, "w": 1360},
     {"type": "glow", "shot": "tablet-10/home.png", "src": [190, 1088, 2370, 477], "padb": 22, "x": 180, "y": 733, "w": 1560, "glow": "blue", "z": 2}
   ]},
  {"id": "tab10-02", "size": [2560, 1440], "out": "tablet-10/02-plays.png", "strip": ["blue", "violet"],
   "caption": {"text": "Tap, and it plays.", "y": 64, "size": 54},
   "items": [
     {"type": "tablet", "shot": "tablet-10/loader.png", "x": 280, "y": 175, "w": 1360},
     {"type": "glow", "shot": "tablet-10/loader.png", "src": [0, 800, 2080, 760], "x": 216, "y": 600, "w": 1200, "glow": "violet", "z": 2}
   ]},
  {"id": "tab10-03", "size": [2560, 1440], "out": "tablet-10/03-series.png", "strip": ["violet", "coral"],
   "caption": {"text": "Every season, in order.", "y": 64, "size": 54},
   "items": [
     {"type": "tablet", "shot": "tablet-10/episodes.png", "x": 280, "y": 175, "w": 1360},
     {"type": "glow", "shot": "tablet-10/episodes.png", "src": [1747, 85, 813, 997], "x": 1130, "y": 290, "w": 568, "glow": "coral", "radius": 34, "z": 2}
   ]},
  {"id": "tab10-04", "size": [2560, 1440], "out": "tablet-10/04-subtitles.png",
   "items": [
     {"type": "bare", "shot": "tablet-10-wide/picker.png", "x": 0, "y": 0, "w": 1920, "radius": 0}
   ]},

  // Feature graphic 1024x500 (no alpha): the chosen TV-led one, and a phone-led alternative.
  // Everything that matters sits inside x 123 to 901 and y 60 to 440 (12 per cent of each edge).
  {"id": "feature-graphic-tv", "size": [1024, 500], "out": "feature-graphic-tv.png", "strip": "all", "haze": 0.3,
   "items": [
     {"type": "mark", "x": 130, "y": 170, "w": 320, "size": 34},
     {"type": "text", "text": "Your videos,\non every screen.", "x": 130, "y": 236, "w": 320, "size": 30, "lh": 1.25},
     {"type": "tv", "shot": "tv/home.png", "x": 470, "y": 105, "w": 430},
     {"type": "glow", "shot": "tv/home.png", "src": [80, 652, 900, 400], "padb": 16, "x": 410, "y": 288, "w": 270, "glow": "blue", "radius": 8, "line": 2.5, "z": 2}
   ]},
  {"id": "feature-graphic", "size": [1024, 500], "out": "feature-graphic.png", "strip": "all", "haze": 0.3,
   "items": [
     {"type": "mark", "x": 130, "y": 170, "w": 320, "size": 34},
     {"type": "text", "text": "Your videos,\non every screen.", "x": 130, "y": 236, "w": 320, "size": 30, "lh": 1.25},
     {"type": "phone", "shot": "phone/chat.png", "x": 640, "y": 70, "w": 230},
     {"type": "glow", "shot": "phone/chat.png", "src": [22, 266, 1036, 676], "x": 580, "y": 136, "w": 280, "glow": "blue", "radius": 8, "line": 2.5, "z": 2}
   ]},

  // Android TV banner 1280x720 (no alpha) and the 512 icon: drawn 2026-12-05 and kept as they are;
  // render.py draws a "keep" entry only when it is named.
  {"id": "tv-banner", "size": [1280, 720], "out": "tv-banner.png", "keep": true,
   "items": [{"type": "banner", "bg": "../art/raw/wide-violet.jpg"}]},
  {"id": "icon-512", "size": [512, 512], "out": "icon-512.png", "keep": true,
   "items": [{"type": "app-icon"}]}
];
