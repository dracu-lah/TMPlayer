# Motion, skeletons and layout tokens

The single copy of the rules for how TMPlayer moves, waits and lines up (UX polish run, 2026-12-06).
Code: `ui/src/shared/kotlin/com/tmplayer/ui/theme/` (`Motion.kt`, `Tokens.kt`,
`Tone.kt`, `Palette.kt`), `ui/.../components/Skeleton.kt` and `SkeletonShapes.kt`; the web app has the
same figures as CSS custom properties at the top of `webapp/src/styles.css`. Pictures of the skeletons
per form factor: `design/ux-system/index.html`.

## Motion

- **Subtle and short.** Three durations: `Motion.Fast` 100 ms (a press, a focus), `Motion.Normal`
  200 ms (an item entering, a panel), `Motion.Slow` 300 ms (a page, a hero). Nothing is longer:
  `Motion.standard()` and `Motion.duration()` hold every tween to `Motion.MaxMs` (300). The one
  exception is the carousel's tint, `Motion.HeroTintMs` (400): a colour wash that moves nothing.
- **Curves.** `Motion.Standard` (Material's standard easing) for most things, `Motion.Decelerate` for
  arriving, `Motion.Accelerate` for leaving. Springs are Material 3's standard motion scheme, no
  bounce: in a composition `Motion.spatial()` / `Motion.effects()` (snap when motion is off),
  outside one `Motion.Springs`.
- **MotionScheme per platform.** On Android (material3 1.4.0, held for minSdk 23) `MotionScheme` and
  `MaterialTheme.motionScheme` are internal to Kotlin (the compiler refuses them); on desktop and
  iPhone (Compose Multiplatform material3 1.13, Jetpack 1.5) they are public. So shared code never
  reads the scheme: `Motion.Springs` writes the standard figures out (spatial damping 0.9, stiffness
  1400 / 700 / 300; effects damping 1, stiffness 3800 / 1600 / 800), and `MotionRulesTest` (jvm) holds
  them equal to the desktop's `MaterialTheme.motionScheme`. Revisit when Android moves to material3
  1.5 (needs minSdk 24). We do not use `MaterialExpressiveTheme` or the expressive scheme.
- **One switch: may it move?** `rememberMotionAllowed()` (pure form `Motion.allowed`) is false when
  any of these is true: "Animations and effects" at Off (`Motion.reduced`), the system's animations off
  (`rememberReducedMotion()`: Android's animator duration scale or accessibility switch, GNOME,
  macOS, Windows). A weak GPU (`Motion.lowEnd`, set from `LowEndProbe` in `App`) does not turn motion
  off: it only drops heavy effects (blur, large zooms, second downloads). When false:
  no shimmer sweep, no scale, no slide, fades land at once. A garbage animator scale (negative, NaN,
  infinite) reads as off (`Motion.scaleAllowsMotion`).
- **One setting.** "Animations and effects" (`Effects`, `Motion.level`): Full (the default on every
  device, weak ones too), Subtle, Off. `Motion.heavy` is the one answer for the costly effects (the
  slide between tabs, the picture fade-in, the moving shimmer): on at Full, on at Subtle except on a
  `Motion.lowEnd` device, never at Off. Glass (`Frost.allowed`) is Full only, never on a television.
  The hero turns by itself unless Off. A weak device at Full gets one card on Home offering Subtle
  (`EffectsNotice`). The system's animations off wins. Focus, scrolling, page and menu motion never
  read `heavy`.
  On the web Subtle is `html[data-motion="subtle"]`: no scaling on hover, focus or press, no card
  parallax, no smooth scroll, no shimmer, fades of `--dur-fast`; the hero still turns (a cross-fade).
  The web draws no blur.
- **Input first.** Motion starts on the input frame: open first, fill later.
- **Pages and the hero** (springs hold no overshoot, every one snaps where motion is not allowed):

| Token | Figure | Used for |
| --- | --- | --- |
| `Motion.PageEnter` | `Springs.slowSpatial`: most of the travel by 200 ms, at rest by 450 ms | a page rising into place |
| `Motion.PageExit` | `Motion.Normal` on `Motion.Accelerate` | a page leaving, faster than it came |
| `Motion.HeroTurn` | `Springs.slowSpatial` | the carousel's page change, auto and after a fling |
| `Motion.Parallax` | 0.4 | the art layer against the page; the words move 1:1 |
| `Motion.ArtLeadMs` | 50 | the words trail the art on a page's entry |
| `Motion.PillSlide` | `Springs.fastSpatial` | the carousel's dot pill |
| `Motion.HeroAdvanceMs` | 7 s (first advance 12 s) | the one dwell on phone, television, desktop and web |

  Continue watching cards: the picture glides inside the still frame as the card scrolls, sideways in
  its row and up or down with the page (`ParallaxArt`, `ui/.../components/CardParallax.kt`; web
  `ui/cardParallax.ts`). The picture is enlarged by `Motion.Parallax` x 0.3 (1.12) and slides at most
  the room that leaves; off where motion is not allowed and on a television.

  The Home hero turns by itself every `Motion.HeroAdvanceMs` on every device, weak ones included (those cut, without a
  slide). It stops for Reduce motion or system animations off, the pause button (web), focus or touch on it, something
  over it, one page, TalkBack, and on a television after 60 s without a key. On a television focus on Play does not stop
  it, focus on Details does, and no page turns within 3 s of a key or while OK is down.
  The marks are dots with the page up a long pill that fills over the dwell (`CarouselDots`; a television's are larger,
  with no border or rim); the fill holds while paused and is whole where motion is off. Its fill is its own layer, moved a pixel a step, at
  most every 33 ms (80 ms on a `Motion.lowEnd` device).
  **A turn** (`CarouselTurn.kt`, shared; figures `HeroTurnMotion.of`):

  | Level | Picture | Words | Tint |
  | --- | --- | --- | --- |
  | Full | cross-fade `Motion.Normal` | TV: after the picture's fade; else 50 ms behind. Fade in `Motion.Normal` | TV: with the fade, same draw; else glides `Motion.HeroTintMs` |
  | Subtle | fade `Motion.Fast` | with it | with the fade |
  | Off, system animations off | plain change | plain change | plain change |

  The television cross-fades the picture and brings the words after it, composed once the fade is over. Phone and tablet keep the
  sliding pager at Full (the finger moves it) and cut with a short fade at Subtle and on a weak
  device; the desktop cross-fades its one picture. The tint is the picture's mean colour, read off
  the main thread from the small decoded picture and kept for it (`rememberHeroTint`), mixed into
  the page's colour no further than the words allow (`heroGround`, 4.5:1), one flat gradient, no blur.
  The next page's picture is decoded ahead (`PrepareHeroPicture`), from 1 s after the turn so the
  fetch and decode miss the animation, and a turn waits for the page it goes to. A page whose picture
  has not come within `HERO_PICTURE_WAIT_MS` (5 s) is passed over and tried again after
  `HERO_RETRY_MS` (30 s). A covered (18+) page counts as ready and gives no tint. At Off the colour is
  read on the spot, so picture and tint are final on the first frame.
  **Android 9 and before:** a `graphicsLayer` is a View there, and recording one again costs a second
  frame. So the pill's fill is a whole pill slid inside a pill-shaped window: a step changes one
  layer's place and records nothing. Do the same for anything that steps while the screen is at rest.

  The phone Home carousel loops continuously in both directions via virtual page cycles on `Motion.HeroTurn`.
  Web: `--parallax`, `--page-enter`, `--page-exit`, `--hero-turn` (a tween standing in for the spring) and `HERO_ADVANCE_MS`.
- **Television.** Minimal: focus scale and ring, page fades only when allowed, a flat colour pulse for
  placeholders (1.2 s, no gradient; `Motion.television`). Loaders use `IndeterminateSpinner`: on Android the
  platform ProgressBar, animated on the RenderThread, so it keeps turning when the main thread stalls. No hover or touch-only motion.
- **Glide (television): jump first, glide after** (`ui/.../components/Glide.kt`). The row or page
  takes its final place in one step; the layer holding it is put back by the distance moved and that
  translation runs to 0 on `Motion.Standard`, read in `graphicsLayer` only: nothing is composed,
  measured or laid out, and no frames at rest.
  - `val glide = rememberGlide(gate)`, `Modifier.glide(glide, horizontal)`, and after the jump, in the
    key's handler: `glide.step(distancePx, maxPx, Glide.RowMs or PageMs, ageMs, held)`. The distance is
    positive towards the end in reading order; `glide` mirrors it for right to left.
  - One glide per layer. A new press adds its distance, held to one card (`Glide.RowMax` 138 dp;
    `Glide.PageMax` 48 dp down a page). A held key glides on every other step at most and rests within
    160 ms of the release. A long frame goes on from the time left.
  - `GlideGate`, one per screen visit (`GlideVisit`: a tab, a page; else the outermost `StepList`):
    two frames over 50 ms end a glide, three such glides running make every later step a cut.
  - Reduce motion and the system's animations off make every step a cut. It is not a heavy effect:
    `Motion.heavy` never decides it.
  - Never wired by hand: `Modifier.glideJumps(horizontal)` (`GlideScroll.kt`) goes on the scrolling
    component, hears each jump through nested scroll, and is nothing unless the device is a television
    at Full with the system's animations on. A slow glide is noted in the performance log
    (`glide cut on slow frames`, then `glide off for this visit`), so it is never off unseen.

## Television: a list steps in one frame (`StepList.kt`)

A `BringIntoViewSpec`'s `snap()` is dropped by `LazyColumn`, `LazyRow` and the lazy grids: they wrap
the spec for sticky headers and pass on the distance alone (foundation 1.12,
`LazyLayoutBringIntoViewSpec`), so the list sprang, laid out on every frame. Every lazy list a
television shows stands in `StepList(state) { ... }` (`StepList { state -> }`, `StepGrid` where it has
no state of its own), inside `EdgeStep` or its screen's rule: it takes the step itself with `scrollBy`
and leaves the list's own scroll nothing to do. A list with a sticky header says its height
(`stuck = { state.stuckSize(key) }`), or it springs again. A plain scrolling `Column` or `Row` needs none.

## Television: no semantics for services that cannot read the screen (`ScreenRead.kt`)

To Compose any enabled accessibility service means "on": after every key it walks the whole screen on
the UI thread, even for a key mapper or a launcher's key service (13 to 38 ms a walk on a 1 GB Mi TV,
2026-12-23). On a television `Modifier.hideUnreadContent` (on `MainActivity`'s root) clears the
content's semantics only while every enabled service is known to be unable to read it (`readsScreen`):
no touch exploration, no "retrieve window content" or touch exploration capability, no spoken,
braille, audible or haptic feedback. Any doubt keeps the content: no list, an error, or a service
named in the system's setting that the manager does not list yet. It is asked again on the
accessibility and touch exploration listeners, the enabled services setting, resume and window focus,
and nothing is composed again. Phones, tablets, dialogs and the player are untouched. A debug or
preview build keeps the tree for `uiautomator dump` with `--ez semantics true`.

**The end of Home** (`calmVertical` in `HomePane.kt`): a line under the last row (the favourites hint,
the keep my place card, Edit Home) moves nothing while it is in sight whole, else by as little as
shows it, never past the bar. Down where the list's last line is whole in sight is consumed: under it
is only the room that lets the last row come up to the bar. A step under 1 px is no step (`StepList`).

## Television recipes (AN-1b, 2026-12-23)

One each, in `Motion.kt`, `GlideScroll.kt` and `TabHighlight.kt`. Full: all. Subtle: short fades and
the focus growth, no slides. Off, or the system's animations off: nothing. Focus is final on the
first frame, no key is consumed, draw and layer phase only, no frames at rest.

| Move | Recipe | Full | Subtle | Where |
| --- | --- | --- | --- | --- |
| Focus growth 1.04 | `rememberFocusScale`, `Motion.focus`: 120 ms in, 80 out | grows | grows | cards, grid tiles, chips, See all, Choose chats, detail discs |
| Home channel or folder tile | grows `Motion.TileGrow` 1.08 on `Motion.focus`; a folder's ground turns lighter at once, at every level | grows | grows | Home's Channels and Folders rows |
| OK press | `rememberPressSink` to `Motion.PressScale` 0.97 and back | sinks | no sink: the focus fill and ring stay | every pressable ("Press and entrance") |
| Row step | `StepList`, `glideJumps(true)`, `overhang(rememberGlideRoom())`, the same room added to padding and `EdgeStep`: 160 ms, one card at most | slides | cut | Home rows, season chips, More like this, Cast |
| Page or list step | `glideJumps(false)`: 180 ms, 48 dp at most, clipped to the list | slides | cut | Home, Chats, grids, Search, Downloads, Settings, series, Choose chats |
| Shelf line joins, leaves, moves | `joinMotion()` on the line: fade 120 in, 80 out, place 160 ms. Never on cards: a layer each, at rest too | fades and moves | fades | Home shelf lines |
| Tab change | `arrive(tab, dx = 48 dp)`: 180 ms from the tab's side, mirrored right to left | slides and fades | fades | the browser's pages, Downloads (also on the way in from its own screen) |
| Tab fill | `TabHighlight`: the edge ahead reaches the new tab in 100 ms, the one behind settles at 230 ms (90 and 180 at Subtle); fades in and out over 120 ms entering and leaving the tabs | travels | travels, quicker | the top bar |
| Page opens | `SlideUpPage` rises 24 dp; `arrive(page, dy = 24 dp)` in Settings, 180 ms | rises and fades | fades | detail, series, Settings pages |
| Menu, dialog | `FloatingWindow`: `arrive(dy = 16 dp)`, 140 ms; out is a cut | rises and fades | fades | every floating window |
| Account sheet | slides from the end | slides | fades | television top bar |

## Controls: press, state change, toggle (AN-1a, 2026-12-23)

The pattern taken from Material 3, tvOS and Google TV: the press answers on the input frame, a control
gives way a little and comes back with no bounce, and a change of state is a short fade or a short
travel, never both a wait and a flourish. The looks stay ours.

What a control may do is one answer, `rememberMotion()` (pure: `Motion.shown(level, systemStill)`):
the setting, or Off where the system's animations are off, which wins. **Full** moves (press, slide,
draw), **Subtle** only fades (100 ms), **Off** snaps. All three settle on the same picture. Fades are
`Motion.fade(shown)`: 100 ms on `Motion.Standard`. Draw or layer phase, no frames at rest, layout
never moves, a click acts at once.

