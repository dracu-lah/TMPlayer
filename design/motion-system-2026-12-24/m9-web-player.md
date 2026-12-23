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

Not measured: closing from fully open and opening again, at 70 % (all panels), at 30 % too for the speed menu,
the episodes bottom sheet and the phone's More sheet. The test found the panel already gone. Open.

Open: after a short finger pull the episode sheet rested about 20 px low (expected 0).
Not tried: a real finger, a real phone, a television, dropped frames.
