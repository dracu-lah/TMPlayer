# Play screenshots with Gemini: sample round (owner runs it)

The Google TV glow look was rejected (kept in `archive/`). Now three directions are tested before the whole set is redone: A Apple dark, B Apple light, C Google calm, two shots each (Home, Player). Rules and numbers: `ART-DIRECTION-v2.md`.
1. Open `index.html`. For each of the six shots attach the one capture shown (from `inputs/`) in Gemini, paste the prompt (Copy prompt), ask for 1080 x 1920. Same prompts as text: `PROMPTS-samples.md`.
2. Save the result as `out/sample-A-home.png`, `out/sample-A-player.png`, then B and C. Reload `index.html` and the slots fill in.
3. Check with the list on the page (same posters and words as the capture, no glow, strip, gradient or floating card), pick A, B or C and tell Claude.
4. Play needs the real app: Gemini only edits around the capture. A shot where the UI drifted is redone or taken from the code-rendered set in `design/play-store/`. `inputs/` and `out/*.png` are git-ignored.