| Part | Component | Full | Subtle |
| --- | --- | --- | --- |
| Button press | `PressButton`, `PressTonalButton`, `PressOutlinedButton` (`TmButton` on touch); TV `TmButton` | sinks to `Motion.ButtonPressScale` 0.98 (100 ms down, `Motion.release()` back) | no sink (the ripple or focus fill stays) |
| Round icon press | `PressIconButton`, round detail actions (`pressScale`) | `Motion.IconPressScale` 0.92 | no sink |
| Button busy face | `TmButton` | the two faces cross-fade | same |
| Fill between states | `Modifier.fadingFill` (detail actions, TV chips, pills, header actions) | fades | same |
| Icon swap (Play and Resume, Watch later, Watched) | `SwapIcon` | cross-fade with `Motion.IconSwapScale` 0.6 | cross-fade |
| Favourite star | `StarIcon` | small pop on `release()`, ink fades | ink fades |
| Chosen glyph | `SelectableIcon` | fill rises, a dip with no bounce | fill fades in |
| Switch | `TmSwitch` (`Toggles.kt`) | Material's thumb slides, track colour fades | the old cross-fades to the new |
| TV settings switch | `PillSwitch` | knob slides on `Motion.ThumbSlide`, colours fade | knob fades in at its new end, colours fade |
| Tick, radio | `TmCheckbox`, `TmTriStateCheckbox`, `TmRadioButton` | Material's tick draws in, dot grows | cross-fade |
| Chip | `TmFilterChip` | chosen fill fades, press sinks; the phone's sliding pill moves on `Motion.PillSlide` | fill fades, pill fades in place |

