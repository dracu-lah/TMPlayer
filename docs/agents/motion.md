# Motion, skeletons and layout tokens

The single copy of the rules for how TMPlayer moves, waits and lines up (UX polish run, 2026-12-06).
Code: `ui/src/shared/kotlin/com/tmplayer/ui/theme/` (`Motion.kt`, `MotionModifiers.kt`, `Tokens.kt`,
`Tone.kt`, `Palette.kt`), `ui/.../components/Skeleton.kt` and `SkeletonShapes.kt`; the web app has the
same figures as CSS custom properties at the top of `webapp/src/styles.css`. Pictures of the skeletons
per form factor: `design/ux-system/index.html`.

## Motion

- **Subtle and short.** Three durations: `Motion.Fast` 100 ms (a press, a focus), `Motion.Normal`
  200 ms (an item entering, a panel), `Motion.Slow` 300 ms (a page, a hero). Nothing is longer:
  `Motion.standard()` and `Motion.duration()` hold every tween to `Motion.MaxMs` (300).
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
  any of these is true: the viewer's Reduce motion (`Motion.reduced`), the system's animations off
  (`rememberReducedMotion()`: Android's animator duration scale or accessibility switch, GNOME,
  macOS, Windows), a low-end device (`Motion.lowEnd`, set from `LowEndProbe` in `App`). When false:
  no shimmer sweep, no scale, no slide, fades land at once. A garbage animator scale (negative, NaN,
  infinite) reads as off (`Motion.scaleAllowsMotion`).
- **Television.** Minimal: focus scale and ring, page fades only when allowed, a still shimmer always
  (`Motion.television`). No hover or touch-only motion.

## Modifiers (`MotionModifiers.kt`)

| Modifier | What | Where |
| --- | --- | --- |
| `pressFeedback(interactionSource, shape, overlay)` | scale `Motion.PressScale` 0.97 over 100 ms and a tonal layer (`Tone.pressOverlay`, 10 %) | phone, tablet, desktop; no-op on a TV. Pass `overlay = false` where the clickable already draws a ripple |
| `rememberEnterOnce(key)` + `enterFade(once, index)` | fade in and rise 8 dp over 200 ms, staggered 25 ms per item, only the first 5 stagger | only on a screen's first composition (the `EnterOnce` closes after 300 ms); never on scroll, paging or return; remembered across rotation |
| `focusScale(focused, shape, ring, fill)` | grows to the device's `focusScale` (TV `FocusStyle.TvScale` 1.04, desktop 1.05) over 100 ms with the existing ring (`focusRingColor()` / `focusDrawn`) | TV and keyboard focus; the scale stays 1 when motion is not allowed, the ring stays |

All three read their animated value in the layer or draw phase, so a frame of motion composes
nothing (HX76).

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
(`margin-inline`, `padding-block`, `inset-inline-start`) so RTL mirrors. The site (tmplayer.org) keeps its
own rule: no hover or press motion there. The native toast fades (`ToastLayout`, 160 / 120 ms) still
differ from the web's 150 / 100 ms: change them together when the native side is touched.
