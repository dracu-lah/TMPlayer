# Short 05: "How TMPlayer works, in three steps" (22 s, 9:16)

Status: draft for the user's approval (T3, 2026-12-10).
Format: 1080x1920, 30 fps, 660 frames. Matches Instagram post 05 (`site/design/social/post-05-how-it-works/`).
Text stays between y 250 and y 1520. Shared rules are in [README.md](README.md).

Upload title (suggestion): `Your Telegram chat videos on the TV in 3 steps #shorts`

## Shot table

| # | In | Out | Dur | Visual (type, id) | On-screen text | Voiceover | Music cue | SFX cue | Transition / effect |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 00:00.0 | 00:02.0 | 2.0 | veo V5: vertical, a remote's OK press and a TV lighting up in a cosy room | "Your Telegram videos on the TV" | Your Telegram videos, on the TV? | Ukulele strum on 00:00.0 | X1 remote click 00:00.3, X2 TV power hum 00:00.5 | Slow push in; text types on word by word |
| 2 | 00:02.0 | 00:03.5 | 1.5 | clay-art A1 (teal play tile) + kinetic "3 steps" | "How TMPlayer works", big "3 steps" | (beat) Three steps. | Groove enters | X3 soft clay pop | Tile spring scales in, "3" counts 1, 2, 3 quickly |
| 3 | 00:03.5 | 00:08.5 | 5.0 | clay-art A9 (phone with QR pattern and key), then app-capture C2 TV sign in with QR in a rounded frame | "1. Sign in", small: "Scan a QR code, or use your phone number" | One. (beat) Sign in with your Telegram account. Scan a QR code, or use your number. | Bed | X4 soft confirm chime 00:08.0 | Clay slides up out of frame as the capture card rises in (300 ms) |
| 4 | 00:08.5 | 00:12.5 | 4.0 | clay-art A10 (chat bubbles), then app-capture C10 phone chat list, tap on "Family Archive" | "2. Pick a chat", small: "Any chat or channel with videos" | Two. (beat) Pick a chat or channel with videos in it. | Bed | X18 soft tap 00:11.0 | Push left; tap ripple on the row |
| 5 | 00:12.5 | 00:17.5 | 5.0 | clay-art A2 (TV with phone and laptop), then app-capture C11 phone player playing "Beach trip 2024" | "3. Press play", small: "TV, phone, computer or web" | Three. (beat) Press play, on the TV, your phone, your computer, or the web. | Lift | X6 OK click 00:13.0, X7 soft whoosh 00:13.3 | Clay TV zooms in to become the player (screen match cut) |
| 6 | 00:17.5 | 00:22.0 | 4.5 | kinetic E2 vertical end card | Logo, "Free and open source", "tmplayer.org", "tmplayer.org/legal", "Unofficial, not affiliated with Telegram." | Free and open source. (beat) tmplayer dot org. | Warm ending strum at 00:21.0 | X3 soft clay pop | Card rises and fades in |

Voice words: 53, over about 20 s.

## Asset details

### Veo (Veo 3, 9:16, 8 s clip, 2 s used)

- **V5**: `Vertical shot, evening, a cosy living room with a warm lamp. In the foreground a hand holds a plain black TV remote with no logos and presses the centre button; in soft focus behind, a flat TV on a low cabinet turns on and glows an even light blue. Gentle push in. Warm, calm, 35mm look, shallow depth of field. No text, no logos, no readable screen content.`

### App captures

- **C2** TV sign in with QR (`--ez tv true --es screen signin-qr`), same frame as the trailer's.
- **C10** phone chat list (`--es screen chats-first`, portrait): "Family Archive", "Weekend Clips", "Nature Videos", "Study Hub" only; tap "Family Archive".
- **C11** phone player (`PromoPlayerActivity --ez playing true`), the picture a neutral beach clip (stock S2) titled "Beach trip 2024".

### Clay art (existing stills)

- **A1** `site/design/social/post-05-how-it-works/cover-raw.png`, **A9** `s1-raw.png`, **A10** `s2-raw.png`, **A2** `s3-raw.png` (same folder).

### Stock

- **S2** (shared with the trailer and short 04, the picture inside the player): keywords `beach waves family walking`, `sunny beach holiday drone`, `kids running on beach`. Need: no faces close enough to identify, no logos, 1080p or better, 6 s usable.

## Music (Lyria)

`Friendly acoustic pop instrumental, 104 bpm, light and warm, sunny, ukulele strums, acoustic guitar, hand claps, glockenspiel accents, soft shaker, warm upright bass. Opens on one ukulele strum, steady groove, a small lift for the last third, ends on a warm final strum. 22 seconds. No vocals, no lyrics, no whistling.`

## Voice (TTS)

Direction: `Warm, upbeat, neutral English, a friend explaining three easy steps, relaxed and clear, about 130 words a minute, a light lift on "One", "Two", "Three". Pauses: (beat) about 0.3 s. Say TMPlayer as "tee em player".`

```
Your Telegram videos, on the TV? (beat) Three steps.
One. (beat) Sign in with your Telegram account. Scan a QR code, or use your number.
Two. (beat) Pick a chat or channel with videos in it.
Three. (beat) Press play, on the TV, your phone, your computer, or the web.
Free and open source. (beat) tmplayer dot org.
```