Never a bare Material `Switch`, `Checkbox`, `RadioButton` or `FilterChip`: `PressButtonGuardTest` fails
(every screen is moved over). Filmstrips: `design/motion-2026-12-23/`
(`WRITE_SHOTS=1`, `ToggleMotionTest`). The web's figures are the same (below, "Web controls").

## Phone, tablet and desktop (AN-2, 2026-12-23)

The same rules: Full moves, Subtle only fades, Off and the system's switch do nothing, a click acts at
once, layout never moves, no frames at rest, nothing moves on first show or when a row is recycled.

| Move | Recipe | Full | Subtle | Where |
| --- | --- | --- | --- | --- |
| Grey tiles give way | `fromSkeleton()` under a state box (`LocalFromSkeleton`) | fades | fades | chat lists and grids, once; never one that was there at once, never on a TV |
| A whole Home row joins, leaves, moves | `joinMotion(few = true)` on the line | fades and moves | fades | Home; cards jump into place: a layer each, at rest too |
| Bar or rail highlight | `Motion.barSlide` | glides, no bounce | at once | phone bar and rail, desktop bar |
| Progress bar | `rememberEvenProgress` | moves evenly | same | Downloads |
| Tab change | phone: `AnimatedContent` slide; desktop: `arrive`, no travel | slides (phone) | fades | |
| Page opens and back | phone: Settings pushes, a chat fades; desktop: a chat rises 12 dp; panels scale from 0.97 | travels | fades | predictive Back unchanged |
| Notices | `arrive(dy = 12 dp, first = true)` | rises and fades | fades | desktop corner cards |

