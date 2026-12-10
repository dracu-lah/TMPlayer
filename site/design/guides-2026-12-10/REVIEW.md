# Page review after the refresh (2026-12-10)

Every English route checked against STYLE.md, plus Spanish and German samples. Method: `pnpm -C site
build` and `astro preview`; full-page headless Chromium shots at 1440 and 390 wide, light and dark
(system dark, plus one pass through the header toggle's `data-theme="dark"`), looked at; and a
probe page that loads each route in a same-origin iframe at 390 and 1440 and measures horizontal
overflow, the h1 count, heading level skips, `img` without alt, width or height, text contrast on
solid grounds (WCAG AA, gradients and images skipped), heading sizes and weights, elements with a
border and a shadow together, and Poppins left in `main`.

Key: **ok** checked, nothing to fix. A hash is the commit with the fix. Columns: layout 1440,
layout 390, dark, light, type, images, contrast, focus, overflow at 390, sponsor ask.

## Fixes

| Commit | What |
| --- | --- |
| `6ef4da7` | Article pages (formats/*, the four one-app comparisons, the seven new guides): the one-column grid under 1100 px was an `auto` track, so a table's 520 px `min-width` pushed the page to 540 px at 390. Now `minmax(0, 1fr)`; the table scrolls in its own box. The section after a call-to-action card no longer sits on it. |
| `3179e2b` | One ask per page: the download page and the changelog showed the slim card twice (partway and in the closing band); a release page had a star card partway and the large offer. Each now closes with the slim card only. |
| `13b249a`, `b1b06b7` | SponsorOffer lost its release mode (no user left); `home.support_why` joins UNUSED_OK until the next sync. |
| `6bf9870` | Legal, privacy, signing, support, 404: h1 was 80 px (hero size), now the page h1 (57); policy sections lose the outline (filled cards); eyebrow 11.5 to 12 px. |
| `fa7f110` | The policy eyebrow took `.policy-wrap p`'s on-surface-variant: 4.49:1 in dark. Now on-secondary-container. |
| `9537200` | Uppercase labels left from the old design (feature screen captions, the download page's advanced lists) in sentence case; "Other ways" on /install/ from 11 to 14 px; panel and device card h3s from 600 to the scale's 520. |
| `e5df647` | Two plain bands in a row stacked both paddings (about 230 px at 1440); now one gap, home excepted. Language and More menus: tonal surface with the one shadow, no border plus shadow. |
| `4b806d3` | TV guides step 3 (and the download page's TV tab): the sign-in TV sat in an outlined grey box from the old home rule, with its caption as a second column and an orphaned ": scan it". Now the TV on the step, caption under it as one sentence. |
| `8cfdf89` | Chip rows that scroll sideways on a phone (page-head jump links, FAQ topics) clipped the top of the focus ring; 6 px room above, 8 below. |

## Routes

| Route | 1440 | 390 | dark | light | type | img | contrast | focus | overflow | ask |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| / (home) | pending (home hero worker) | | | | | | | | | |
| /features/ | ok | ok | ok | ok | `9537200` | ok | ok | `8cfdf89` | ok | ok |
| /formats/ | ok | ok | ok | ok | ok | ok | ok | `8cfdf89` | ok | ok |
| /formats/mkv/, hevc, subtitles, dolby-dts-sound | `6ef4da7` | ok | ok | ok | ok | ok | ok | ok | `6ef4da7` | ok |
| /formats/audio-tracks/ | `6ef4da7` | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /download/ | `e5df647` | ok | ok | ok | `9537200` | ok | ok | `8cfdf89` | ok | `3179e2b` |
| /install/ | `e5df647` | ok | ok | ok | `9537200` | ok | ok | `8cfdf89` | ok | ok |
| /android/, /android-tv/, /fire-tv/, /desktop/, /web/ | `e5df647` | ok | ok | ok | `9537200` | ok | ok | `8cfdf89` | ok | ok |
| /alternatives/ | `e5df647` | ok | ok | ok | ok | ok | ok | `8cfdf89` | ok | ok |
| /alternatives/telegram-app/, tmp-telegram-media-player, tvgramplayer | `e5df647` | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /alternatives/telegram-web/, telegram-desktop, vlc, stream-bots | `6ef4da7` | ok | ok | ok | ok | ok | ok | ok | `6ef4da7` | ok |
| /about/ | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /faq/ | ok | ok | ok | ok | `9537200` | ok | ok | `8cfdf89` | ok | ok |
| /guides/ | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| 6 TV guides | `e5df647` | ok | ok | ok | `9537200` | ok | ok | ok | ok | ok |
| /guides/telegram-videos-on-android-tv/, fire-tv | `4b806d3` | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| 7 new guides (keep, save, lectures, download speed, not playing, web error, without downloading) | `6ef4da7` | ok | ok | ok | ok | ok | ok | ok | `6ef4da7` | ok |
| /troubleshooting/ | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /troubleshooting/ 7 slugs | `e5df647` | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /changelog/ | ok | ok | ok | ok | ok | ok | ok | ok | ok | `3179e2b` |
| /changelog/1.29.0 | ok | ok | ok | ok | ok | ok | ok | ok | ok | `3179e2b` |
| /legal/, /privacy/, /signing/ | ok | ok | `fa7f110` | ok | `6bf9870` | ok | `fa7f110` | ok | ok | ok (none) |
| /security/ | `e5df647` | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /support/ | ok | ok | `fa7f110` | ok | `6bf9870` | ok | `fa7f110` | ok | ok | ok (the page is the ask) |
| /translate/ | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| /install-warnings/ | `e5df647` | ok | ok | ok | `9537200` | ok | ok | ok | ok | ok |
| /404 | ok | ok | `fa7f110` | ok | `6bf9870` | ok | ok | ok | ok | ok (none) |
| /es/features/, /es/guides/, /de/features/, /de/guides/telegram-videos-on-android-tv/ | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |

Spanish and German: no English in the page text; only the "This page is also in English" bar,
which follows the browser's language. One h1 on every page, no level skips, every `img` has alt,
width and height, no Poppins in `main`.

## Left for later

- Home page: review after the home hero worker lands.
- The changelog list keeps its star card after the second release (site/AGENTS.md allows the
  landscape cards in that list); decide whether the one-ask rule removes it too.
- GiveLCard and SponsorOffer have no user now, nor does `.support-more-solo`; site/AGENTS.md still
  names GiveLCard for the support page and the changelog list. Remove them, the CSS and
  `home.support_why` at the next catalog sync, and update that paragraph.
- Outlines on a tonal fill remain on panels, numbered steps, FAQ items, the download page's Web card
  and the slim card (kept by the 2026-10-20 card audit). STYLE.md prefers tone alone: a design call.
- /features/: the keyboard shortcuts and "Where to next" are two tonal panels in a row.
- /troubleshooting/<slug>/: the other symptoms' cards sit inside "When to send logs" with no heading
  of their own.
- Policy pages have no breadcrumb, unlike every other page.
- Focus was checked in the stylesheet (one global 3 px primary ring, nothing removes it except the
  sheet title that takes focus by script) and for clipping, not by tabbing through each page.
- Overflow was measured in Chromium; body's `overflow-x: hidden` can hide a regression from a
  scroll check, so the probe measures the document width. A real iPhone pass is still worth one look.
