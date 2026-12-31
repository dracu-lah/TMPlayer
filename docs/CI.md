# CI and deploys: what runs when, and what publishes

For humans first, agents second. Last checked 2026-11-27. If you change a workflow's trigger or what
it publishes, change this file in the same commit.

## Naming rule

`<surface>-<verb>.yml`. `check` means it tests and builds and publishes nothing. `release` or
`deploy` means it publishes. Files that only support others are named after what they do.

## Pinned actions

Every third-party action is pinned by its full commit SHA, with the tag it came from in a comment
(`actions/checkout@<sha> # v7.0.1`), so a moved or hijacked tag cannot change what runs next to the
release secrets (2026-12-07). `.github/dependabot.yml` opens a weekly grouped pull request that moves
the SHA and the comment together; local `./.github/actions/*` stay as they are. Each workflow sets
`permissions:` itself, at least `contents: read`. A new `uses:` is pinned the same way: resolve the
tag with `gh api repos/OWNER/REPO/git/ref/tags/TAG` (an annotated tag points at a tag object;
follow its `object.sha` to the commit).

## At a glance

| Workflow file | Runs when | What it does | Publishes or deploys | Run by hand |
| --- | --- | --- | --- | --- |
| `android-check.yml` | pull request touching the build, manual, nightly | Unit tests of core, ui, app; debug APKs; the preview build assembled as a release is, with its method size and profile checks (`:app:assemblePreview`, no keys) | Nothing (14 day artifacts) | `gh workflow run android-check.yml` |
| `desktop-check.yml` | pull request touching the build, manual, nightly | Packages the desktop app on Linux and Windows, self-tests it and plays the playback matrix (`testmedia/`) in the real player (macOS: packaging and self-test only, manual and nightly) | Nothing (14 day artifacts) | `gh workflow run desktop-check.yml` |
| `webapp.yml` | pull request touching `webapp/**` or `core/**`, manual | Build, then e2e in chromium, webkit (the Safari behaviour specs only), webkit-iphone; with `nightly=true` also the Nightly set (see below) | **Cloudflare Pages, only on a manual run with `deploy` = preview or production** | `gh workflow run webapp.yml -f deploy=none` (add `-f nightly=true` for the nightly set) |
| `apple-ci.yml` | pull request touching iOS paths, manual, nightly | Kotlin compile for iOS (Linux); Xcode build and Swift tests only when the variable `APPLE_MAC_CI` is `true` | Nothing | `gh workflow run apple-ci.yml` |
| `release.yml` | **a tag `v*`** | Builds Android, desktop (3 OS), TV; then the publish job | **GitHub release, update feed and changelog commit to main, AUR, IndexNow, Telegram post, winget** | Push a tag (user only, see docs/RELEASING.md) |
| `apple-release.yml` | **a tag `apple-v*`**, manual (dry run by default) | Builds the IPA | **GitHub release, AltStore `source.json` (push or PR), Telegram post** | `gh workflow run apple-release.yml` (dry run) |
| `style.yml` | push to main, pull request, manual | No em or en dashes; no class name shared by two modules (`scripts/check-class-names.py`); site checks. Seconds | Nothing | `gh workflow run style.yml` |
| `download-mirror.yml` | pull request touching `workers/download-mirror/**` (dry run), manual | Validates the Worker; manual run deploys it | **Cloudflare Worker, manual only** | `gh workflow run download-mirror.yml` |
| `announce.yml` | manual | Posts a message to the Telegram channel | **Telegram** | `gh workflow run announce.yml -f text=...` |
| `test-build.yml` | manual | macOS DMG with secrets (release environment gate) | Artifact only | `gh workflow run test-build.yml -f version=...` |
| `nightly.yml` | cron 02:17 UTC | If `main` moved since the last green Android check, dispatches android-check, desktop-check, apple-ci and webapp (with `nightly=true`) | Nothing (it never deploys) | `gh workflow run nightly.yml` |
| `site-rebuild.yml` | **cron 05:17 UTC every day**, manual | POSTs the Vercel deploy hook | **tmplayer.org rebuild** (ends green if the secret is missing) | `gh workflow run site-rebuild.yml` |
| `indexnow.yml` | **push to main touching `site/**`** | Waits up to 20 min for Vercel's commit status, then pings Bing | **IndexNow ping** | none |