Menus, sheets and dialogs keep the platform's own short entrance. A desktop has no sideways slides.
Filmstrips: `design/motion-2026-12-23/phone` and `desktop` (`WRITE_SHOTS=1`, `AppMotionTest`).

## Press and entrance (`ui/.../components/Micro.kt`, `PressButtons.kt`)

One system, no second copy (MI5, 2026-12-08: the three unused helpers `pressFeedback`, `enterFade` and
the `focusScale` modifier were deleted; the television's focus scale is the `focusScale` property of
`FocusStyle`).

| What | Feel | Where |
| --- | --- | --- |
| `Modifier.pressScale(interactions, depth)` | sinks to `depth` over `Motion.Fast` 100 ms, comes back on `Micro.release()` (critically damped, no bounce); the ripple stays; Full only | pills, chips, cards `Micro.PillPressScale` 0.98, round icon buttons `Micro.PressScale` 0.92 on a phone, tablet and desktop. A television: everything sinks to `Motion.PressScale` 0.97 of its focused size. A press and release in one frame plays in full; a held OK comes back after 600 ms. Nothing at Subtle or Off |
| `Modifier.tvPressScale(interactions)` | the same on a television only | list rows and switches rows: a finger or pointer has the ripple |
| `rememberPressSink(interactions, depth)` | the factor alone, to multiply into a tile's own focus grow (one layer) | tiles, the television's bar, See all |
| `View.pressSinks()` (`app/.../player/PressSink.kt`) | the same for the player's Views | player buttons, Up next, the error sheet |
| `PressRecipeGuardTest` | fails on a clickable without one of these; `// no-press:` says why not | app, shared screens, desktop |
| `PressButton`, `PressTonalButton`, `PressOutlinedButton`, `PressIconButton` | Material's own button with `pressScale` on its interaction source; same parameters as Material's | every native button: `TmButton`, `TmSecondaryButton`, the desktop's dialogs, rows and icon buttons. Use these, never a bare Material `Button`, `OutlinedButton`, `FilledTonalButton` or `IconButton` |
| `Modifier.riseIn(index, enabled)` | a block fades in and rises 12 dp over 200 ms, 40 ms per index (most 6) | a page's blocks on first composition; nothing with less motion or on a TV |
| `Modifier.jumpTarget(target)` (`JumpTarget.kt`) | the row a Settings search or an "Also in" link landed on wears a 2 dp accent ring for 1.5 s (`FoundRing`), the last 200 ms fading; with Reduce motion it stays full and goes at once. The web's `.set-found` | phone, tablet, desktop; none on a TV, whose focus ring already marks the row |

