# M9, web player: interrupt table (Chromium, lengths slowed 10x)

| Panel | Interrupted by | What happened | Length |
| --- | --- | --- | --- |
| More panel | Escape at 30 % in | same element: yes; next frame moved 1.4 % | 220 ms (slowed 10x) |
| More panel | Escape at 70 % in | same element: yes; next frame moved 0.4 % | 220 ms (slowed 10x) |
| More panel | Opened again at 30 % out | same element: yes; next frame moved 1.7 % | 160 ms (slowed 10x) |
| Speed menu | Escape at 30 % in | same element: yes; next frame moved 3.6 % | 160 ms (slowed 10x) |
| Speed menu | Escape at 70 % in | same element: yes; next frame moved 1.4 % | 160 ms (slowed 10x) |
| Episodes panel | Escape at 30 % in | same element: yes; next frame moved 1.0 % | 220 ms (slowed 10x) |
| Episodes panel | Escape at 70 % in | same element: yes; next frame moved 0.4 % | 220 ms (slowed 10x) |
| Episodes panel | Opened again at 30 % out | same element: yes; next frame moved 2.0 % | 160 ms (slowed 10x) |
| Episodes bottom sheet | Escape at 30 % in | same element: yes; next frame moved 0.0 % | 220 ms (slowed 10x) |
| More sheet (phone) | Escape at 30 % in | same element: yes; next frame moved 0.9 % | 220 ms (slowed 10x) |

The first run could not measure closing from fully open: the panel was "already gone", and a short pull
seemed to leave the episode sheet 20 px low. Both came from the test: the clip is 4 s long, so the player
went on to the next episode and drew itself anew, mid pull in the second case. The test now loops the clip,
and every case in the table runs, in `webapp/e2e/player-panels.spec.ts`. The pulled sheet comes back to the
same box. Fixed beside it: a way out replaced by another one removed the panel early (`leaving.tsx`), and a
panel opened within 50 ms of closing did not slide in (`sheets.tsx`). Also fixed: the skip, back-to and resumed
cards threw on their way out and put the error screen over the video (`Chrome.tsx`).

Not tried: a real finger, a real phone, a television, dropped frames.
