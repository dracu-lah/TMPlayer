# Building a feature: platforms, edge cases, scale

Moved out of `engineering-rules.md` unchanged. Read it before building a feature that writes files, lists, selects, runs in the background or touches storage.

## Building a feature

Plan first, then build (user, 2026-10-22). Before writing code for a feature, list what it does on
each platform (phone, TV, desktop, web) and its edge cases. Then implement every edge case, or,
where one is too risky to handle in this pass, say so and suggest what to do instead. Never ship
the happy path alone. The kinds of cases that keep coming up:

- **Space and size.** Check free space before anything that writes (a download, saving files to a
  folder), say plainly how much is needed and how much is free, and offer what fits. Show running
  totals where the user picks several things. A browser cannot know the Downloads disk space
  (`storage.estimate()` is the site's quota, not the disk), so the web shows the size and relies on the
  failure summary (user decision 2026-11-25).
- **Several at once.** Select all (and Ctrl+A on the desktop), a selection that changes while the
  work runs, an empty selection, the same action run twice.
- **Interruptions.** Cancel, a full disk part way, a revoked folder permission, the app going to
  the background or the screen rotating, a file that is gone, still downloading or not allowed to
  be saved. No partial files left behind, and a summary of what worked, what was skipped and why.
- **Confirm what cannot be undone.** A dialog before a destructive or large step that says what
  will happen (removing TMPlayer's copy after saving it elsewhere, for example), off by default.
- **Each platform's limits.** The TV's remote and focus after the action, Android storage rules
  (Android 6.0 is the floor: guard newer APIs, see `LegacyApiCompat.kt`), the desktop's paths on
  Windows, Linux and macOS, a browser without the API needed.
- **Low-end devices.** Anything that runs by itself (paging ahead, refreshes, warm-ups) must stop
  on its own. A row that kept paging while nobody touched it held a 1 GB TV stick at 150% CPU and
  slowed every video start (2026-10-22), so measure idle CPU on the TV (`/proc/<pid>/stat`) after
  touching Home, lists or background work.
- **Scale.** Every list or feed is checked against a large account: 3,000 chats with folders and
  an archive, 100,000 videos, 20,000 in one chat. Its first content shows within 3 s (from the
  disk or the first answers), never after a whole chat list; its TDLib calls have a budget (chats
  read per refresh, a few at a time, pages limited to what is shown); its memory and disk caches
  are bounded. A FLOOD_WAIT is waited out by the call that got it while the rest go on, and
  retries stop by themselves. Reuse `SyntheticAccount` (`ui/src/jvmTest`, see `HomeScaleTest`):
  Home on a large account took hours on Windows (HX8, 2026-10-26).

Then test on the real devices (phone, TV) with small videos before calling it done.

New user-visible text goes into `core/src/commonMain/resources/i18n/en.json` (keys sorted; the
catalog test fails otherwise) and is translated into the other 21 catalogs before a release.