Only a graphics layer scales, so a button's layout and every screenshot of it stay as Material draws them.
The web press is below ("Web controls").

## Loading: cache first, skeleton second, words third

1. Show the last session's content at once (UX2's Home snapshot); refresh quietly.
2. Only with nothing cached: a skeleton the exact size of the real content (below), shimmer sweep
   `SHIMMER_SWEEP_MS` 1.6 s, still when motion is not allowed or on a TV.
3. After 3 s (`SkeletonTimeouts.STILL_LOADING_AFTER_MS`, `rememberSkeletonStalled(key)`): swap the
   skeleton for `StillLoadingLine(onRetry)` ("Still loading" and Retry). Never an endless shimmer.

Skeleton shapes (`SkeletonShapes.kt`), all on one `rememberShimmer()` per screen:
`CardSkeleton(shimmer, width, poster, caption)` with `CardCaption.Touch | Tv | Desktop | None` and the
real card's width (`CardSize.poster/wide/continueWidth(touch, cover)`, the desktop's fitted width);
`DetailRowSkeleton()` (the `DetailListRow` frame, raised shimmer); `ChipSkeleton` (32 dp);
`TextLineSkeleton(shimmer, style, lines)` (measured by an invisible line of the same style, so font
scale and metrics match); `HeroSkeleton` (fills the real hero's box). `SkeletonShapesTest` holds each to
the real thing's size at phone, TV (every cover size) and desktop, fonts 1, 1.3 and 2.

## Layout tokens (`Tokens.kt`, `Palette.kt`, `Tone.kt`)

- **Shapes:** `Corner` 4 / 8 / 12 / 16 / 28 dp (no sixth radius); `TmShape.Small`... `TmShape.Poster`
  (12 dp, the same as Medium).
- **Spacing:** `Space.X1`... `Space.X12`, a 4 dp grid.
- **Gutters:** `Gutter.of(width, tv)`: compact (under 600 dp) 16, medium (600 to 839) 24, expanded
  (840 and up) 32; television 48 by 27 dp (`Gutter.TvHorizontal`, `TvVertical`, 5 % overscan). Left
  and right are always equal.
- **Icons:** `IconSize.Small` 16, `Medium` 20, `Standard` 24, `Large` 32 (TV), `Hero` 48.
- **Tonal surfaces:** `Tone.surfaceLowest < surface < surfaceMid < surfaceHigh < surfaceHighest`, all
  from the Material scheme, so light, dark, pure black and Material You (wallpaper colours on
  Android 12+, the brand `TmSchemes` below that or when the viewer prefers it) all work. Lift with a
  tone or a border, not a shadow. State layers: `Tone.pressOverlay` (10 %), `Tone.hoverOverlay` (8 %).
- **Brand colours stay.** Never change `TmSchemes` or the accents the user chose.

## Web (`webapp/src/styles.css`)

Motion is Material 3's tokens (2026-12-08, MI7): `--dur-fast` / `--dur-150` / `--dur-normal` / `--dur-250` /
`--dur-slow` (100 / 150 / 200 / 250 / 300 ms), `--ease-standard` (also `--ease`), `--ease-decelerate`
(arriving, M3 standard-decelerate), `--ease-accelerate` (leaving), the `--ease-emphasized-*` pair for a
big move, `--focus-scale`, `--sweep`, the state layers `--hover-pct` 8 % and `--press-pct` 10 % (and the
layers `--hover-layer`, `--press-layer`), the radii (`--r-*`, `--r-poster`), `--space-1`...
`--space-12`, `--gutter-compact/medium/expanded`, `--tv-safe-x/y`, `--icon-*`. A transition or
animation names its duration from these (or a literal on the same scale) and its curve from `--ease*`:
never a keyword (`ease`, `ease-out`), never an overshoot. Looping spinners and sweeps stay `linear`.
`motionTokens.test.ts` fails on a keyword easing or an off-scale duration. Under
`prefers-reduced-motion: reduce` (unless Settings says Full) or `html[data-motion="reduce"]` the
durations become 0 and `.skeleton` stops sweeping. The bar highlight slides 300 ms on the standard
curve. The home carousel has no arrow buttons on any form (HX65). Logical properties only
(`margin-inline`, `padding-block`, `inset-inline-start`) so RTL mirrors. The site (tmplayer.org) has its own layer
(below). The native toast fades (`ToastLayout.EnterMs` / `ExitMs`, 150 / 100 ms) match the web's
`--dur-150` / `--dur-fast`: one set of durations, change them together.

### Web controls (AN-2, 2026-12-23)

One recipe per part, the block at the end of `styles.css`; a screen adds nothing of its own. `--travel` (1 at Full, 0 at
Subtle, Off and under the system's reduced motion, which wins) turns every slide, rise and sink into a plain fade; the
duration tokens are 0 at Off. Only transform, `scale`, `translate`, opacity and colours move.

| Part | Full | Subtle |
| --- | --- | --- |
| Pills, chips, tiles / round icon buttons | press `--sink` 0.98 / `--sink-icon` 0.92, fills fade (no sink on a TV) | fills fade |
| Switch, tick, radio | thumb slides by `transform`, the tick and the dot grow in | they fade |
| Icon swap, a page opening | `arrive()` (`ui/motion.ts`, `ui/pageEnter.ts`): fade with a small scale or slide; never on first paint | fade |
| Dialogs, sheets | `@starting-style` and `allow-discrete`: rise or slide up, leave faster; a closing one takes no click. Without `allow-discrete` they close at once. What a closing one shows stays until the fade ends (`linger()`, `ui/linger.ts`). The lock cover and profile picker never fade | fade |
| Menus, in-page sheets | `menu-rise` | fade |

A `:hover` rule sits inside `@media (hover: hover)`, so a tap leaves nothing lit. Filmstrip:
`design/motion-2026-12-23/web.png` (`WRITE_SHOTS=1`, `webapp/e2e/motion.spec.ts`).

## Site (`site/src/styles/styles.css`, 2026-12-10)

The site follows Material 3 Expressive as m3.material.io itself does (study and values:
`site/design/guides-2026-12-10/STYLE.md`). Tokens at the top of the stylesheet: `--dur-50` to
`--dur-700`, `--ease-standard`, `--ease-decel` (emphasized decelerate, arriving), `--ease-accel`
(emphasized accelerate, leaving), `--ease-emphasized` (the two-part path as `linear()`), and the
Expressive springs as `linear()` curves with their settle times: `--spring-fast` (damping 0.6,
stiffness 800, 450 ms) for a press, `--spring-default` (0.8, 380, 600 ms) for cards and shared
elements, `--spring-effects` (1.0, 1600, 250 ms) for colour and opacity. `springs.py` beside the
study writes them. Rules:

- Transform and opacity only on anything that runs while scrolling or idling; a press may morph a
  border radius (the pill's corners pull in to 12 px and spring back). Nothing scales on press.
- Hover lifts a card 3 px with a state layer (6 per cent on-surface), mouse only; the picture in it
  stays put.
- Scroll reveals use `animation-timeline: view()` where supported, app.js's IntersectionObserver
  elsewhere; nothing starts from opacity 0 above the fold, so the first paint is the page.
- No idle or time-based motion on pictures or devices (user, 2026-12-10): no float, bob, settle,
  slide-in or entrance on an image. A clay picture, the home hero's devices and the privacy screen
  move only with the scroll (`sfx-rise`, `sfx-depth` on a view timeline; app.js writes `--sfx-p`
  once a frame where view timelines are missing), a few pixels each, and run back when the reader
  scrolls back; a still page is a still picture.
- One sliding highlight per group of items (`data-glide`, app.js "Glide"): a full pill state layer
  that follows the pointer and keyboard focus on `--spring-default`; it jumps under reduced motion.
  Menus open by scaling from their button with a fade and close faster on the accelerate curve.
- Page to page: cross-document View Transitions; a hub card's picture and the page's head picture
  share a `view-transition-name` (`components/article/art.ts`).
- `prefers-reduced-motion: reduce`: no transforms, no loops, no view transitions; the global block
  collapses every duration.

## The motion roles (MS-1)

### The list the code and the tests read

`MotionRolesTest` (jvm) and `motionTokens.test.ts` (web) read this block and compare it with `Motion.kt` and
`webapp/src/styles.css`. Change it here first.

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
