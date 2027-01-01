# Motion

The one copy of how TMPlayer moves, on every device. It should feel **quick and smooth**: short, soft,
no bounce. People notice where they are going, not the animation. Working examples:
`design/motion-system-2026-12-24/index.html`. Skeletons, loading order and layout tokens are in
[layout.md](layout.md), television lists and semantics in [tv-lists.md](tv-lists.md), the site's motion in
`site/design/guides-2026-12-10/STYLE.md`, and why things became as they are in
[motion-history.md](motion-history.md).

## Rules

1. **Answer on the press down, act on the first frame.** Nothing waits for an animation: no key, click or
   touch is ignored, queued or delayed while something moves. What is leaving takes no input any more.
2. **Every move has a reason:** it shows what was hit, where a thing came from, or where it went. A move
   seen all day (a list step, a typed key) is the shortest or none.
3. **One curve, four lengths.** `Settle`: a spring that never overshoots. Quick 100, Short 160, Medium 220,
   Long 300 ms. Nothing is longer.
4. **Size picks the length:** a small thing Short, a part of the screen Medium, a whole page Long. Leaving
   takes the next shorter one.
5. **Deeper grows, beside slides.** What opens grows out of what was pressed and goes back into it (a
   title page on a touch screen is the exception: a sheet, up from the bottom and back down). Things
   next to each other (tabs, seasons) pass sideways, in reading order, mirrored right to left.
6. **It leaves the way it came,** the same path backwards.
7. **One thing leads.** The picture or the window moves; words, dimming and colour follow from the same
   value or simply fade. Never two large moves at once.
8. **It can turn round halfway.** Always start from where the thing is now, never from its start or end. No
   keyframes on what can be opened and closed again.
9. **Under a finger there is no animation:** one to one, from where it was touched. Past the end it gives
   way less and less. On letting go it keeps the finger's speed; where the throw is heading decides, not
   where the finger left.
10. **Draw and layer only:** place, scale, clip, alpha, colour. No layout, no blur, no frames at rest.
    Never a dropped video frame for an animation.
    A small part that steps while the screen rests (the page pill) keeps its redraw to itself: on Android
    10 and later `Modifier.boundedRedraw()`, or the whole window is drawn again; on Android 9 and before
    a ready-made layer that slides inside a window, so a step records nothing.
11. **Focus is final on the first frame,** in sight and at its place. The move only catches up.
12. **Never the only sign.** What motion says, a resting picture, a word or a state says too.

A number that runs does not push its neighbours about: equal width digits (`Tabular`), not an animation.

Not ours today, on purpose: bounce (also after a throw; the next section says what will change), tilt and
parallax on focus, blurring in or out, a ring on focus.

## Where we are going: Expressive springs

**Not built yet.** Everything else on this page, the figures too, is what the code does today, and new work
follows it until a step is built and this page is changed with it.

The user chose Google's Material 3 Expressive motion as the direction (2026-12-31). In plain words: a small
thing that changes place, size or corners may swing a little past its new place and settle back, so it feels
alive. Colour and fading never swing. It comes one small move at a time, each judged on a phone before the next.

