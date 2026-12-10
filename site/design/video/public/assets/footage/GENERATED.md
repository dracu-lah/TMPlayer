# Generated footage for the four styles (G2, 2026-12-10)

Model `gemini-omni-1.2-flash` (Interactions API), 9:16, 1080x1920, 6 s, with audio (unused). 2 takes per shot, 38 calls plus 1 test, no quota or billing failures. Kept take is `gen-<shot>.mp4`; the rejected take stays as `gen-<shot>-reject.mp4` (delete when happy). Selection by contact sheets (frames every 1.7 s), not frame by frame: a second look in the edit is still needed.

Prompt prefix on every shot: shot on a mid-range Android phone, handheld micro shake, warm lamp plus dim daylight, slight noise, imperfect framing, real middle-class Kerala home (tiled floor, ceiling fan, steel almirah, clutter), no faces, text, logos, grade or bokeh glow. Screens: "plain flat mid-grey" (TV) or "plain flat bright green" (laptop). Then the shot text from the style's shot list.

Screen corners: NOT measured. The model renders the TV as pale grey-blue to near white, not mid-grey, and the TV is large and fully in frame in all kept clips except the close shots; plan to corner pin by tracking in the edit (or luma key the bright grey panel). Green laptop clips can be chroma keyed.

| Style | Shot (script) | File | Kept | Notes |
| --- | --- | --- | --- | --- |
| 01 | S1, S10 slam | gen-s1-slam | t2 | white cuff and watch, kasavu, fan and almirah visible. Fingers fine. No TV. |
| 01 | S2 push | gen-s2-push | t2 | TV fully visible grey, cushion, kasavu. Camera holds, push is slight: ramp in the edit |
| 01 | S3 pendrive | gen-s3-pendrive | t1 | top-down, bare wrist, remote and pendrive. |
| 01 | S4 flick | gen-s4-flick | t1 | cuff finger flicks pendrive, skids off. |
| 01 | S5 sunglasses | gen-s5-sunglasses | t1 | cuff hand lifts remote. Remote has coloured buttons (reads generic, fine). t2 rejected: a phone frame appeared. |
| 01 | S6 thumb | gen-s6-thumb | t2 | thumb over OK, TV soft. Last second drifts to a different framing: trim to 4 s. t1 rejected: tiny text on the TV. |
| 01 | S11 lean back | gen-s11-leanback | t1 | arm drops remote on cushion, TV plain grey. t2 rejected: tiny text on the TV. |
| 02 | S1 thumb | gen-s1-thumb | t1 | thumb on OK, TV blurred behind. t2 rejected: UI ghost on TV. |
| 02 | S2, S8 shoulder | gen-s2-shoulder | t1 | whole TV, wall mounted, blows out to near white; t2 rejected: TV flickers black. |
| 02 | S4, S7 remote below | gen-s4-remote-below | t2 | remote close, TV soft grey. t1 rejected: logo ghost on TV. |
| 03 | S3 tilt up | gen-s3-tiltup | t1 | phone in hand, tilts to dark TV, fan blur. No bangled hand (the hand is the phone holder). |
| 03 | S5 palm | gen-s5-palm | t1 | bangled left hand, saree pallu, palm up. Hand is mostly static. |
| 03 | S6 remote in palm | gen-s6-remote-palm | t1 | remote placed in bangled palm. Remote is generic with real looking buttons. |
| 03 | S7 shoulder | gen-s7-shoulder | t2 | bangled hand with remote, TV plain. t1 rejected: TV dims mid clip. |
| 03 | S11 set down | gen-s11-setdown | t1 | bangled hand sets remote on sofa arm, TV soft grey. |
| 04 | S1 laptop | gen-s1-laptop | t1 | green laptop screen, push in, notebook clutter. Bright green, chroma keyable. |
| 04 | S3 remote | gen-s3-remote | t2 | thumb on D-pad, TV soft grey. |
| 04 | S7 typing | gen-s7-typing | t1 | top-down typing, lamp. Fingers blur and one hand is slightly odd in places: use under 1.5 s. t2 rejected: extra finger look. |
| 04 | S9 put down | gen-s9-putdown | t2 | hand places remote on cushion, TV near white. t1 rejected: legs and feet in frame. |
| 04 | S10 trackpad | gen-s10-trackpad | t1 | finger on trackpad, green screen edge only. Thumb odd in the last second: trim. |

Gaps and AI tells to watch:
- Not generated (pure TV or phone screen capture, or needs the real app): Sheru S7 to S9, 02 S3, S5, S6 (whole route), 03 S1, S2, S4, S8, S10, S12, 04 S2, S4 to S6, S8 (phone screen).
- Remotes are all invented, none is a real brand; no two clips share a remote, so cut between shots, not within a shot. Text on remote keys is smeared, keep it blurred or small.
- Every clip has audio from the model; mute it (real foley comes from the user and the SFX folder).
- 6 s clips; 03 S5 and 04 S10 barely move: cut at 2 s.
- No faces seen in any kept clip; 04 S3 and 03 S3 should still be re-checked in motion.