## OMDb proxy secrets (Cloudflare Pages, not GitHub)

The app builds hold no OMDb key. `webapp/tmdb` serves `/tmdb/omdb/:imdbId` and needs, on the Pages
project `tmplayer-webapp` (Settings, Production and Preview): the secret `OMDB_API_KEY` and the D1
binding `RESOLVE_DB` (the same database as `/tmdb/resolve`; scores live in its `omdb_cache` table, created on first use). No KV: its free tier allows 1,000 writes a day. Set in the dashboard; the production web deploy
carries them. Without the binding the route falls back to the edge cache alone.

## Things that happen without anyone clicking

These are easy to miss because they are not in a file called "deploy":

- **Vercel's own git integration** deploys tmplayer.org on every push to `main`. It lives in the
  Vercel dashboard, not in this repo. `site-rebuild.yml` also rebuilds the site every day.
- **`indexnow.yml`** pings search engines after a push to main that touches `site/**`.
- **`release.yml`'s publish job** commits the update feed and changelog to `main` and posts to
  Telegram, AUR and winget the moment a `v*` tag is pushed.
- **`nightly.yml`** starts four other workflows when `main` has new commits. It publishes nothing.
- **The pre-push hook** (`.githooks/pre-push`, via `core.hooksPath`) runs `scripts/ci-local.sh` on
  the maintainer's machine before any push (2026-12-09: kept short). It runs the groups for what changed:
  a push of test files only runs those test classes; the web group is the type check, the node tests and a
  smoke set of four e2e specs (about 3 minutes, not the 25 of the whole suite); Kotlin for iOS is compiled
  (about 5 minutes, no linking) when a change could break it. `scripts/ci-local.sh --all` (or `--full`)
  runs everything, WebKit included.
  While working, `scripts/ci-local.sh --fast` (about 3 minutes: dash check, Kotlin compiles, web type
  check and node tests) catches the broken build early; a fast pass is not recorded, so the hook still
  runs the full gate. `SKIP_LOCAL_CI=1 git push` skips it; use that only for changes that cannot affect a build, such as
  a workflow-only edit.

Nothing deploys the web player on a push: `webapp.yml` deploys only when started by hand with
`deploy=preview` or `deploy=production`.

## Deploying the web player

1. Push `main` (the pre-push gate must pass or be skipped on purpose). Do not chain the deploy
   after the push in one command: a failed push must stop the deploy.
2. `gh workflow run webapp.yml -f deploy=production` (or `preview`).
3. The run is Build, e2e x3, then Deploy to Cloudflare Pages. The Deploy job checks out only
   `webapp/functions`, `webapp/tmdb` and `webapp/shared` (sparse), because wrangler bundles the poster
   proxy from them. Code both the page and the proxy import (`plain.ts`, `animeGuide.ts`) lives in
   `webapp/shared`, never under `tmdb/`: the dev server and the e2e mocks treat every `/tmdb/` URL as a poster call. A file the proxy imports from anywhere else needs adding there.
4. After it: open https://web.tmplayer.org and the `/tmdb/...` proxy answers JSON, not the page.

## Reading a red run

```sh
gh run list --limit 20
gh run view <id> --json jobs --jq '.jobs[]|select(.conclusion=="failure")|.name'
gh run view <id> --log-failed | sed 's/\x1b\[[0-9;]*m//g' | grep -E 'FAILED|Error|✘|exit code'
```

Kotlin lines starting `w:` are warnings, not the cause.

## Known causes of red, and what was done (2026-11)

