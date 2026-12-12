# Promo artwork credits

The demo titles in the promo build (and so in the screenshots on the site and in the README) are
invented, but their pictures are real photographs from [Unsplash](https://unsplash.com), used under
the [Unsplash License](https://unsplash.com/license). `scripts/promo-art.py` cuts each one into the
title's backdrop, its poster (the title lettered on it by TMPlayer, in Poppins) and, for the shows,
the episode thumbnails. The source PNGs live in `promo-art-src/`, which is not committed.

| File | Used as | Photo | Photographer | Licence |
| --- | --- | --- | --- | --- |
| `promo_saltwater_lanterns` | Saltwater Lanterns | <https://unsplash.com/photos/TcwVGNYXWYw> | [Atul Vinayak](https://unsplash.com/@atulvi) | Unsplash License |
| `promo_quiet_orbit` | The Quiet Orbit | <https://unsplash.com/photos/wAkLQnT2TC0> | [NASA](https://unsplash.com/@nasa) | Unsplash License |
| `promo_monsoon_express` | Monsoon Express | <https://unsplash.com/photos/8BTrldpHRMY> | [Fabio Sasso](https://unsplash.com/@abduzeedo) | Unsplash License |
| `promo_paper_kingdoms` | Paper Kingdoms | <https://unsplash.com/photos/Ay7Nkvc49ag> | [Carolina Garcia Tavizon](https://unsplash.com/@karock12) | Unsplash License |
| `promo_harbour_lines` | Harbour Lines | <https://unsplash.com/photos/bjwb2MdLSu0> | [Athanasios Papazacharias](https://unsplash.com/@thanasis_p) | Unsplash License |
| `promo_skybound_academy` | Skybound Academy | <https://unsplash.com/photos/ap3LXI0fPJY> | [Jason Mavrommatis](https://unsplash.com/@jasonblackeye) | Unsplash License |

Everything else in the demo (Neon Tiffin, Last Light at Kestrel Point, Wild Coasts, the Python
course, the clips and the chat avatars) has no picture on purpose and shows the app's own generated
cover, as a real Telegram file without one does. The `promo_bbb_*.webp` Big Buck Bunny art, which
the desktop render tests use, is credited in `THIRD_PARTY_NOTICES.md`.

## Demo mode clips (Google Play build)

The three videos that play in the demo are 60 second re-encoded excerpts of the Blender
Foundation's open videos, CC BY 3.0 (<https://creativecommons.org/licenses/by/3.0/>). They are
served from the `tmplayer-media` R2 bucket, not shipped in the app.

| Video | Credit | Source |
| --- | --- | --- |
| Big Buck Bunny | (c) 2008 Blender Foundation | <https://peach.blender.org> |
| Sintel | (c) Blender Foundation | <https://durian.blender.org> |
| Tears of Steel | (CC) Blender Foundation | <https://mango.blender.org> |

The two backdrops in `app/src/demo/res` (`demo_clip_sintel_backdrop.webp`,
`demo_clip_tears_backdrop.webp`) are stills from Sintel and Tears of Steel, scaled down, under the
same licence. The Big Buck Bunny art is `promo_bbb_*.webp`, credited above.
