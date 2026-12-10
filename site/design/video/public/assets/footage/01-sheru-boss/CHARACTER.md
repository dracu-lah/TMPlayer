# "Bhai", the lion boss for video 01 (2026-12-10)

An original lion-headed Kerala don for the Malayalam 9:16 boss video. Same genre as the Sheru Bhai reels
(anthropomorphic lion boss, low angles, haze, swagger, deep comic voice, a laugh, a beat drop), but none of
that character's look: no white suit, no aviators, no gold chain, no wristwatch, no white mane, no name. In VO
he is only "Bhai" (he never says it on screen yet). No brand, logo or trademark anywhere: the remote is
generic and every screen is plain grey.

Note: the user's script (`scripts/styles/01-sheru-boss.md`) still says "no lion, no AI character"; this
character is the brief of 2026-12-10 that overrides it. The script text is not changed yet.

## Look

| Part | Design | Why |
| --- | --- | --- |
| Head | Realistic lion, warm tawny face, thick black-brown mane with silver-grey streaks (an older don), heavy-lidded amber eyes, a healed scar through his **left** eyebrow (image right when he faces camera), a notched ear | dark mane and grey streaks read nothing like the white Sheru lion |
| Eyewear | Thin round gold-rimmed reading spectacles low on the muzzle; he looks over them | replaces the aviators: a "headmaster" don, funnier |
| Outfit | Cream raw-silk full-sleeve shirt with a gold kasavu border on the placket and cuffs; open black waistcoat with gold piping; full-length off-white kasavu mundu; dark brown leather sandals | Kerala mundu meets suit; gold and black like the meme's grade |
| Jewellery | One heavy gold kada bangle (right wrist), gold signet ring with a black stone | replaces chain and watch |
| Hands | Furred lion hands (paws with fingers and dark nails), as the model drew them in every still | keeps the hands consistent; fewer finger glitches than human hands |
| Prop | Long slim matte black TV remote with blank buttons: sceptre on the chest, gavel on the table | the product hook: the remote is his power |
| Rival | Original nervous goat bidder: brown and white goat, short curved horns, wispy goatee, sweat bead, pale blue checked half-sleeve shirt with two pens, grey trousers, a blank white bidding paddle | an everyman "download it" uncle |

References (committed): `char-ref-front.png`, `char-ref-34.png`, `char-ref-full.png` (boss),
`char-ref-rival.png` (goat). Picked from 2 candidates per view; the front seed came from 2 first drafts
(the darker mane one won). Keyframes per beat (`char-kf-<beat>.png`, gitignored) were made from the refs and
are the first frame of each clip.

## How it was made

- Stills: `gemini-3-pro-image` (Nano Banana Pro, the best image model listed for the key on 2026-12-10),
  `generateContent`, 1K, refs passed as inline images.
- Clips: `gemini-omni-1.2-flash`, Interactions API, image-to-video (one keyframe as the first frame), 9:16,
  1080p, 24 fps, 5 to 8 s, with model audio (mute it).
- Tool: `tools/styles/boss_char.py` (img, vid, sheet). Every prompt: `tools/styles/boss_char_prompts.json`.
- Calls: 2 + 6 + 2 stills for refs, 7 + 3 keyframes, 15 video takes. No quota or billing errors.

## Beat to file

Selection by 6-frame contact sheets per take, plus full-size frames for the slam. Kept take is
`char-<beat>.mp4`; usable alternates are `char-<beat>-alt-t<n>.mp4`; `-reject-` has a glitch.

| Beat | File | Takes | Kept | Notes |
| --- | --- | --- | --- | --- |
| Entry walk (slow motion, toward the TV) | `char-entry.mp4` (8 s) | 2 | t1 | walks out of the backlit, smoky doorway toward the lens, dolly back at floor level. Spectacles hard to see at this size (missing in the keyframe, appear later). t2: the foreground TV turns into a CRT with a blue screen |
| Low-angle hero | `char-hero.mp4` (6 s) | 2 | t1 | floor angle, smooth push from full figure to chest, remote held like a sceptre. t2 near identical (alt) |
| Close-up face | `char-face.mp4` (6 s) | 3 | t3 | locked, eyes narrow, slight smirk: subtle. t1/t2 (alt) push fast into an extreme close-up of the eyes: the Sheru-style push-in, use if the edit wants drama |
| Big chair facing the TV | `char-chair.mp4` (6 s) | 2 | t1 | from behind the carved chair, points the remote, settles back. TV plain grey, fully in frame and steady: ready to corner pin. t2 near identical (alt) |
| Remote as gavel | `char-gavel.mp4` (5 s) | 2 | t1 | arm up at 0.0 s, slam with a dust puff at about 1.5 s, holds. TV small and partly behind the chair |
| Laugh close-up | `char-laugh.mp4` (6 s) | 2 | t2 | head back, big laugh, spectacles slip, leans forward still grinning with the remote. t1 (alt): the remote vanishes for a moment |
| Rival reaction | `char-rival.mp4` (5 s) | 2 | t2 | goat flinches, gulps, lowers the paddle, droops. t1 rejected: a white object flies in from the right at about 1 s |

