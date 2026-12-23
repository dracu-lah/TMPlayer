# Television lists and semantics

How a list steps on a television, and what it tells accessibility services. The motion rules are in
[motion.md](motion.md).

## Glide: jump first, glide after (`Glide.kt`)

- The row or page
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
