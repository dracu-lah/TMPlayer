# Loading, skeletons and layout tokens

How TMPlayer waits and lines up. Code: `ui/src/shared/kotlin/com/tmplayer/ui/theme/` (`Tokens.kt`,
`Tone.kt`, `Palette.kt`), `ui/.../components/Skeleton.kt` and `SkeletonShapes.kt`. How it moves:
[motion.md](motion.md). Pictures of the skeletons per form factor: `design/ux-system/index.html`.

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
- **Grouped cards:** `Modifier.groupedCard(GroupPlace)`: no divider lines. Rows 2 dp apart, outer
  corners 16, inner 4 (`GroupGap`); a television's lists 4 dp apart with 8 dp inner corners. Card
  `Tone.groupCard`. A 1 dp line only under High contrast (`LocalHighContrast`). No clip on a
  television: paint a focus fill with `groupedCardShape`.
- **Cards on a floating surface:** `Tone.cardOnSheet` in a sheet, `Tone.cardOnDialog` in a dialog, given
  to `groupedCard` as its `color`. In the dark `cardOnDialog` is also `Tone.choiceRest`'s first pick, so a
  resting choice needs another ground there.
- **Groups in a menu or list:** `groupPlaces(numbers, folded)` (`RowGroups.kt`) gives each row its
  `GroupPlace`; `groupedCard` leaves `GroupGap.BetweenGroups` 12 dp (television 16) over a later group. A
  held video menu's numbers are `DetailActions.heldGroup`.
- **Running numbers:** `Tabular` (`theme/Numerals.kt`), merged into the text style, on a clock, speed, size
  or percentage that changes in place or lines up in a column.
- **One of two to six answers:** `ChoiceGroup` (`ChoiceTokens`) on touch and desktop, `TabSwitch`
  on a television. Rest `Tone.choiceRest`, chosen solid `Tone.accent`.
- **Brand colours stay.** Never change `TmSchemes` or the accents the user chose.

## The web's figures

`webapp/src/styles.css` has the same figures as custom properties: the radii (`--r-*`, `--r-poster`),
`--space-1`... `--space-12`, `--gutter-compact/medium/expanded`, `--tv-safe-x/y`, `--icon-*`, and the state
layers `--hover-pct` 8 % and `--press-pct` 10 % (the layers `--hover-layer`, `--press-layer`). A `:hover`
rule sits inside `@media (hover: hover)`, so a tap leaves nothing lit. Logical properties only
(`margin-inline`, `padding-block`, `inset-inline-start`), so right to left mirrors.
