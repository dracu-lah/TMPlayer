# Engineering rules: method, features, error handling

Moved out of the root AGENTS.md (2026-11-27) so the root file stays short. Read this before building or
changing a feature. The rules are unchanged.

Before building a feature, also read [engineering-features.md](engineering-features.md) (platforms, edge cases, space, interruptions, low-end devices, scale, new strings).

## Working method

Think before building (user, 2026-11-02), so one feature is not built twice or only for one platform:

- **Look first.** Grep for what already covers the feature and extend it. "Recently added" built
  beside "add more chats" had to be merged later.
- **Shared parts first.** A UI feature starts from the design system (tokens, shared components) and
  an existing library or tool where one saves work, not a hand-rolled copy.
- **TV is a platform, not a port.** The Android TV remote and focus are specified and tested with the
  feature; phone and desktop working does not mean TV works.
- **Machine checks before manual ones.** Focus/D-pad tests (`performKeyInput` with `Key.DirectionDown`
  and `assertIsFocused()`), preview screenshot tests per form factor, scale tests, then devices.

## Error handling

Nothing the app reads from outside is trusted, and nothing that fails takes the app down (user,
2026-10-26, HX10):

- **Outside data.** Telegram's answers, files on disk (settings, caches, backups, subtitles,
  storyboard maps) and the network (TMDB, the update feed) can be missing, cut short, the wrong
  type or absurdly large. No `!!`, `.first()`, `[0]`, `toInt()`, `require` or `error()` on them:
  use the `OrNull` forms, skip the bad entry and keep the rest.
- **Every async job has a handler.** App-wide scopes and view models go through `JobFailures`
  (core), activities through `guardedLifecycleScope`. A screen's `LaunchedEffect` or
  `scope.launch` that calls TDLib, the disk or the network catches its own failure and shows it.
- **A failure shows a way out.** A screen that fails says what happened with Try again and Send
  logs (the desktop window's `WindowRecovery` card is the last stop, the player ends in its status
  sheet, the web page in its Reload card), and never restarts itself into a loop.
- **Parsers have garbage tests.** A new parser of outside data gets its line in
  `GarbageInputTest` (core), which feeds every parser truncated, wrong-typed, huge and random input.