| Symptom | Cause | State |
| --- | --- | --- |
| Web deploy: `Could not resolve ../src/...` | The proxy imported from `webapp/src`, which the sparse checkout lacks | Keep the proxy's imports inside `webapp/tmdb` or `webapp/shared` |
| Web e2e: 300+ failures, `ERR_CONNECTION_REFUSED` | The Vite dev server died mid-run: it served the icon package's index (6,000 icons, one 21 MB module) and Node aborted (V8 "Lazy deopt after a fast API call") | `vite.config.ts` rewrites each icon import to the one file it needs (`hugeiconsPerIcon`); the server also gets a 4 GB heap and a start timeout |
| Web e2e `home-defer.spec.ts` counts over the limit | Timing tests that need an idle machine | Tagged `@slow`, run with `pnpm e2e:full` |
| Android, ui and desktop unit tests: a different test fails each run (the search model tests `GlobalSearchViewModelTest`, `TitleSearchModelTest`, `TopicSearchScaleTest` fail on CI about every other run and never locally, cause not found) | Compose in Robolectric (and Compose Desktop) asserted right after an async write, or a frame came late on a loaded runner | Seven tests wait for the real end state. On CI only (`CI` set), `:core`, `:ui`, `:app` and `:desktop` tests that fail run again, twice at most (Gradle test-retry plugin); more than 25 failures are a real break and are not retried. A retry that passes shows as a pass: look at the test report for `retried` tests and fix those |
| Android: 200 test classes `classMethod FAILED` with `MavenArtifactFetcher` and an `IOException` | Robolectric could not download its Android jar from Maven Central | `android-check.yml` keeps `~/.m2/repository/org/robolectric` between runs (cache keyed on the version catalog); a run that finds the cache never downloads |
| Apple release: "not permitted to create pull requests" | A repo setting | **User only**: Settings, Actions, General, Workflow permissions, "Allow GitHub Actions to create and approve pull requests", or set the repository variable `APPLE_SOURCE_PUSH=true` |
| iOS archive failed on `SIZE_MAX` | A Kotlin name that is a C macro | Fixed (renamed) |

The app's tests start a JVM per test class (`forkEvery = 1` in `app/build.gradle.kts`), about 90
minutes on one runner, so `android-check.yml` splits them over five jobs with `-PtestShard=1/5` to
`5/5` (2026-12-25). A class's part follows from its name, so a new test needs no list. `release.yml`
skips its tests only when it finds a green `android-check.yml` run for the tagged commit on `main`;
nothing runs that on a push, so only the nightly run or one started by hand can match.

## Web tests

- `pnpm -C webapp check` types, `pnpm -C webapp test:unit` runs all node tests (about 1,000, in
  seconds), `pnpm -C webapp e2e` runs Playwright without the `@slow` tests, `pnpm -C webapp
  e2e:full` runs everything.
- Tag a new e2e test `@slow` in its title when it counts real time (rest timers, flings, idle CPU).
- **Nightly set** (`webapp.yml` input `nightly`, which `nightly.yml` sets; locally `pnpm -C webapp e2e:nightly`,
  `E2E_NIGHTLY=1`). A normal run, the pull request run and the pre-push gate skip two things that cost
  about 30 minutes of the run: `screen-sweep.spec.ts` (tagged `@nightly`, 29 routes at 4 sizes, about 10
  minutes in Chromium), `scale.spec.ts` and `tv.spec.ts` (about 14 minutes together; the Nightly set runs them
  in Chromium, `testIgnore` in `playwright.config.ts`) and the specs that are not about Safari. The desktop
  tests `PlayerMouseTest`, `ScreenInvariantsTest`, `ScreenAuditShotsTest` and `SeekPreviewShotsTest` (about 5 of
  the 10 minutes) run only in a hand-started `desktop-check.yml` run (`TM_HEAVY_TESTS=1`) or with `-Pheavy=true`.
  A Dependabot pull request skips the browser run (build, type check and unit tests still run). The `webkit` project runs only
  `WEBKIT_SPECS` (the decode path and formats, the clipboard, window keys, Safari's cards, the iPad windows,
  the photo and canvas work, the bar's alignment; the list and why are in `webapp/playwright.config.ts`).
  The Nightly set runs the screen sweep in Chromium and every spec on WebKit, so a Safari only break in
  a spec outside that list shows within a day. Add a spec that tests Safari's own behaviour to `WEBKIT_SPECS`;
  tag a sweep of many routes `@nightly`.
- Specs write their screenshots through `webapp/e2e/shots.ts`: a normal run puts them under the OS
  temp directory (`tmplayer-shots/`), so the tracked pictures in `design/` stay untouched. Set
  `WRITE_SHOTS=1` to refresh the tracked pictures. A new spec uses `shotsDir()` or `shotsUrl()`,
  never a `design/` path.
