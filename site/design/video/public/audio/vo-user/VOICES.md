# Style voices (G3, 2026-12-10)

Raw takes, line files and `vo.wav` are gitignored (`public/audio/vo-user/<style>/`); regenerate with `tools/audio/` (`takes.py`, `takes_extra.py`, `pick.py`, `post_styles.py`, captions below; needs `GEMINI_API_KEY`, ffmpeg with rubberband, numpy). Not heard by a person: picks are by back-transcription match plus Gemini listening panels, so please listen before the final render.

TTS: `gemini-3.8-flash-tts` through the Interactions API, delivery style in `speech_metadata` (never in the text), `<short pause>` / `<long pause>` for `(..)` / `(...)`, `(.)` as a comma, `(sigh)` as `[sigh]`. All 16 voices tried work for Malayalam (ml-IN) without a language flag; 3 candidates per role, 2 lines each, judged by transcribing back (difflib vs script) and by a Gemini listening panel (naturalness, Kerala accent, role fit).

| Role | Video | Candidates (judge score) | Voice | Why |
| --- | --- | --- | --- | --- |
| Boss | 01 | Charon (9), Fenrir (7), Algenib (7.5) | **Charon** | deep, bored swagger; Algenib too theatrical, Fenrir raspy |
| Rival bidders | 01 | Puck (9.5), Sadachbia (8, adds an unscripted word), Orus (7) | **Puck** | nervous, natural breaths |
| Amma | 03 | Gacrux (9.5), Vindemiatrix (8.5), Sulafat (7.5) | **Gacrux** | calls from a distance, warm, bossy |
| Achan | 03 | Rasalgethi (9.5), Iapetus (7), Umbriel (7) | **Rasalgethi** | slow, dry grumble |
| You (POV) | 03 | Achird (9.5), Zephyr (7.5), Sadaltager (7, skipped a phrase) | **Achird** | lazy, a real sigh |
| Founder | 02, 04 | Achird (9.5), Puck (8), Sadaltager (8) | **Achird** | casual, Indian English, voice note feel |

Takes: 3 per line (more for weak lines: boss L05 and skit L05, L08, L11 got 3 extra takes with a changed style), picked per line by script match, dropping truncated takes. Pick = take number below. Boss pitch shift was tried at -1 semitone and dropped (Charon is deep already, the shift sounded processed).

Post chain (`post_styles.py`): trim, high-pass (80 to 130 Hz), de-esser, light 2:1 compressor, internal silences capped at 0.5 s (breaths stay), synthetic room reverb per role (boss and rivals small room, wet 13%; Amma kitchen RT 0.6 s, wet 30%, low-passed 7 kHz, -3.5 dB so she is further away; Achan living room, wet 18%, -2 dB; you and founder nearly dry), 24 bit 48 kHz mono, gaps of 0.26 to 0.42 s between lines, one gain so `vo.wav` is -16 LUFS, soft limiter at -1.7 dBFS (true peak -1.6 dBTP). The same gain is on each line file. `lines.json` has every line's start and end in `vo.wav`.

| Video | `vo.wav` length | LUFS / TP | Lines (length s, take) |
| --- | --- | --- | --- |
| 01 Sheru boss (Malayalam) | 15.2 s | -16.4 / -1.6 | L01 2.3 (1), L02 1.7 (2), L03 1.1 (2), L04 2.3 (1), L05 3.4 (5), L06 2.6 (3) |
| 02 TV remote (English) | 16.2 s | -16.4 / -1.6 | L01 4.1 (1), L02 1.4 (3), L03 3.5 (1), L04 2.7 (3), L05 3.2 (1) |
| 03 Family skit (Malayalam) | 33.2 s | -16.1 / -1.7 | L01 2.2 (1), L02 2.0 (1), L03 2.8 (1), L04 1.8 (3), L05 3.8 (5), L06 1.9 (3), L07 1.5 (1), L08 0.8 (5), L09 2.5 (3), L10 2.4 (1), L11 4.1 (4), L12 3.7 (1) |
| 04 Founder reply (English) | 43.7 s | -16.2 / -1.6 | L01 5.6 (1), L02 5.0 (2), L03 2.4 (1), L04 4.2 (1), L05 5.2 (1), L06 7.1 (3), L07 5.5 (3), L08 4.5 (2), L09 1.5 (1) |

Captions (`src/captions/styles/`, committed): `<style>.json` is `Caption[]` against `vo.wav`; `01` and `03` also `<style>.en.json`, one gloss entry per line. English (02, 04): whisper.cpp `medium.en` through `tools/audio/captions-en-styles.mjs`, aligned per line to the script words (02: 2 interpolated words, 04: 5, confidence 0.5; "T M Player" and "one point twenty-nine" are the usual ones). Malayalam (01, 03): no usable Malayalam whisper model here, so word times are **estimated** (`tools/audio/captions_ml.py`: the line's real speech window from the audio, shared by word length, the script's pause snapped to the longest silence). Text is exactly the script words. All 70 Malayalam words have confidence 0.5; expect a word highlight to be off by up to about 0.3 s, line starts and ends are exact.

## Still sounds off (be honest)

- Everything is TTS: the judge panel found no wrong Malayalam words, but Malayalam ASR is unreliable (it hears "ചാറ്റ്" as "ചാട്ട"), so a native listener may still catch a stress or a word.
- Boss L04 "ഹഹ്" is a synthetic scoff; boss L05 is 3.4 s and L01 2.3 s, longer than the beat table slots (1.6 s and 1.4 s): G4 must stretch those shots or cut the line. Rivals (L02 1.7, L03 1.1) fit.
- Skit L11 ("ടി എം പ്ലെയർ") and L05 ("HDMI കുത്തി") are the stiffest lines; L08 is 0.8 s, a short "ആഹാ", not a real laugh.
- L13 (everyone laughs) and the film dialogue slots are not generated (no laugh text; slots dropped by plan decision).
- Founder voice is slightly even on long technical lines (04 L06, L07).
- Amma's "far away" is a reverb and level trick on one voice, not a second room recording.
