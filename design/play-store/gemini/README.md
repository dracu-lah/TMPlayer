# Play screenshots with Gemini (owner runs it)

Style of the Google TV Play listing, built only from the real app captures (Play needs the real app: Gemini edits, it never draws the UI).
1. Open `index.html`. For a shot, attach the listed file(s) from `inputs/` in the Gemini app and paste the prompt (Copy button).
2. Ask for the canvas size shown (phone 9:16 at 1080 x 1920; tablets 16:9; for 10 inch ask for the highest resolution, target 2560 x 1440).
3. Save the result as `out/<id>.png` (for example `out/phone-01-home.png`), then tell Claude.
4. Check against the capture with the owner list in `index.html` and `ART-DIRECTION.md`: same posters, same words, nothing invented; redo or use the code-rendered set in `design/play-store/` if the UI drifted.
5. Claude checks fidelity and the Play rules and converts nothing: Play takes the PNG as it is. `inputs/` and `out/*.png` are git-ignored.
