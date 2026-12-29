# webapp/

The web player (web.tmplayer.org): SolidJS, pnpm, Vite. iPhone first, then desktop and TV.

- Commands (from `webapp/`): `pnpm check` (types), `pnpm test:unit` (all node tests, seconds),
  `pnpm e2e` (Playwright, without `@slow`), `pnpm e2e:full`. The first run needs `pnpm rules` (JDK 21,
  builds the Kotlin rules from `core/` into `src/rules`).
- Layout: `src/` the page (`screens/`, `player/`, `stream/`, `sync/`, `tg/`, `ui/`, `store.ts` and what
  it re-exports), `tmdb/` the poster proxy worker, `shared/` code both the page and that worker import (never put it under `tmdb/`: every `/tmdb/` URL is a proxy call), `functions/` the Cloudflare Pages routes, `tv/` the
  TV build, `e2e/` Playwright, `libav/` the decoder build.
- Reads from `core/`: `src/rules` (generated), `vite.config.ts` (i18n json), `skipTable.ts` and
  `formatline.ts` and `ownPoster.ts` (the own-picture file rules and the 2:3 cut, mirror `core` `CustomPoster.kt`; the picture stays in this browser and is never synced). Change both sides together.
- The sponsor sheet (`src/ui/Sponsor*.tsx`, `sponsor.ts`, `screens/SponsorCards.tsx`) shares its rule with the apps through
  `src/ui/sponsorRules.ts`, a TypeScript mirror of core `SponsorPrompt.kt` (notches, 7/14/30 day ladder, thresholds, the
  UPI link); `sponsorRules.test.ts` reads the Kotlin file and fails when a number drifts. Change both together. Its state
  is one localStorage record (`tmplayer-support`, the apps' `support_*` key names, device only, kept on sign out, never
  synced). Its words are core's `support.*` catalog keys (`strings.config.ts`); no new key.
- `functions/` and `tmdb/` are bundled by the deploy job from a sparse checkout (`functions`, `tmdb`, `shared`): an import from any
  other folder must be added to that job in `.github/workflows/webapp.yml`.
- The TV build must read on Chromium 68 (webOS 5): no build step lowers a regular expression, a wasm module or a
  file from `public/`. After `vite build --mode tv`, `node tv/oldEngine.mjs dist-tv` (CI runs it). It reads syntax,
  patterns and wasm globals, not missing APIs (those are `src/legacy.ts`).
- index.html's first script runs on every engine, ES5 only: it moves an old Chromium or TV browser from the site build to
  the TV build once, and writes "Still loading" after 20 s on the logo. Its words are `data-` attributes so its CSP hash
  holds. `tv/oldStart.mjs` starts both builds in Chromium 69 (CI) and checks every inline script's hash in `public/_headers`.
- A new e2e test that counts real time is tagged `@slow`. Screenshots go into `design/` only with
  `WRITE_SHOTS=1`.
- Nightly set: `pnpm e2e:nightly` (`E2E_NIGHTLY=1`) adds the `@nightly` tests (the screen sweep, about 10
  minutes) and runs every spec on WebKit; a normal run and the pull request run skip both. The `webkit`
  project's normal list is `WEBKIT_SPECS` in `playwright.config.ts`: add a spec there only when it tests
  Safari's own behaviour (docs/CI.md, "Nightly set"). `webapp.yml` runs the set when started with `nightly=true`
  (`nightly.yml` does).
- Deploy is manual only: see docs/CI.md.
