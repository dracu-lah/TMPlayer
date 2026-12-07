// Every iPhone and iPad picture of the AltStore / SideStore source: id, size, output path under
// iosApp/screenshots, ground (bg), caption and items (see shot.js). Captures are named <form>/<name>
// under build/ios-shots (scripts/ios-store-pictures.py). Square brackets mark the accent keyword.
// English only. Only the first three show in search, so the strongest come first.
//
// iPhone 6.9 inch, 1320 x 2868 portrait. iPad 13 inch, 2752 x 2064 landscape (App Store Connect
// takes both; AltStore reads each picture's size from the source).
window.SHOTS = [
  // 1. The hook: the owner's black and white photo of a hand holding the phone on its side, our
  // player composited onto its green screen, a white caption at the bottom. Until
  // design/ios-art/out/hook-iphone.png exists: the fallback, the drawn phone on black.
  {"id": "iphone-01", "size": [1320, 2868], "out": "iphone/01-hook.png", "bg": "#000",
   "caption": {"bold": "All your videos. One home.", "regular": "Straight from your own chats.", "bottom": 190, "size": 78, "tone": "photo"},
   "photo": {"src": "../out/hook-iphone.png", "screen": {"kind": "iphone", "landscape": true, "shot": "iphone-land/player-sub.png", "status": "none"}},
   "fallback": [
     {"type": "iphone", "landscape": true, "shot": "iphone-land/player-sub.png", "status": "none", "x": 60, "y": 1010, "w": 1200, "ground": "dark"}
   ]},
  {"id": "iphone-02", "size": [1320, 2868], "out": "iphone/02-library.png", "bg": "#F2F2F2",
   "caption": {"bold": "Every chat, [a library.]", "regular": "Sorted into shows and seasons.", "y": 190, "size": 78, "tone": "light"},
   "items": [
     {"type": "iphone", "shot": "iphone/chat.png", "status": "strip", "indicator": true, "x": 145, "y": 548, "w": 1030, "shadow": true}
   ]},
  {"id": "iphone-03", "size": [1320, 2868], "out": "iphone/03-plays.png", "bg": "#000",
   "caption": {"bold": "Tap, and [it plays.]", "regular": "Picks up where you stopped.", "y": 190, "size": 78, "tone": "dark"},
   "items": [
     {"type": "iphone", "shot": "iphone/player.png", "status": "strip", "x": 145, "y": 548, "w": 1030, "ground": "dark"}
   ]},
  // 4. Bare: Home full bleed, no caption, no frame, the status bar over its picture.
  {"id": "iphone-04", "size": [1320, 2868], "out": "iphone/04-home.png",
   "items": [
     {"type": "full", "kind": "iphone", "shot": "iphone-full/home.png", "status": "over", "indicator": true}
   ]},
  // 5. One flat brand colour, a bold white caption on the left, the phone bleeding off the bottom.
  {"id": "iphone-05", "size": [1320, 2868], "out": "iphone/05-subtitles.png", "bg": "#1B64DA",
   "caption": {"bold": "Subtitles, your way.", "regular": "Pick the language, timing and look.", "x": 110, "y": 190, "w": 1100, "size": 92, "align": "left", "tone": "brand"},
   "items": [
     {"type": "iphone", "shot": "iphone-full/picker.png", "status": "none", "x": 110, "y": 720, "w": 1100}
   ]},
  // 6. Text light: the four kinds of device, drawn for the purpose, each beside its word; one
  // regular line under them.
  {"id": "iphone-06", "size": [1320, 2868], "out": "iphone/06-screens.png", "bg": "#F2F2F2",
   "caption": {"regular": "One library on [every screen.]", "bottom": 260, "size": 78, "tone": "light"},
   "items": [
     {"type": "wall", "rows": [560, 1110, 1640, 2150]}
   ]},

  // iPad, landscape, the real iPad layout with the sidebar.
  {"id": "ipad-01", "size": [2752, 2064], "out": "ipad/01-hook.png", "bg": "#000",
   "caption": {"bold": "All your videos. One home.", "regular": "Straight from your own chats.", "bottom": 110, "size": 58, "tone": "photo"},
   "photo": {"src": "../out/hook-ipad.png", "screen": {"kind": "ipad", "shot": "ipad-full/home.png", "status": "over"}},
   "fallback": [
     {"type": "ipad", "shot": "ipad-full/home.png", "status": "over", "x": 376, "y": 120, "w": 2000, "ground": "dark"}
   ]},
  {"id": "ipad-02", "size": [2752, 2064], "out": "ipad/02-library.png", "bg": "#F2F2F2",
   "caption": {"bold": "Every chat, [a library.]", "regular": "Sorted into shows and seasons.", "y": 120, "size": 58, "tone": "light"},
   "items": [
     {"type": "ipad", "shot": "ipad/chat.png", "status": "strip", "x": 366, "y": 330, "w": 2020, "shadow": true}
   ]},
  {"id": "ipad-03", "size": [2752, 2064], "out": "ipad/03-series.png", "bg": "#000",
   "caption": {"bold": "Every season, [in order.]", "regular": "The next episode, one tap away.", "y": 120, "size": 58, "tone": "dark"},
   "items": [
     {"type": "ipad", "shot": "ipad/series.png", "status": "strip", "x": 366, "y": 330, "w": 2020, "ground": "dark"}
   ]},
  // 4. Bare: the player full bleed, no caption (iOS hides the status bar while a video plays).
  {"id": "ipad-04", "size": [2752, 2064], "out": "ipad/04-player.png",
   "items": [
     {"type": "full", "kind": "ipad", "shot": "ipad-full/player.png", "status": "none"}
   ]}
];
