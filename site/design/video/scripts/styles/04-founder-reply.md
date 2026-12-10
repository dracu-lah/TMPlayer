# Style 04: "Replying to #34" (founder reply to a GitHub issue, English, 30 s, 9:16)

Status: draft for the user's approval (2026-12-10). Plan: `private/plans/VIDEO-STYLES-PLAN-2026-12-10.md`, style 4.
Format: 1080x1920, 30 fps, 900 frames. Text stays between y 250 and y 1520.
Recording how-to: [RECORDING.md](RECORDING.md). Nothing was posted on GitHub for this.

## 0. Issue candidates (user picks; the script below uses the top pick)

Checked with `gh issue list --state all --limit 100` and `gh issue view` on 2026-12-10.

| Rank | Issue | Quote (the requester's words) | Why it works | Watch out |
| --- | --- | --- | --- | --- |
| 1 | **#34 "Lossless video rotation during playback"**, by `oxyroid` (blur), closed 2026-11-26, shipped in 1.29.0 | "Some videos are recorded [...] with incorrect orientation, making them difficult to watch on a TV or projector." and "Allow rotation using the TV remote." | The clearest on-TV demo of all: a sideways phone video turns upright live on the TV with remote presses. Fits "your own home videos" exactly (everyone has a sideways clip). Shipped, positive, answerable in one sentence. | Rotate picture is refused for HDR, the app's own (FFmpeg) decoder and the VLC engine, and not offered while casting: play the clip on ExoPlayer. The requester never replied after it shipped, so the video can't say "they loved it". The full issue says "recorded or uploaded"; the card crops to the quote above. |
| 2 | #16 "Can't see where my current selection is", by `sonhartmann1997` (blur), closed 2026-11-26 | "If I go down from the "Start" button by pressing down on my remote I can not see where my current position is." Then, after 1.29.0: "Yes i can see it now! Thanks" | The only one with the user's own thank-you in the thread, and an honest story: it took three releases (1.28.2, a beta, 1.29.0) to get right. Browser Company style admission. TV focus demo. | The demo is TV Home's banner, which shows posters and titles from your chats: they must be your own videos. Focus rings read less dramatic on a phone-filmed TV. |
| 3 | #33 "Fine-grained in-app volume control for Android TV", by `oxyroid` (blur), closed 2026-11-26, shipped in 1.29.0 | "Even the lowest non-muted volume level can be too loud for nighttime viewing." | Relatable (kids asleep, late night), a whispered VO is a natural hook, 1 % steps from the remote. | Sound is hard to show in a muted feed: the proof is a number going down ("Player volume 12 %"). Same requester as #34. |

## 1. Idea, hook, why it is native

- **Idea:** the maker reads a real request out loud, shows the problem on his own TV with his own
  sideways home video, fixes it with the remote in four presses, says what it can't do, and asks for
  the next issue.
- **Hook (0.0 to 1.5 s):** the issue card fills the screen, the quote's key words highlight as the
  voice reads "Someone on GitHub asked me for this" and a sideways TV picture is already visible
  under the card. A real person's words plus a visibly wrong picture.
- **Why native:** comment-reply (RESEARCH.md 2.2 and 2.3): `03-founder-brand-as-person/UFPVuQlSfvw`
  (Raycast reads a real comment card, then answers), `Xu_MzglgA_U` (The Browser Company: real feedback,
  admits limits) and `tdqK2m5yVjo` (top-down real hand and phone). Hands and voice only, no face.
- **The one claim:** Rotate picture turns a sideways video upright from the remote, without touching
  the file (shipped in 1.29.0).

## 2. Beat table

Cut rate: 10 shots and the end card in 30 s, about 0.37 cuts/s. Refs: Raycast 0.16, The Browser
Company 0.52 cuts/s. Cuts land on sentence ends (jump-cut style) and on remote clicks.

| Time | Shot | Camera sees | VO / dialogue | On-screen text | SFX | Music | Cut / transition |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 0.00 to 2.40 | S1 | The laptop screen at night, filmed on the phone: issue #34 open, push in to the quote; username and avatar blurred. A small inset of S2's sideways TV picture bottom right | L01 at 0.05 | "Reply to issue #34" (small, top). The quote highlights phrase by phrase as it is read | Laptop fan, one trackpad click (user) | none | Hard open |
| 2.40 to 5.00 | S2 | Phone at the TV: a sideways phone video playing lying on its side, the hand with the remote in the lower corner | L02 at 2.30 (J cut, 0.1 s early) | none (the picture says it) | The video's own sound, room tone | none | Cut on "fair" |
| 5.00 to 6.20 | S3 | Macro of the remote: thumb presses Down, then OK on More | L03 at 5.05 | none | D-pad click, OK click (user) | Quiet bed enters at 5.00 | Cut on the OK click |
| 6.20 to 8.00 | S4 | TV close: the More panel, focus moves to "Rotate picture", OK | none | none (the real UI label reads) | Two D-pad clicks, OK click | Bed | Cut on the OK click |
| 8.00 to 11.50 | S5 | TV: Rotate picture's page beside the picture; Down to "A quarter turn clockwise", OK: the picture turns upright live | L04 at 8.10 | "Rotate picture: in More options" | Click, then a soft short whoosh on the turn | Bed lifts at 10.0 | Cut when the picture settles |
| 11.50 to 14.50 | S6 | TV: the home video upright, playing, slow push in | L05 at 11.60 | "Your file stays as it is" | The video's sound up | Bed | Cut on the sentence end |
| 14.50 to 18.50 | S7 | Top-down at the desk: hands on the laptop keyboard, lamp on, typing | L06 at 14.60 | "Not for HDR videos or the VLC engine" | Real keyboard taps (user) | Bed drops to half | Jump cut on the sentence end |
| 18.50 to 22.00 | S8 | Top-down: phone in hand scrolling the same issue to the "Done in 1.29.0" reply and the Closed badge (requester blurred) | L07 at 18.60 | "Shipped in 1.29.0" | Phone scroll, a tap | Bed | Cut on "free time" |
| 22.00 to 25.50 | S9 | Over the shoulder: TV plays another home video, the hand puts the remote down on the sofa | L08 at 22.10 | "Open an issue: github.com/dracu-lah/TMPlayer" | Remote on the sofa, room tone | Bed | Cut on the sentence end |
| 25.50 to 28.00 | S10 | Macro: a finger taps the laptop's trackpad on "New issue" (button only, no page text readable) | L09 at 25.60 | none | Trackpad click | Bed resolves at 27.8 | Fade to the end card over 6 frames |
| 28.00 to 30.00 | E | Shared end card | none | see Look | soft tick | Tail | Ends on the card |

## 3. Lines to read

Voice: the user as himself, calm, a little dry, like a voice note to a friend. Contractions. One
small stumble or restart can stay in. Pauses: `(.)` 0.2 s, `(..)` 0.5 s.

| Id | Delivery | Line |
| --- | --- | --- |
| L01 | Reading, half amused | "Someone on GitHub asked me for this. (.) 'Some videos are recorded with incorrect orientation.'" |
| L02 | Plain, a small laugh at the end | "Yeah. (.) Shot sideways on a phone, stuck sideways on the TV. (..) Fair." |
| L03 | Casual | "So, (.) More options..." |
| L04 | Pleased, not salesy | "Rotate picture. (.) A quarter turn at a time, right from the remote." |
| L05 | Matter of fact | "It only turns what you see. (.) The file stays as it is, and the next video starts upright." |
| L06 | Honest, a bit slower | "It doesn't work on HDR videos or with the VLC engine, (.) and the app tells you that instead of just failing." |
| L07 | Warm | "It shipped in 1.29.0. (..) It's just me building this, in my free time." |
| L08 | Direct, to the viewer | "So if something on your TV bugs you, (.) open an issue. I do read them." |
| L09 | Light, a smile | "Next reply might be yours." |

Say "1.29.0" as "one point twenty-nine". Say TMPlayer "tee em player" if it comes up.

## 4. Phone shot list (about 18 minutes)

Before shooting: a sideways home video of your own (record 20 s of anything with the phone held
sideways and the auto-rotate locked: a fan, a plant, rain, a pet) and send it to your own chat or
private channel, so it is in TMPlayer. Play it on ExoPlayer (the default engine): Rotate picture is
refused on VLC, the FFmpeg decoder and HDR. A second home video for S9. On the laptop, open
`https://github.com/dracu-lah/TMPlayer/issues/34`, dark theme, zoom 150 %. Never post or react on
GitHub for this.

Room at night, lamp on, ceiling light off, TV brightness about 50 %. Phone: 9:16 vertical, 4K 30 fps,
lens 1x, focus and exposure locked per shot (on screens: one step darker). If a screen bands, shutter
1/50. Hands only; check the laptop and TV reflections for your face.

| # | Shot | Framing, lens | Phone | What the screen shows | Takes |
| --- | --- | --- | --- | --- | --- |
| 1 | S1 | Laptop screen, 40 cm, slight angle (not dead on, it reads as filmed); slow push toward the quote | Handheld | Issue #34, the quote in view | 3 |
| 2 | S2, S4, S5, S6 | TV fills the frame, phone at TV height 1 m away, remote hand in the lower corner; one continuous take: sideways video playing, Down, OK on More, to Rotate picture, OK, Down to a quarter turn clockwise, OK, hold 5 s on the upright picture | Handheld | The whole fix | 3 |
| 3 | S3 | Macro of the remote from below the hand, TV soft behind | Propped on the sofa arm | Player row | 3 |
| 4 | S7 | Top-down over the keyboard, both hands typing, lamp in the corner of the frame, 0.5x if needed | Handheld above, or propped on a shelf | Laptop screen out of frame | 3 |
| 5 | S8 | Top-down: your phone in your hand scrolling issue #34 to the "Done in 1.29.0" reply | Recording phone handheld above the other phone | GitHub mobile page | 3 |
| 6 | S9 | Over the shoulder, 0.5x, TV and the hand putting the remote down | Propped on the sofa back | The second home video | 3 |
| 7 | S10 | Macro of a finger on the trackpad, laptop screen edge soft | Propped | "New issue" button only | 3 |

Props: laptop, a second phone (or the same phone, with S8 shot as a screen recording instead), the
remote, a lamp.

## 5. Sound to record (about 3 minutes)

- Room tone: 20 s at the desk (laptop fan on) and 20 s at the sofa (TV paused).
- Keyboard typing (10 s), trackpad click (5), phone scroll and tap (5).
- Remote: OK and D-pad clicks (5 each), remote put down on the sofa (3).

CC0 additions: `whoosh soft short` for the turn. No impacts in this one.

## 6. Look

- **Grade:** night desk: neutral to slightly cool screens, the lamp warm, low contrast with a soft
  highlight roll-off so screens don't clip, grain about 2 %. Calm, no vignette.
- **Type:** Mona Sans (GitHub's own open font, OFL) Medium, sentence case, white with a soft shadow,
  no plate, phrase-level captions at y 1400. The issue quote highlights by turning from 60 % white to
  full white with a thin underline, never a coloured chip. "Reply to issue #34" in Monaspace Neon
  (GitHub's mono, OFL) 28 px, top left at y 280.
- **Blur:** the requester's username and avatar in S1 and S8 get a strong blur (not a black box),
  tracked across the push in.
- **Small logo:** 48 px TMPlayer mark, top right at y 260, 70 % opacity, from 8.00 s.
- **Shared end card (2 s):** ink #0D0E10, TMPlayer logo from `site/design/logos/`, "tmplayer.org"
  in Google Sans Flex, "tmplayer.org/legal" and "Unofficial, not affiliated with Telegram." at caption
  size. 6 frame fade in.
- **Captions:** English burned in; .srt for the rest.

## 7. Music brief

- **Mood:** a quiet, warm bed under a speaking voice: soft electric or nylon guitar, a little tape
  warmth, no piano pads (the clay set's sound), no drums until the lift. Or no music at all, room tone
  only, if the voice holds it.
- **Tempo:** 70 to 85 bpm, or free time.
- **Structure we cut to:** enters at 5.00 s, a small lift at 10.0 s on the turn, drops to half at 14.50 s
  for the honest line, resolves at 27.8 s.
- **Search terms:** YouTube Audio Library genre "Ambient" or "Acoustic", mood "Calm"; Pixabay Music
  `lofi guitar calm`, `soft acoustic minimal`; Uppbeat `warm guitar` + `calm`.
- Licence and URL in CREDITS.md.
