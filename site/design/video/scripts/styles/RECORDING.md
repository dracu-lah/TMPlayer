# Recording guide (for the 4 style videos)

One page for shooting and voicing [01](01-sheru-boss.md), [02](02-tv-remote.md),
[03](03-family-skit.md) and [04](04-founder-reply.md) alone at home on a phone. Hands and voice only:
no faces, yours or your family's, and check TV and laptop reflections before every take.

## Phone settings (video)

- Vertical, 9:16. 4K 30 fps by default; 4K or 1080p 60 fps only for the slow pushes marked 60 in a
  shot list. Turn off auto frame rate, beauty filters and HDR video.
- Lens 1x unless the shot says 0.5x. Wipe the lens first.
- Stabilisation: standard on, not the "super steady" mode (it crops and smears).
- Long press to lock focus and exposure (AE/AF lock); on a TV or laptop screen, drag exposure one
  step darker so the screen doesn't clip.
- Rolling bands on the TV or lamp (50 Hz mains): Pro mode shutter 1/50 at 30 fps, 1/100 at 60 fps.
- Grid lines on. Do Not Disturb on. Free space: about 3 GB per style.
- TV: brightness about 50 %, picture mode Standard, TMPlayer signed in, only the chat with your own
  home videos in view (favourite it so it sits on Home). Never a real title on screen.

## Voice recording (on the phone)

- App: the phone's voice recorder in its highest quality (WAV if offered, else the best m4a). Not a
  video app, not WhatsApp (it compresses).
- Room: the quietest room, fan and AC off, windows shut, phone on airplane mode.
- Blanket fort: sit on the bed and pull a thick blanket over your head and the phone, or speak into an
  open wardrobe full of clothes. It kills the room echo, which matters more than the mic.
- Phone 15 to 20 cm from your mouth, a little to the side (not straight in front: no pops), mic end
  toward you. Same distance for every take.
- Before each take, say the slate: "zero one, L zero three, take two". Wait one second, read the line,
  wait two seconds before stopping.
- 3 takes per line: one as written, one faster, one with more attitude. Smile on the warm lines; for
  the boss voice, sit back, slow down, lower the chin.
- Keep stumbles that sound real; only redo a take that is unclear.
- Family voices (style 03): the same setup for Amma and Achan, reading from your phone. Ask first; their
  voice only, no picture of them.

## File names

- Footage: `<style>_S<shot>_t<take>.mp4`, for example `01-sheru-boss_S01_t2.mp4`. The whole-route takes
  in 02 and 04: `_route_t1`.
- Voice: `<style>_L<line>_t<take>.wav` (or `.m4a`), for example `03-family-skit_L07_t3.wav`. Family
  voices add the speaker: `03-family-skit_L01_amma_t1.wav`.
- Your sound effects: `<style>_sfx_<what>_t<take>.wav`, for example `02-tv-remote_sfx_ok-click_t1.wav`,
  and `<style>_roomtone_<where>.wav`.

## Where the files go

| What | Folder |
| --- | --- |
| Video takes | `site/design/video/public/assets/footage/<style>/` |
| Voice takes and your recorded sounds | `site/design/video/public/audio/vo-user/<style>/` |

`<style>` is `01-sheru-boss`, `02-tv-remote`, `03-family-skit` or `04-founder-reply`. Both folders are
gitignored except their `.gitkeep`, so nothing you drop there gets committed. Copy over USB or any
cloud drive; keep the original files, no re-saving through an editor.

## Checklist per style

### 01 Sheru boss (about 15 min shooting, 4 min sound, 6 voice lines + the dialogue slot)

- [ ] Props: white shirt (sleeve), watch, kasavu mundu or gold-bordered cloth, cushion, aviators,
      pendrive, lamp, two books
- [ ] Footage shots 1 to 8, 3 takes each (60 fps for 1, 2, 4, 5)
- [ ] Sound: room tone 20 s, slams, clicks, pendrive slide, drop and flick, cushion thump, rustle
- [ ] Voice L01 to L06, 3 takes each, boss deep and slow
- [ ] Decide: the dialogue line for S5 (max 3 s) or none; "Part 2 soon" on or off

### 02 TV remote (about 12 min shooting, 3 min sound, 5 voice lines)

- [ ] Chat favourited on TMPlayer's Home; count the real presses from the TV's home screen to playing
- [ ] Footage shots 1 to 4, 3 takes each
- [ ] Sound: room tone 20 s, OK and D-pad clicks, held Right, remote on sofa, sofa creak
- [ ] Voice L01 to L05, recorded after you know the real count (say that number in L03)

### 03 Family skit (about 18 min shooting, 4 min sound, 12 voice lines + laugh)

- [ ] Your own family video in your own chat (wedding, or the housewarming or birthday variant)
- [ ] Props: bangles, a second phone or tablet, saree pallu (optional), remote, ceiling fan on
- [ ] Footage shots 1 to 8, 3 takes each; S8 and S10 soft or angled so no face reads
- [ ] Sound: fan room tone, TV room tone, bangles, remote in palm and on the arm, clicks, held
      Right, phone tap, sofa creak, sigh, optional kitchen
- [ ] Voice: Amma L01, L04, L06, L07, L08, L09, L11; Achan L03, L10, L12; you L02, L05; real laugh L13
- [ ] Decide: who voices Amma and Achan; the dialogue line for S5 or the fallback L06

### 04 Founder reply (about 18 min shooting, 3 min sound, 9 voice lines)

- [ ] Approve the issue pick (#34 by default; #16 or #33 in the script's table)
- [ ] A sideways home video and a second home video in your chat; play on ExoPlayer
- [ ] Laptop: issue #34 open, dark theme, zoom 150 %. Do not post or react on GitHub
- [ ] Footage shots 1 to 7, 3 takes each
- [ ] Sound: desk and sofa room tone, typing, trackpad, phone scroll and tap, remote clicks, remote on sofa
- [ ] Voice L01 to L09, 3 takes each
