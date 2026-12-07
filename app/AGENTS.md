# app/

The Android app, phone and TV: activities, ExoPlayer, `TdDataSource`, services.

- Source sets: `main`, `fdroid`, `play`/`noplay` (+ `playlib`), `vlc`/`novlc`, `cast`/`nocast`, `preview`,
  `debug`, `dev`. A class used by one flavour lives in that flavour's folder. `playlib` is Google Play's
  In-App Updates code: in the Play build only, and in the unit tests of every build.
- Android 6.0 is the floor: guard newer APIs (see `LegacyApiCompat.kt`).
- TV is a platform: every change needs its D-pad path and a look at idle CPU on a weak stick. Key rules
  per context are in docs/agents/tv-keys.md (read before binding a key).
- Tests: `./gradlew :app:testDebugUnitTest` (Robolectric, JDK 21). It is slow (a JVM per class, about
  an hour on CI). A Compose test that asserts right after an async write must `waitUntil` the end state.
- `-Pshots=true` adds the picture generators (`*Shots` and `*RenderTest` classes that only write review,
  site or store pictures) to the run; a normal run excludes them (list in `app/build.gradle.kts`). Add a new
  generator there, not to the default set.
- Build, credentials and test devices: docs/BUILDING.md.
