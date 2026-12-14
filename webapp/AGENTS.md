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
- There is no donation or sponsor UI in the web player (LG1c, no donations). `App.tsx` drops the old `tmplayer-support` record. Telegram's sponsored messages (`src/tg/sponsored.ts`, `screens/Sponsored.tsx`) stay: its terms require them.
- `functions/` and `tmdb/` are bundled by the deploy job from a sparse checkout (`functions`, `tmdb`, `shared`): an import from any
  other folder must be added to that job in `.github/workflows/webapp.yml`.
- A new e2e test that counts real time is tagged `@slow`. Screenshots go into `design/` only with
  `WRITE_SHOTS=1`.
- Nightly set: `pnpm e2e:nightly` (`E2E_NIGHTLY=1`) adds the `@nightly` tests (the screen sweep, about 10
  minutes) and runs every spec on WebKit; a normal run and the pull request run skip both. The `webkit`
  project's normal list is `WEBKIT_SPECS` in `playwright.config.ts`: add a spec there only when it tests
  Safari's own behaviour (docs/CI.md, "Nightly set"). `webapp.yml` runs the set when started with `nightly=true`
  (`nightly.yml` does).
- Deploy is manual only: see docs/CI.md.
