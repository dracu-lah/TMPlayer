# Site rules: infra

Moved out of `site/AGENTS.md` unchanged. Read it before: vercel.json CSP, the inline script hashes, the download mirror worker, performance (layout shift, Lighthouse).

## Content Security Policy (report only)

`vercel.json` sends `Content-Security-Policy-Report-Only` on every route (2026-12-07): scripts
from the site itself plus the two inline scripts by hash (Base.astro's head script, the download
page's tab chooser), styles from the site and inline (`'unsafe-inline'`, styles only), fetches to
GitHub's API and the download mirror, the Buy Me a Coffee frame. It blocks nothing yet; a violation
shows in the browser console. Editing either inline script changes its hash: after
`pnpm -C site build`, `python3 scripts/site-csp-hashes.py` prints the hashes and `--check` fails
when vercel.json lacks one. A new third-party fetch, frame or image host goes into the policy too.
Enforce it (rename the header) only after a release cycle with no reports.

## Download mirror

Every binary download (`app.js`, `scripts/write-latest-json.py`'s `latest.json`, the `/apk`
redirect `scripts/point-apk-redirect.py` writes) goes through `workers/download-mirror`, a
Cloudflare Worker that caches TMPlayer's own GitHub release assets at the edge: a slow route to
GitHub's asset CDN used to make every download slow, this doesn't. A file's first request still
reaches github.com, so `download_count` there still sees it; every request after is served from
cache, which GitHub never sees, so the worker counts those itself and answers them at `/stats`,
which `stats.ts` adds to GitHub's count. It only ever proxies TMPlayer's own release assets (its
path has to match the worker's own pattern): never make it a general-purpose GitHub proxy.
Deploys manually, same as the web player: Actions, "Download mirror", Run workflow.
Always pass `--config` with the worker's own file (`workers/download-mirror/wrangler.toml`), so the
folder it runs from never picks the worker. The stray root `wrangler.jsonc` (worker `layer`) that
once won here was removed on 2026-12-16.

## Performance

Measure with Lighthouse as [README.md](README.md#performance) says. What must stay true:

- No layout shift: anything above the fold is drawn at build time, never filled in by app.js once
  GitHub answers; the font weights used there are preloaded (`Base.astro`: 400, 500, 600).
- app.js never reads layout (`getBoundingClientRect`, `innerHeight`, `scrollY`) while the page is
  built: use an IntersectionObserver, or read after the first paint.
- A screenshot's srcset just covers the drawn width times the screen's ratio; widths in
  `src/data/shot-widths.json`, `sizes` in `src/components/shot-sizes.ts`.
- The stylesheet stays one shared, render blocking, immutable file, and the Obtainium badge PNG
  stays as it is (both decided 2026-10-18).
