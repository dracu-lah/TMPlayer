# Short 04: "Telegram video won't play?" (27 s, 9:16)

Status: draft for the user's approval (T3, 2026-12-10).
Format: 1080x1920, 30 fps, 810 frames. Matches Instagram post 04 (`site/design/social/post-04-wont-play/`).
Text stays between y 250 and y 1520 (README "Safe zones"). Shared rules are in [README.md](README.md).

Upload title (suggestion): `Telegram video won't play? The 3 usual causes #shorts`

## Shot table

| # | In | Out | Dur | Visual (type, id) | On-screen text | Voiceover | Music cue | SFX cue | Transition / effect |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 00:00.0 | 00:02.0 | 2.0 | veo V4: close-up, a thumb taps a phone whose screen stays black | "Telegram video won't play?" (big, two lines, centre) | Telegram video won't play? | Starts on a quirky pizzicato hit at 00:00.0 | X13 double tap 00:00.3, X14 soft error blip 00:01.2 | Text slams in (scale 1.15 to 1.0, 100 ms), slight screen shake 4 px on the blip |
| 2 | 00:02.0 | 00:03.5 | 1.5 | clay-art A5 (monitor with warning badge) on #ADE1F6 | "Here's usually why." | (beat) Here's usually why. | Groove enters | X3 soft clay pop | Wipe up from the bottom, clay bobs in (spring) |
| 3 | 00:03.5 | 00:09.0 | 5.5 | clay-art A6 (black TV, sound waves rising) | "1. Black screen, sound plays", small: "Often HEVC (H.265)" | Black screen, but you hear sound? (beat) Often that's HEVC, which the device can't decode. | Bed | X15 low hum while the screen is black | Number chip pops, sound wave arcs pulse to the beat |
| 4 | 00:09.0 | 00:14.0 | 5.0 | clay-art A7 (TV beside a muted speaker) | "2. No sound", small: "Dolby Digital (AC-3), E-AC-3 or DTS" | No sound? (beat) Usually Dolby or DTS audio, which many phones can't decode. | Bed, one bar of near silence at 00:09.0 (the joke: no sound) | X16 record scratch style stop, very short, 00:09.0 | Push left (300 ms); mute badge wobbles once |
| 5 | 00:14.0 | 00:18.5 | 4.5 | clay-art A8 (browser window with red cross) | "3. \"Can't be played here\"", small: "Browsers don't play MKV" | "Can't be played here"? (beat) Browsers don't play MKV files. | Bed | X14 soft error blip on the red badge | Push left; red badge pops |
| 6 | 00:18.5 | 00:23.0 | 4.5 | clay-art A4 (TV with green check), then app-capture C9 phone player playing with the audio track list open | "TMPlayer plays all three.", then "No converting." | TMPlayer plays all of these. (beat) No converting. | Lift, brighter | X17 success ding 00:18.7 | Check badge springs in; clay TV zooms into C9 inside a rounded phone frame |
| 7 | 00:23.0 | 00:27.0 | 4.0 | kinetic E2 vertical end card | Logo, "Full guide: tmplayer.org/guides", "tmplayer.org", "tmplayer.org/legal", "Unofficial, not affiliated with Telegram." | The full guide's at tmplayer dot org slash guides. | Button ending at 00:26.0 | X3 soft clay pop | Card rises and fades in; ends on the card colour |

Voice words: 58, over about 25 s (about 140 words a minute).

## Asset details

### Veo (Veo 3, 9:16, 8 s clip, 2 s used)

- **V4**: `Vertical close-up, a hand holding a plain smartphone with no logos in portrait, the screen is completely black with a small white play triangle in the middle. The thumb taps the play triangle twice, nothing happens, the screen stays black. Soft daylight, shallow depth of field, neutral background of a living room out of focus. No text, no logos, no brand names, no app interface.`

### App captures

- **C9** phone player (`PromoPlayerActivity`, phone, portrait or landscape inside a phone frame, `--ez playing true`), audio track list open showing a Dolby or DTS track label. Picture under the controls: neutral, the "Ladakh on Two Wheels, day 3" clip still or stock S2. If the fixture cannot open the audio list from an extra, show the subtitle picker (`--es picker subtitles`) and say so in the T4 notes.

### Clay art (existing stills)

- **A5** `site/design/social/post-04-wont-play/s1-raw.png`, **A6** `s2-raw.png`, **A7** `s3-raw.png`, **A8** `s4-raw.png`, **A4** `s5-raw.png` (same folder).

## Music (Lyria)

`Light playful tech explainer instrumental, 120 bpm, curious and a little cheeky, pizzicato strings, marimba, soft claps, round bass, a short bright bell on the resolve. Opens on a single pizzicato hit, one bar of near silence about a third in, a bright lift for the last 8 seconds, ends with a clean button. 27 seconds. No vocals, no lyrics.`

## Voice (TTS)

Direction: `Friendly, neutral warm English, like helping a friend fix something, a little playful on the questions, relaxed pace about 135 words a minute. Pauses: (beat) about 0.3 s. Say HEVC as "aitch ee vee see", MKV as "em kay vee", DTS as "dee tee ess".`

```
Telegram video won't play? (beat) Here's usually why.
Black screen, but you hear sound? (beat) Often that's HEVC, which the device can't decode.
No sound? (beat) Usually Dolby or DTS audio, which many phones can't decode.
"Can't be played here"? (beat) Browsers don't play MKV files.
TMPlayer plays all of these. (beat) No converting.
The full guide's at tmplayer dot org slash guides.
```