Not generated: the app shots (S7 to S9) come from the real captures; the boss never appears on a TV.

## Voice (boss2)

`public/audio/vo-user/01-sheru-boss/boss2/` (gitignored, regenerate with `tools/audio/boss2.py`):
`L01..L07.wav`, `LAUGH.wav`, `vo.wav` (25.0 s, -16.2 LUFS, -1.6 dBTP), `lines.json`, `takes.json`,
`picks.json`, `laugh.json`, `pilot/`.

- TTS `gemini-3.8-flash-tts`, style in `speech_metadata`: a big old Kerala don, very deep, gravelly,
  chesty, slow, amused menace.
- Voices tried (L05 and L07): **Algenib** (panel 38/40, "sub-bass depth, chesty gravel"), Charon (30.5,
  "throat-strained"), Alnilam (29.5, "too thin"). Algenib won.
- Takes: 6 for L01, L04, L05, L07, 3 for L06, 4 laughs; picked by back-transcription match. Picks: L01 t4,
  L04 t5, L05 t6, L06 t2, L07 t5, laugh t2 (`[laughs heartily]`, panel 9/10). Rivals keep G3's Puck takes.
- Post (`post_styles.py`, role `boss2`): pitch -1 semitone (rubberband, formant kept, quality mode), chest
  EQ (+3.5 dB at 140 Hz, -1.5 dB at 320 Hz and 3.5 kHz), small room 0.3 s at 14 % wet. The laugh is not
  pitch shifted (`boss2laugh`). -1.5 st was tried first.
- Lines: L01 ലേലം തുടങ്ങിക്കോ, L02, L03 (rivals), L04 ഹഹ്. ഡൗൺലോഡോ?, LAUGH, L05 ചാറ്റിൽ ഉള്ളത് നേരെ
  ടിവിയിൽ, L06 ലേലം ഉറപ്പിച്ചു, and the new end line **L07 ലിങ്ക് വേണോ? (..) കമന്റ് ചെയ്യ്: TMPLAYER.**
  ("Want the link? Comment TMPLAYER.", no URL; spoken as ടി എം പ്ലെയർ).
- Captions: `src/captions/styles/01-sheru-boss.json` (25 Malayalam words, the script's words, times
  estimated per line as before, confidence 0.5) and `.en.json` (one gloss per line, the laugh is
  "(laughs)"). They now follow boss2's `vo.wav`, not the G3 Charon one.
- Fixed on the way: `takes.py`'s match score dropped Malayalam vowel signs (ലീലം equalled ലേലം);
  boss2 scores with them kept.

## Weak spots (be honest)

- Nobody has watched the clips in motion at full size or heard the voice: contact sheets and a Gemini
  listening panel only.
- The listening panel calls every version "processed" (even the untouched TTS), so it cannot tell if the
  -1 st shift is audible; listen and drop the shift (`ROLEFX["boss2"]` pitch 0) if it sounds phasey.
- Malayalam ASR is unreliable (it hears ചാറ്റ് as ചാട്ട, TMPLAYER as "DM player"): a native listener must
  check L05 and that L07 clearly says "T M Player".
- The voice is 25.0 s against a 17.5 s cut: the laugh (3.8 s) and L07 (5.4 s) need room; the edit must
  re-time the beats or trim.
- The scar sits on his left brow in every still and clip, though the prompt said right: consistent, so
  kept; the prompt text still says right.
- Entry: spectacles barely visible. Face, gavel and entry backgrounds have a wall calendar with a
  picture and pseudo text, blurred and small: crop or blur in the edit if it reads.
- No clip shares an exact remote model; cut between shots, not within one.
- Clips carry SynthID; disclose "AI generated" where a platform asks.
