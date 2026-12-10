# Audio (T5, 2026-12-10)

Raw audio is gitignored (`public/audio/vo`, `public/audio/music`); regenerate with `tools/audio/` (needs `GEMINI_API_KEY`, ffmpeg; scripts expect `raw/` and `music/` folders next to them). Captions: `src/captions/<video>.json` (Remotion `Caption[]`, one entry per script word, text exactly as in the script).

Voice: Gemini TTS `gemini-3.8-flash-tts` through the Interactions API (style in `speech_metadata`, `<short pause>` for (beat), `<long pause>` for (pause); the older generateContent path reads the style text aloud). Candidates Sulafat, Achird, Callirrhoe; chosen **Callirrhoe** for all four (female, easy-going; ranked most human sounding by a Gemini listening comparison on the trailer take, no glitches, about 120 to 155 wpm after the pace fix on shorts 04 and 06). Post: trim, internal silences capped at 0.3 s, high-pass 80 Hz, de-esser, 2.5:1 compressor, loudnorm -16 LUFS, TP -1.5. Each line is placed at its shot start (shifted later only to avoid overlap); the trailer line "This is TMPlayer. (pause) A free, open source player..." is sped 1.12x to fit its 5.5 s slot.

Music: Lyria `lyria-3.5` (returns MP3 44.1 kHz only, no WAV, length not controllable: about 62 to 66 s). Two variants per video generated with the script's prompt, one chosen, trimmed to the video length with a 2 s fade out, converted to 48 kHz 24 bit WAV, set to -20 LUFS.

| Video | VO file | Voice | VO length / speech ends | VO LUFS | Music file | Music (variant, length) | Music LUFS |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Trailer | `vo/trailer.wav` | Callirrhoe | 60.0 s / 55.4 s | -16.3 | `music/trailer.wav` | v2, 60.0 s | -20.0 |
| Short 04 | `vo/short-04-wont-play.wav` | Callirrhoe | 27.0 s / 25.4 s | -16.2 | `music/short-04-wont-play.wav` | v1, 27.0 s | -20.0 |
| Short 05 | `vo/short-05-how-it-works.wav` | Callirrhoe | 22.0 s / 21.0 s | -15.9 | `music/short-05-how-it-works.wav` | v3, 22.0 s | -20.0 |
| Short 06 | `vo/short-06-open-source.wav` | Callirrhoe | 22.0 s / 21.3 s | -15.7 | `music/short-06-open-source.wav` | v2, 22.0 s | -20.0 |

Why these music variants (a model listened and judged; no human has yet): trailer v2 has the groove by 0:09, a breakdown near 0:36 to 0:43 and ends on the tonic near 1:00 (the script wants breakdown 0:41 to 0:49 and last chord 0:57.5, so T6 cuts the picture to the music or nudges with a trim). Short 04 v1 opens on the single hit (v2 has a violin slide first). Short 05: v1 has whistling and v2 vocal "ooh" in the first 5 s, so a third take (v3, prompt plus "strictly instrumental, no humming or whistling") was used, judged clean. Short 06 v2 has the softer felt piano. The shorts are cut at 22 to 27 s of a 60 s piece, so they fade out and do not end on Lyria's own final chord; the script's "button" or "resolve" cue is not there (T6 can add the SFX).

Captions: whisper.cpp 1.5.5 `medium.en` (installed under `whisper.cpp/`, gitignored) through `@remotion/install-whisper-cpp` 4.0.549, then `tools/audio/fix-captions.mjs` aligns the words to the script text (spoken forms "T M Player", "tmplayer dot org slash guides" keep the script's spelling; "dot" and "slash" are split out of whisper's "." and "/"). Interpolated words (no whisper match, confidence 0.5): trailer 6 (open source, Eight, twenty-two, thirty-four, thousand, ...), short 04 3, short 05 0, short 06 4: their timing is estimated between neighbours, check in T6 if a caption highlight looks off.

Not heard by a person: voice naturalness and music taste are model judged and by loudness/clipping checks (no clipping, TP under -1.5 dBTP). Please listen to `vo/*.wav` before the final render.
