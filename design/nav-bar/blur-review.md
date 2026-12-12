# Blur review (2026-12-12)

One shared piece draws every blur: `ui/.../components/Frosted.kt` (`rememberBackdrop`, `BackdropSource`,
`Modifier.frosted`), with its tokens in `ui/.../theme/Surfaces.kt` (`Frost.Blur` 20 dp, `Frost.FILL_ALPHA` 0.86).
It is on only where `Frost.allowed`: the Settings switch (Appearance, "Frosted bar", on by default), Android 12+
(RenderEffect), not low-end (`Motion.lowEnd`), not a television (`Motion.television`). Everywhere else the
surface is its plain fill, opaque, exactly as before.

How it costs: the page under the glass is recorded into a GraphicsLayer as it draws (a display list, no extra
raster), and each glass surface redraws that layer through a blur RenderEffect clipped to its own shape. The GPU
blurs only the surface's area. A surface inside the recorded page cannot use it (it would draw itself into itself);
`BackdropSource` hides the backdrop from its own content.

## Ranked: where a slight blur fits (where, why, cost)

| # | Where | Why | Cost | Desktop / web | Status |
|---|---|---|---|---|---|
| 1 | Phone floating bar (TouchNav `BarPill`) | Telegram's look; the page passes under it all the time | Low: one layer record per frame, one blur of about 330 x 56 dp | Desktop's NavBar is a side bar beside the page, nothing passes under it: no. Web: CSS `backdrop-filter` would be the equivalent, not done | Done |
| 2 | The page's own buttons pill over the bar (TouchNav `ActionsPill`, Downloads' select button) | On the same backdrop as the bar; one look for both | Near zero: the same recorded layer | n/a | Done |
| 3 | Offline card over the bar (`OfflineBannerView`) | Floats over the page in the bar's slot | Near zero: the same recorded layer, only while offline | Desktop draws the same view with no backdrop: plain fill, unchanged | Done |
| 4 | Chat page's floating chrome: Back, the title pill, the Favourite/Search/Sort bar (`FloatingChrome`, `MediaGridScreen`) | The grid scrolls under all three, as Home does under the bar | Low: a second recorded layer for the chat page, three small blurs | FloatingChrome is shared: the desktop and the detail page have no backdrop, so plain fill, unchanged | Done |
| 5 | Video page's round Back and Cast buttons (`FloatingChrome` round buttons) | Art and rows scroll under them | Low, but the page needs its own `BackdropSource` round its scroll | Same shared buttons | Next |
| 6 | Chats page pinned title and chips (`PhoneBrowse`, `BrowseScreen` LIST_FADE) | Telegram blurs its top header as the list goes under | Medium: the header is laid out above the list, not over it; the list would have to run under it first | Desktop: no | Not done (a layout change) |
| 7 | Toasts (`ToastCard`) | Float over everything | Medium: drawn in a host above the pages, needs a root-level source; their tinted wash already sets them apart | Desktop toasts: same component | Not done |
| 8 | Menus and popovers (`Floating.kt` dropdowns, the account menu) | Telegram's menus are blurred | High: each is a window of its own (Popup), which cannot see the app's recorded layer; it would need Android's window blur (whole window) | Desktop: Compose popups, same limit | Not done |
| 9 | Bottom sheets' scrim | A blurred dim rather than a flat one | High: a sheet is a window; a blur behind it costs a full-screen blur every frame of its slide | n/a | Not done |
| 10 | Player controls | Over a playing video | Not possible this way: the video is a SurfaceView, not part of the recorded layer | n/a | Not done |

## Light theme follow-ups (beyond the bar's surfaces, not changed now)

Measured on Nekogram light (2026-12-12): page `#FFFFFF`, bar `#FFFFFF` at about 90 per cent over a blur,
selected tab `#E2EDF4` (the accent at about 12 per cent), labels `#1A1D21`, a soft shadow of 2 to 3 dp, no hairline.

1. Page background: ours is `#F6FAFD` (light `background` and `surface`), Nekogram's pure white. A white page
   would leave the white floating chrome to its shadow alone, as Nekogram does. It moves every light screen, so
   it wants its own pass with a screenshot of each page.
2. Done (separate commit): in daylight floating surfaces carry no hairline (`floatingBorder`), and every
   floating shadow is one soft token, `Floating.Shadow` 3 dp (was 4 to 8 dp). Settings' grouped cards keep
   their faint `outlineVariant` hairline: on the `#F6FAFD` page their `#F0F4F8` fill alone would not read.
3. Chips and cards: Nekogram's folder chips and its info card are white with a soft shadow on the white page;
   ours are tonal fills (`surfaceContainerLow`, `High`) with outlines. A white card with a shadow follows from 1.
4. "Selected" tints: chips ("All chats") use `secondaryContainer`, a stronger blue; the bar's highlight is now
   the accent at 11 per cent. One tint for selected across chips and the bar would read as one system.