- Official figures (damping, stiffness): place and shape 0.6 and 800 for small things, 0.8 and 380 for most,
  0.8 and 200 for whole screens; colour 1 with 3800, 1600 and 800
  ([how it works](https://m3.material.io/styles/motion/overview/how-it-works),
  [figures for the web](https://m3.material.io/styles/motion/overview/specs)).
- What stays: the first frame answers, a move can turn round halfway, draw and layer only, Subtle, Off and
  weak televisions as below, no swing on television focus, on the video, on whole pages or on running text.
- The steps, their order and how to try each: `private/plans/expressive-motion-2026-12-31.md` (on the
  owner's machine, not in the repository).

## Full, Subtle, Off

The setting is "Animations and effects" (`Effects`); `rememberMotion()` is the only question asked.

| Level | Meaning |
| --- | --- |
| **Full** | The table below. Default on every device. |
| **Subtle** | Like the systems' own reduced motion: nothing slides, grows, sinks or zooms; it fades. Small things fade in Quick, large ones in Short, since a big picture that flips in 100 ms is a flash. A focused tile has its size at once and its light fades. The television's tab fill still glides, in 160 ms. A finger still moves things one to one; let go, they settle in Quick. Shimmer stands still. Home's carousel turns by a fade. |
| **Off** | The new picture, at once. Spinners and progress stay. |

**A really weak television** (Android, `FastMode.still`, `Motion.still`, 2026-12-29: "it should run super
fast without the animations") is at most Subtle and fades, growth and glides are at once too: low RAM or
under 1.5 GB, measured slow, or Fast mode On by hand. Spinners and progress run. Fast mode Off, or
"Animations and effects" at Full by hand, keeps the motion. Focus is marked by ring, fill and ink; Home's
channel and folder tiles draw a ring in place of growing.

The system's own switch (Android's animator scale at 0, "remove animations", reduce motion on a computer,
in a browser or on an iPhone) wins as Off. Every level ends on the same picture.

## Roles

Milliseconds. "TV" is the television; travel there is at most 48 dp, so a Short move is enough and saves
frames.

| Role | For | In | Out | TV in / out | What it does at Full |
| --- | --- | --- | --- | --- | --- |
| `Press` | anything pressed | 100 | 160 | same | sinks: tile 0.97, button 0.98, round icon 0.92 |
| `Focus` | remote or keyboard lands; the mouse rests | 100 | 100 | same | tile 1.04, folder and channel tile 1.08, mouse 1.03; its light fades |
| `Highlight` | tab fill, bar pill, chip pill, knob, page dot | 220 | 220 | front edge 100, back edge 220 | travels to the new place; a knob or dot is Short |
| `Small` | menu, tip, toast, chip, icon swap, a hover's buttons | 160 | 100 | same | grows from 0.9 at its owner's edge, and fades; an icon swaps in place from 0.6 |
| `Part` | sheet, panel, dialog, player controls | 220 | 160 | 160 / 160 | comes from its edge; a dialog from 0.96 in the middle; controls 10 dp and a fade (TV: fade) |
| `Beside` | tab to tab, season to season, carousel page | 220 | 220 | 160 / 160 | phone: whole width with the bar; elsewhere 24 dp and a fade; TV 48 dp; a carousel page is Long |
| `Deeper` | card to page and back | 300 | 220 | 160 / 160 | a window opens from the pressed card's bounds; words follow at half way. Phone and tablet title pages: a sheet from the bottom |
| `Room` | a row or line joins, leaves, moves | 220 | 160 | 160 / 100 | the others move up; it fades. TV: whole lines only, never cards |
| `Step` | a television list or row steps | none | none | 160 | the jump is done first, the layer glides after (`Glide`) |
| `LetGo` | after a finger | 220 | 220 | none | the spring, starting at the finger's speed |
| `Fade` | colour, ink, light; and everything at Subtle | 100 | 100 | same | wider than half the screen: 160 |

### The list the code and the tests read

`MotionRolesTest` (jvm) and `motionTokens.test.ts` (web) read this block and compare it with `Motion.kt` and
`webapp/src/styles.css`. Change it here first. The player's Views (`ViewMotion.kt`) read `Motion`.

```json motion-roles
{
  "curve": [0.24, 0.18, 0.16, 0.95],
  "lengths": { "quick": 100, "short": 160, "medium": 220, "long": 300 },
  "stiffness": { "quick": 4409, "short": 1722, "medium": 911, "long": 490 },
  "roles": {
    "press": [100, 160, 100, 160], "focus": [100, 100, 100, 100], "highlight": [220, 220, 220, 220],
    "small": [160, 100, 160, 100], "part": [220, 160, 160, 160], "beside": [220, 220, 160, 160],
    "deeper": [300, 220, 160, 160], "room": [220, 160, 160, 100], "step": [0, 0, 160, 160],
    "let-go": [220, 220, 0, 0], "fade": [100, 100, 100, 100], "fade-large": [160, 160, 160, 160]
  },
  "scales": { "press-tile": 0.97, "press-button": 0.98, "press-icon": 0.92, "focus": 1.04, "focus-tile": 1.08, "hover": 1.03, "small": 0.9, "dialog": 0.96, "swap": 0.6 }
}
```

### The same thing in three places

| | Moves that can be caught or thrown | Everything else |
| --- | --- | --- |
| **Compose** | `spring(dampingRatio = 1f, stiffness = k)`, `k = (6640 / ms)²`; animate a share from 0 to 1 (threshold 0.002), so the end does not trail for a hundredth of a pixel | `tween(ms, easing = Motion.Settle)`; always this on a television, so the frames are counted |
| **Player's Views** | an `Animatable` on `AndroidUiDispatcher.Main` with the spring above, started with the tracker's speed; no new library | `view.moveTo(role, ...)`: `ViewPropertyAnimator`, `PathInterpolator(.24f, .18f, .16f, .95f)`, from the view's present place |
| **CSS** | `letGo()` in `ui/motion.ts`: the spring as sampled frames through `element.animate` | `transition: transform var(--part-in) var(--settle)`; leaving names `--part-out` |

CSS names are `--<role>-in`, `--<role>-out`, `--settle`, all in `styles.css`: the television, Subtle and
reduced motion set the same names. A transition, never `@keyframes`, on what opens and closes. `cubic-bezier(.24, .18, .16, .95)` is the
spring within 2 per cent, so all three match, and old television browsers know it.

A `@keyframes` with a `calc()` or `var()` in `scale`, `translate` or `rotate` names both ends: Chrome 130 and 131
(Samsung Tizen 10 TVs) hang on a one ended `scale`, and an element may never be animated with a single frame (#80).

**A title page on a phone or tablet** (user, 2026-12-25) is not a window: it rises its whole height from
the bottom on `PageEnter`, words 50 ms behind, and leaves downwards on `PageExit` (200 ms). No card is
used. Subtle fades, Off is at once.

**Deeper, how.** The pressed part leaves its bounds in the window with `Origin` on the press down. The page is
laid out whole once and clipped to a rounded rectangle that runs from those bounds to the full page; alpha
is `share / 0.35`, the words' alpha `(share - 0.55) / 0.35`, the dimming behind `0.5 * share`: all from one value.
Back reads the card's present bounds. No card (a link, a notice, a scrolled list): it only fades. A
finger pulling the page down moves it one to one, then lets go into the card or back.

**The television is weaker.** A role that misses the bar there becomes `Fade` for weak televisions
(`Motion.cheap(role)`, true on `Motion.lowEnd`), strong ones keep it. The bar, on the 1 GB Mi TV, three runs: middle p95 at or under
45 ms and at most one frame over 50 ms inside the move.

## Parts

Use the part; a screen writes no motion of its own.

| Part | Role |
| --- | --- |
| `PressButton`, `PressTonalButton`, `PressOutlinedButton`, `PressIconButton`, `TmButton`, `Modifier.pressScale`, `tvPressScale`, `rememberPressSink`, `View.pressSinks`; web `:active` | `Press` |
| `rememberFocusScale`, `FocusStyle`; web `.focused`; mouse on a card | `Focus` |
| `TabHighlight`, phone bar and rail, desktop bar, `GlideMark` (`ChipSlider`, season tabs), `PillSwitch`, `TmSwitch`, `CarouselDots` | `Highlight` |
| `ChoiceGroup`: the chosen cell's corners round in place (`Highlight`), its colour in `Fade`; nothing travels across the gaps. Below Full the corners are there at once | `Highlight`, `Fade` |
| `Modifier.groupedCard`: a pressed or hovered row's corners, drawn only, none on a television | `Highlight` |
| `TvMenu`, `ChoicePopover`, `Tips`, `ToastCard`, `SwapIcon`, `StarIcon`, `SelectableIcon`, player chips, web menus and toasts | `Small` |
| `FloatingWindow`, `TvAccountSheet`, dialogs, `PlayerMorePanel`, `PlayerEpisodes`, `PlayerSheets`, `PlayerControls`, desktop `PlayerOverlay`, web `.pc-panel` and sheets | `Part` |
| `SectionPager` in `PhoneBrowse`, `Modifier.arrive`, season change, `CarouselTurn` | `Beside` |
| `SlideUpPage`, desktop `DetailPane` and `ModalPage`, web `pageEnter.ts` | `Deeper` |
| `joinMotion`, `Reveal`, `NavGroupHeading`, `animateItem` | `Room` |
| `StepList`, `glideJumps`, `Glide` | `Step` |
| sheet and page drags, `pushAway` (player side panels), player swipes, mini player | follow, then `LetGo` |
| `Modifier.wrongShake`, web `shake()`: a wrong PIN, code or password, once. `holdable` and `RowEnd`: held OK fills a bar, an arrow past a row's end pushes 6 dp. All Full only, drawn only, no key changes | own (`Motion.Loops`) |
| `fadingFill`, `FadeOver`, `Crossfade` of art, scrims, tint, `fromSkeleton` | `Fade` |

A leaving window (`FloatingWindow`, the television's account sheet) is faded by Android itself
(`app/src/main/res/anim/tm_window_out.xml`), so focus is back on the first frame; a weak television cuts.

Never a bare Material `Switch`, `Checkbox`, `RadioButton`, `FilterChip`, `Button` or `IconButton`.
Material's own `ModalBottomSheet` keeps its spring (0.9, 700): it cannot be told apart from `Part`.

**Home's carousel** turns by itself every `Motion.HeroAdvanceMs` (7 s, first 12 s). It stands still at Off, under
a finger, pointer or focus, under something else, with a screen reader, on pause (web), and on a television
after 60 s without a key; never within 3 s of a key. It is a `Beside` move on a phone, a large `Fade` elsewhere,
in Medium; the tint goes with the picture, the words after it.
On a weak device (`Motion.lowEnd`, the Android app) it never turns by itself and draws no glass; keys, swipes
and dots still turn it.

**Vibration** (phones only, Android's own setting wins, one helper): a held press starts selecting (a menu on the carousel and headings), a swipe reaches
its point, hold for speed starts, a slider meets its end. On the same frame as the picture, never alone.

**Excepted by name** (they show time or work, not a change): spinners, shimmer, progress and buffer bars,
hold rings, the carousel's filling dot, a refresh glyph, the player loader's slow drift (Full only), drawn
empty-state art, the found ring. They are linear or have their own length in `Motion.Loops`.
- The start mark's slider (SL-1): the fill (160 ms) and the fade (from 120, for 160); on the web also 0 to 0.15 in 700 ms before the app runs; `StartFill.kt`, `startLoader.ts`.
- Android 12+ splash (SM-1): `drawable-v31/splash_icon_motion.xml`, run by the system, still for the fade in, over at 480 ms: play grows, slider runs to the logo's place. `icon_preferred` (13+) shows it from any launcher; the system may keep an animated icon's splash up to 500 ms on a faster start. No exit listener, no hold. Still on TV, Android 11 and older, and (`SplashMotion`, from the next start) at Reduce animations. Page: `design/splash-motion-2026-12-25/`. On a device start it from the launcher icon (`adb shell am start` may show no icon); record it and compare cold start with the build before.

## A new or changed move

1. Name its role. If none fits, it probably should not move.
2. Look at it at a tenth of the speed, and turn it round at 30 and 70 per cent: no jump, no lost press.
3. Look at Subtle and Off, right to left, and the television.
4. Guards: `MotionRolesTest`, `motionTokens.test.ts` (names and values are this page's), `MotionGuardTest`
   (no `tween(`, `spring(`, `setDuration(`, `Interpolator`, `cubic-bezier`, `ms` or bare Material motion outside the
   system in Kotlin, XML and CSS; today's offenders are counted by file in
   `ui/src/jvmTest/resources/motion-todo/`, one list per task, and only shrink), `PressRecipeGuardTest`, `PressButtonGuardTest`.

Until every screen has moved over (tasks M2 to M9), the older names in `Motion.kt` and `styles.css`
(`Fast`, `Normal`, `Slow`, `Standard`, the springs, `--dur-*`, `--ease-*`) still drive what has not.
