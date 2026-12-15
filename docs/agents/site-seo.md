# Site rules: seo

Moved out of `site/AGENTS.md` unchanged. Read it before: adding or changing a page, head tags, strings, sitemap, releases, caching, crawler files, site screenshots and social cards, the home stats.

## SEO

- **URLs end in a slash.** `vercel.json` sets `trailingSlash` and `cleanUrls`, and Astro builds
  with `trailingSlash: 'always'`. Canonicals, `og:url`, sitemap `<loc>`s and internal links all use
  the slash form; a canonical that points at a redirect is ignored by Google. The one exception is
  a URL whose last segment has a dot: Vercel answers `/changelog/1.26.0/` with a 308 to
  `/changelog/1.26.0`, so release pages are named without the slash everywhere (`releaseUrl()` in
  `src/lib/releases.ts`).
- **Every page's head** comes from `src/layouts/Base.astro`. A page passes it a unique `title`
  (under about 60 characters, no "X - TMPlayer" where X already says TMPlayer) and a `description`
  of roughly 120 to 160 characters, plus its page id or path, and puts JSON-LD with at least a
  `BreadcrumbList` in the `head` slot. `src/pages/support/index.astro` is the smallest complete
  example. The 404 page alone is `noindex` with no canonical (`notFound`).
- **One `<h1>` per page**; every `<img>` has `alt`, `width`, `height`, and below the fold
  `loading="lazy" decoding="async"`. Page images go through `Shot`, never a bare `<img>` (see
  caching below).
- **Strings.** Text a reader sees comes from `i18n/en.json` by key, and the other catalogs are
  translated with the same keys and placeholders before a push. English-only pages (legal,
  privacy, security, signing, support, changelog) keep literal English. JSON-LD text is keyed by a
  hash of its English (`src/i18n/ld.ts`), so changing that English renames its `ld.*` key in every
  catalog.
- **Sitemap.** `src/pages/sitemap.xml.ts` writes it from `src/data/lastmod.json`: a new indexable
  page gets an entry, and a changed page's `lastmod` moves to the day of the change (never today by
  default). IndexNow pings the pages whose `lastmod` moved, so move it with the content.
- **Releases.** The release job runs `scripts/release-data.py`, which writes
  `src/data/releases.json` (the changelog, the RSS feed, one page per release, the sitemap's
  release entries). Never hand-edit it; rerun the script. Release notes are the tag message, so a
  good tag message is the SEO text for that release. `public/latest.json` is the installed apps'
  update feed: only the release job writes it.
- **Caching** lives in `vercel.json`. Fonts and `/_astro/` are immutable. Screenshots keep their
  names when retaken, so `Shot.astro` writes each as `<file>?v=<content hash>`
  (`src/lib/asset-version.ts`), cached for a year; the plain URL keeps the one day cache. A new
  top-level asset type gets its own entry.
- **Files for crawlers.** `public/llms.txt` is a hand-written summary for AI assistants: update it
  when a page is added, renamed or its claims change. The home page's `Organization` JSON-LD
  carries the official profiles (`sameAs`). `public/.well-known/security.txt` expires on the date
  in it: renew it before then. `public/<key>.txt` is the IndexNow key: never delete it. The
  Markdown twins and `/llms-full.txt` are generated (`integrations/markdown-twins.mjs`): never
  write one by hand. `robots.txt` names the AI crawlers only to allow them, training ones included
  (user, 2026-10-15).
- **The download page** keeps its `preconnect` hints to the download mirror (below), GitHub's API
  and github.com.

## Screenshots on the site

`site/public/screenshots/` is referenced from the pages under `src/pages/`, the sitemap's image
entries in `src/data/lastmod.json` and `public/site.webmanifest` (with `"type": "image/webp"`).
Renaming one means changing all three (`grep -rn` the old name under `site/src`). After adding or
retaking one, run `python3 scripts/site-shot-variants.py <name>` for the phone sized copies
(`--check` lists missing ones). Only demo-content screenshots, never a real account; light and
dark shots stay paired.

Cards made for posting elsewhere (Telegram, LinkedIn, X) live in `site/public/social/` and stay
PNG, as `og.png` does, because the networks' crawlers cannot be relied on to decode WebP. Each is
drawn by `python3 scripts/build-social-card.py --downloads <count>`, which writes the page
(`scripts/social-card-*.html`) and renders it with headless Chromium at 1200x630, so a card can be
redrawn when the figures move. A card stays in the site's language: Poppins, the site's blue, one
radius family, the real platform marks from `site/src/icons`, and the site's own screenshots.
The site itself moved to Google Sans Flex and the app's colours on 2026-12-10
(design/guides-2026-12-10/STYLE.md); the cards keep Poppins until they are redrawn.

A shot that points at one thing is cropped and zoomed, and its arrows, circles and underlines are
drawn by `scripts/annotate-shot.py` from a spec in `scripts/annotations/` (user, 2026-10-14). No
words go into an image: labels stay HTML with catalog keys. The `/features/` tour keeps its
numbered HTML markers matched by a numbered list.

## Home page pill and stats

The "New in X" pill above the headline links the latest release page; the stats row shows
downloads, platforms and languages (user, 2026-10-20). `src/lib/stats.ts` works them out at build
time, so they are final in the first paint; app.js only counts them up in view. Downloads are the
app files downloaded from GitHub and from the download mirror (below) across releases, so they
are "downloads", never users or installs. The build logs `[tm-stats]` with its source (GitHub,
else `releases.json`) and the mirror's own count.

The figure also follows the downloads between builds (user, 2026-11-13): after load, app.js asks
the mirror's `/total` (GitHub's count plus the mirror's hits, cached 15 minutes at the edge) and
raises the figure to it, never lowers it, and keeps the build's figure when the call fails. The
daily `site-rebuild` workflow stays as the fallback for the HTML itself.
