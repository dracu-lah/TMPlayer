# Building TMPlayer

## What you need

JDK 21 and Android SDK platform 37 with build tools 36.0.0 or newer (AGP 9.4's floor; Gradle
fetches missing SDK packages itself when the licences are accepted). JDK 17 is the least Gradle 9
and AGP 9 will run on and still builds the Android app, but the desktop app needs 21, so 21 is the
one to install. Newer JDKs are not supported by the build yet: JDK 25 fails, so point
`JAVA_HOME` (or Android Studio's Gradle JDK) at a 21. Any recent Android Studio works, but the project builds
fine from the command line. The Android app runs on API 23 and up; the desktop app on Windows 10
and 11, on 64-bit Linux and on macOS 26 or newer on Apple Silicon.

## Telegram credentials

Telegram requires every client to identify itself, so you need your own credentials. They are free
and take about two minutes at [my.telegram.org](https://my.telegram.org), under *API development
tools*. Put them in `local.properties` at the repo root, and never commit them:

```properties
sdk.dir=/path/to/Android/Sdk
TG_API_ID=1234567
TG_API_HASH=your_api_hash
```

The build works without credentials. The app just says so on the login screen instead of drawing
a QR code, which is what CI does on every pull request.

`api_id` and `api_hash` are compiled into the APK by `buildConfigField`, so anyone can extract
them from a published build. This is unavoidable and is how every Telegram client works: Telegram
Desktop's own `api_id` is public in its source. Register a **dedicated** app at my.telegram.org
for this project rather than reusing credentials tied to a personal account, because an `api_id`
that gets abused is acted on by Telegram, and it traces back to whoever registered it.

## Online subtitles (optional)

Online subtitles come from OpenSubtitles.com through one app key, `OPENSUBTITLES_API_KEY` in
`local.properties` (or the environment). Without it the build simply has no online subtitles: no
Settings section, no "Search online" in the subtitle picker. A fork should register its own key at
[opensubtitles.com/consumers](https://www.opensubtitles.com/consumers). Viewers never enter a key.
Downloads work without an account; signing in with a free one gives the viewer their own daily quota.

## OMDb scores (optional)

IMDb, Rotten Tomatoes and Metacritic scores come from OMDb through the web proxy, not from a key in
the app: `OMDB_PROXY_URL` (in `local.properties` or the environment, `https://web.tmplayer.org/tmdb/omdb`
when unset) is the only setting an app build has. The key is the Pages secret `OMDB_API_KEY` on
`tmplayer-webapp`, with the D1 binding `RESOLVE_DB` (see [CI.md](CI.md)).

## The commands

```bash
./gradlew :core:jvmTest :ui:jvmTest   # tests of the shared core and Compose half, on a plain JVM
./gradlew :app:testDebugUnitTest      # the Android app's own unit tests (AGP 9 makes them for debug only)
./gradlew assembleDebug     # one debug APK, every architecture, emulator included
./gradlew assembleRelease   # signed release, needs keystore.properties
scripts/check-16kb.sh app/build/outputs/apk/release/app-universal-release.apk   # 16 KB page-size gate
```

Agents run any of these through `~/.claude/bin/qbuild <command>`: the full log goes to a file and only pass or fail, test counts, the first error with `file:line` and the log path are printed.

## The desktop app

The `:desktop` module is a Compose Desktop app over the shared `:core` and `:ui` modules, playing
through libmpv by way of [mediamp](https://github.com/open-ani/mediamp). It needs **JDK 21**
(`kotlin { jvmToolchain(21) }`: Gradle looks for an installed JDK 21 and does not download one) and
reads the same `TG_API_ID` and `TG_API_HASH` from `local.properties` as the Android build. No
Android SDK is involved in building it.

```bash
./gradlew :desktop:run            # the app, signed in with your own account
./gradlew :desktop:test           # its unit tests, including the fake-data render tests
./gradlew :desktop:runPlayerDev --args="--file /path/to/clip.mkv"
```

`runPlayerDev` opens the player on its own over a file on disk, through the same streaming path
the app uses for a Telegram file, so the player can be worked on without an account.
`--args="--file clip.mkv --growing 4"` feeds the file in at 4 MB a second, to see how it behaves
while a download is still arriving.

Installers come from the Compose Gradle plugin, and only for the system you build on: there is no
cross compilation, which is why the release builds each one on its own runner.

```bash
./gradlew :desktop:packageDistributionForCurrentOS   # whatever this OS makes
./gradlew :desktop:packageReleaseMsi                 # Windows, ProGuard shrunk
./gradlew :desktop:packageDeb :desktop:packageRpm    # Linux, for local use; releases ship the AppImage
./gradlew :desktop:createReleaseDistributable        # the plain app folder, no installer, shrunk
```

The release tasks run ProGuard and land under `desktop/build/compose/binaries/main-release/`
(the plain `package*` and `createDistributable` tasks skip it and use `binaries/main/`). The AppImage and the Linux tarball
are wrapped from the `createReleaseDistributable` folder by the release workflow, with
`desktop/packaging/linux/package.sh`. The libmpv runtime pulled in is the one for
the host only, since each is 30 to 75 MB and the other systems' would never load.

`createReleaseDistributable` also records a class archive (`tmplayer.jsa` beside the jars,
`-PtmCds`, see `desktop/build.gradle.kts`), which makes the app open much sooner. The JVM uses it
only where every jar is found under the recorded name: on Linux through `AppRun` or the tarball's
`bin/tmplayer-start` (not `bin/TMPlayer`), on Windows started in the install folder, on macOS from
`/Applications`. Elsewhere the app starts without it. CI counts the classes loaded from it with the
build folder moved away, and fails under 500.

Every release task first runs `./gradlew :desktop:verifyReleaseClasses`, which loads and links each
`com.tmplayer` class of ProGuard's jars with the bytecode verifier on (a few seconds), and the
packaged app's `--self-test` does the same on its bundled runtime. ProGuard writes each method's
stack map frames again, and in 1.28.1 it wrote some the JVM refused, which crashed the app on the
first show it drew (HX1). Should the check fail, split the method it names, as `SeriesPanel` was.

The Linux downloads run on glibc 2.35 (Ubuntu 22.04 and newer), but the TDLib and libmpv that
tdl-coroutines and mediamp publish were built on Ubuntu 24.04 and need 2.38. So the release builds
its own: `scripts/build-tdlib-linux.sh` and `scripts/build-mpv-linux-2-35.sh` (podman and an
Ubuntu 22.04 image, about 20 minutes, the files land in `~/.cache/tmplayer-natives/{tdlib,mpv}`,
recipes under `natives/`), and the Gradle build swaps them into the two jars:

```bash
./gradlew :desktop:createReleaseDistributable -PtmplayerLinuxNatives=$HOME/.cache/tmplayer-natives
desktop/packaging/linux/glibc-floor.sh desktop/build/compose/binaries/main-release/app/TMPlayer
```

(`TMPLAYER_LINUX_NATIVES` does the same from the environment.) Every file must match its SHA-256 in
`natives/linux-2-35/PINS.txt`, or the build stops saying which one; a recipe change means new
hashes there. Without the property nothing is swapped: fine for `:desktop:run` and the tests on a
Linux that has glibc 2.38 or newer, but the floor check then fails. Only a Linux x64 host uses it.
CI builds the files once per recipe and caches them (`.github/actions/linux-natives`).

An app that ran before has the old libraries in `~/.local/share/TMPlayer/natives`, and mediamp never
overwrites a file there. So the same property also puts `BuildInfo.NATIVES_ID` (a SHA-256 of the
pinned lines, changing exactly when a shipped library does) into the build, and `os/NativeRefresh`
compares it with `tmplayer-natives.id` in that folder before mediamp unpacks: a different or missing
id removes the files in the runtime's own manifest (`mpv-natives-linux-x64.txt`), nothing else, then
writes the id. A build without the property has a blank id and leaves the folder alone. A read only
or full folder is logged (`NativeRefresh` in the Send logs file) and skipped.

Linux notes: on a tiling window manager set `_JAVA_AWT_WM_NONREPARENTING=1` or the window stays
blank; hardware decoding may fail on Fedora, where the bundled libva looks in Debian's driver
path, and software decoding takes over.

Links and launcher: TMPlayer does not register `tg://` anywhere (no MSI entry, no `x-scheme-handler`
line in the `.desktop` file): Telegram Desktop owns it, and a second handler would take the scheme
from it. Links reach the app by being pasted into the search or dropped on the window. The Linux
launcher's right click offers Continue watching, Downloads and Search (`tmplayer --go=resume`,
`--go=downloads`, `--go=search`, which a second launch hands to the running window).
`DesktopIntegrationTest` fails if a `tg://` line appears in the build file or the packaging folder.
On Linux the window is drawn through X11 (XWayland on Wayland), which can look soft at 125, 150 and
200 percent. JDK 21 on X11 truncates `sun.java2d.uiScale` to a whole number (1.25 and 1.5 do nothing,
2 works), so before AWT loads the launcher (`LinuxScale`) splits the scale: the whole part goes to
`sun.java2d.uiScale` (only 2 and up), and the rest (1.25 at 1.25, 1.25 at 2.5) is applied by the UI to
its own density (`ProvideInterfaceScale`), to the window's minimum size and to the trailer's Chromium
(`--force-device-scale-factor`). Where the scale comes from: on plain X11, `Xft.dpi` from `xrdb -query`
(96 to 384, divided by 96). On a Wayland session (`XDG_SESSION_TYPE=wayland` or `WAYLAND_DISPLAY` set)
`Xft.dpi` is ignored, because the compositor may stretch XWayland as well and the window would scale
twice; there it asks the compositor (`swaymsg`, `hyprctl`, `niri msg`) for the focused output's scale
and applies it only when X11 is not stretched: the X screen (`xrandr`) is as wide as the output's real
pixels, or Hyprland has `xwayland { force_zero_scaling = true }`. Nothing is applied when
`sun.java2d.uiScale` or `GDK_SCALE` is already set, or when a command is missing, slow or prints
garbage. `TMPLAYER_UI_SCALE=1.25` forces a value between 1 and 4 on any session. For the picture to be
sharp the compositor must not stretch X11 windows too: Hyprland, `xwayland { force_zero_scaling = true }`;
KDE Plasma, System Settings, Display, "Apply scaling themselves" (Legacy applications); GNOME 47+,
`gsettings set org.gnome.mutter experimental-features "['scale-monitor-framebuffer','xwayland-native-scaling']"`;
sway and the other wlroots compositors stretch XWayland and cannot be told not to: see the next part.

#### Fractional scale on sway, river, wayfire, labwc and Hyprland (xwayland-satellite)

Before AWT loads, `XwaylandSatellite` starts `xwayland-satellite` (MPL-2.0, v0.8.3, a Wayland client
that runs its own rootless Xwayland and shows each X11 window at the output's real pixels) on a free
display (:32 to :99) and points `DISPLAY` at it; `LinuxScale` then applies the output's scale to the
UI. It runs only on a Wayland session with a wlroots-family compositor (Hyprland only when
`xwayland:force_zero_scaling` is 0; niri 25.08+ already runs a satellite of its own), a fractional
focused output scale and a stretched X screen. Any failure (no Xwayland, Xwayland older than 23.1 as on
Debian 12 and Ubuntu 22.04, the helper exiting, no answer in 3 s) keeps the old `DISPLAY` and soft text.
The helper is killed with the app (a watchdog on its stdin and a shutdown hook). The binary is
`TMPLAYER_SATELLITE_BIN` (for testing), else `lib/satellite/` beside the launcher, else a
`xwayland-satellite` on PATH.

- Opt out: `TMPLAYER_XWAYLAND=system` keeps the compositor's X server.
- Packaging: `scripts/build-xwayland-satellite-linux.sh` builds it in an Ubuntu 22.04 container (glibc
  2.35) with the four libxcb libraries it loads (RUNPATH `$ORIGIN`); the `xwayland-satellite` action
  caches it and sets `SATELLITE_DIR`, which `package.sh` copies to `lib/satellite` of the tarball and
  the AppImage with its licence and source link in `share/doc/tmplayer`. `glibc-floor.sh` checks it.
- Known limits: a drag from a Wayland app onto the window does nothing (satellite does not pass
  drops on), CJK input through fcitx or ibus (XIM) belongs to the other X server, X11 clients get one
  `Xft.dpi` (the smallest output scale), and the window keeps the scale it started with when moved to
  another output.
- Per desktop at 125 percent: sway, river, wayfire, labwc automatic; Hyprland automatic, or `xwayland {
  force_zero_scaling = true }` (then no helper); niri 25.08+ nothing to do; KDE Plasma 6, Display and
  Monitor, Legacy applications (X11), "Apply scaling themselves"; GNOME 47+, the `gsettings` line above;
  any desktop, `TMPLAYER_UI_SCALE=1.25`; Xwayland older than 23.1, use an integer output scale or accept
  soft text.

### Screen readers and the OS accessibility settings (WP-50)

What the app does by itself: pages, Home rows and Downloads sections are headings; a video card
carries its state (percent watched, downloading, kept, watched, selected) after its title; the
player's time bar is a slider (range, "1:02 of 1:30:00", Left and Right step 5 s) and its volume
slider is always in the tree. High contrast, Reduce motion and the OS text size follow the system
until the viewer chooses (Settings, Appearance; the choice is per computer in `desktop.properties`),
polled every 2 s on Windows (registry, `SystemParametersInfo`) and every 15 s on Linux
(`gsettings`) and macOS (`defaults`). Ctrl+= and Ctrl+- step the interface size, Ctrl+0 resets, and
Huge (1.5) is a desktop-only step.

What is not known, and is the manual pass to run on a real machine before anything is promised on
the site: how much of the Compose tree each reader sees.

- **Windows, NVDA and Narrator:** Compose Desktop exposes its semantics through the Java Access
  Bridge. The Windows runtime carries it (`jdk.accessibility`), and the app turns it on by itself
  when Windows says a screen reader runs at its start (`os/AssistiveTechnologyGuard`). Narrator
  reads through UI Automation and is not expected to see more than the window. To check by hand:
  1. Start NVDA, then TMPlayer. It should read the window's name and, with Tab and the arrows, the
     name and role of each sign in control, then of the lists, buttons and settings.
  2. Start TMPlayer first, then NVDA: nothing inside the window is expected until a restart.
  3. Without a screen reader: the app starts and behaves as before.
  4. Set `%USERPROFILE%\.accessibility.properties` by `jabswitch -enable` and start again.
  5. The same steps with Narrator, and write down what it reads.
- **Linux, Orca:** needs `java-atk-wrapper` (Fedora `java-atk-wrapper`, Debian
  `libatk-wrapper-java-jni`) on the runtime's class path and `assistive_technologies` set in
  `~/.accessibility.properties` or `$JAVA_HOME/conf/accessibility.properties`; the jpackage runtime
  has neither. Expect Orca to see only the window until that is shown to work.
- **macOS, VoiceOver:** Compose Desktop maps its semantics to NSAccessibility; no setup. Check Home,
  a grid, Settings and Downloads, and that the player's bar reads as a slider.

Record the result of each pass here, with the date and the app version, and the site's
accessibility line follows it (the user approves that copy).

### In-app trailers (the Chromium download)

Trailers play inside the desktop app through JCEF, the Java Chromium Embedded Framework, by way of
[jcefmaven](https://github.com/jcefmaven/jcefmaven) (`desktop/src/main/kotlin/.../trailer/`).
KCEF and compose-webview-multiplatform were looked at first: KCEF was archived by its author in
October 2025 ("not recommended"), and compose-webview-multiplatform's desktop side is KCEF.
Only JCEF's Java side is a build dependency (jcef-api, jcefmaven, commons-compress with its three
commons jars, Gson: about 3 MB of jars, 1.7 MB after ProGuard; JOGL is excluded, since only the
off-screen mode needs it). So the installer, the AppImage and the DMG barely change, and an
offline Gradle build (a Flatpak sources list, see `distribution/flathub.md`) gains only those
jars, never Chromium.

Chromium itself is downloaded on the viewer's first trailer, after a dialog that says what it is,
its size and the free space (Download or Watch on YouTube), from Maven Central (jcefmaven's GitHub
release as the second source), checked against the size and SHA-256 pinned in `CefNatives.kt`,
and unpacked under the app's data folder (`<data>/browser`, or `<storage location>/TMPlayer/browser`).
JCEF 146.0.10, Chromium 146.0.7680.179:

| System | Download | On disk | Supported |
| --- | --- | --- | --- |
| Linux x64 | 141 MB | 356 MB | yes, the AppImage's system; checked end to end on Fedora 43 (sway) |
| Linux arm64 | 158 MB | 455 MB | pinned; TMPlayer ships no arm64 Linux build yet |
| Windows x64 | 155 MB | 352 MB | yes, the MSI's system |
| Windows arm64 | 153 MB | 358 MB | pinned; the x64 MSI runs emulated there and takes the x64 Chromium |
| macOS arm64 | 130 MB | 305 MB | yes, the DMG's system |
| macOS x64 | 138 MB | 315 MB | pinned; Intel Macs are not offered a DMG |

The dialog asks for the download and the unpacked folder side by side plus 100 MB (535 to 715 MB
free, by system), because both exist for a moment. 32 bit systems and anything else open trailers
in YouTube.

JCEF starts Chromium on AWT's event thread, and where that never returns the window would freeze.
jcefmaven 152.0.6 did exactly that on Fedora 43 under sway (2026-11-17; 141 and 146 start there),
so the first start is tried in a child TMPlayer process (`--trailer-probe`, `trailer/CefProbe.kt`)
with a 20 s limit, and only a child that started lets the app start it itself. The answer is kept
beside the install (`probe.ok`, or `probe.failed` for a week).

To check it on a real machine without signing in:

```bash
./gradlew :desktop:runTrailerSmoke --args="--dir /tmp/tm-browser"            # downloads, installs, plays, exits 0 once it plays
./gradlew :desktop:runTrailerSmoke --args="--dir /tmp/tm-browser --compose"  # the same through the app's sheet, keys and bridge
./gradlew :desktop:runTrailerSmoke -PcefLog=/tmp/cef.log --args="--dir /tmp/tm-browser"   # with Chromium's own log
```

A jcefmaven bump in `gradle/libs.versions.toml` needs new pins: for each platform, download
`me/friwi/jcef-natives-<platform>/<tag>/jcef-natives-<platform>-<tag>.jar` from Maven Central,
check it against the `.sha1` beside it, and take its size, `sha256sum` and the sum of the file
sizes in its `.tar.gz` (`unzip -p <jar> '*.tar.gz' | tar -tzvf - | awk '{s+=$3} END {print s}'`).

## Test devices

Cheap, low-spec Android TV is the target: a Mi TV Stick with 1 GB RAM, 8 GB storage and Android 9.
If it is smooth there, it is smooth everywhere. An Android TV emulator (API 28 or newer, x86_64,
1 GB RAM profile) is the reference environment.

### Compiled code on a test device

`adb install -r` on Android 9 compiles with an empty profile and `dumpsys package` still says
`status=speed-profile`, so never read "compiled" from the status. Install a build you will measure
with `scripts/perf/tv-install.sh SERIAL APK`: it installs with the APK's own dex metadata and fails
unless the odex is larger than after a compile with no profile. Every bench script calls
`PKG=name scripts/perf/tv-install.sh --check SERIAL` before its first number: it installs nothing
and fails unless `base.odex` is larger than `base.vdex`.

Two checks read the minified APK and R8's `mapping.txt` (`app/build/outputs/mapping/<variant>/`):

```sh
scripts/perf/check-profile.py APK MAPPING app/src/main/baseline-prof.txt  # share per package (APK or AAB)
scripts/perf/check-method-size.py APK MAPPING                             # methods too large to compile or load
```

Both run by themselves after `assemblePreview`, `installPreview` and `bundleRelease -PtmPlay=true`,
and on a release's APK, built in the workflow or prebuilt. The profile check fails when a package or a library a start runs
falls out of the profile, or when a rule matches no class. The size check fails on a `com.tmplayer` method over 8,000 code units or 255 registers, unless
`method-size-allow.txt` lists it with a ceiling for both. Ceilings only go down. It does not replace
starting each preview APK once.

The baseline rules are written by hand, and `baselineProfiles/startup-prof.txt` takes exact class
names only. There is no generator module: a Macrobenchmark `:baselineprofile` module needs an
x86_64 or arm emulator that runs TDLib. Its journeys would be: cold start, Right ten times in a row,
open a detail page and walk it, the tabs, Down ten times in Chats, one search, ten seconds of
playback.

### TMPlayer metrics (debug and preview builds)

Frame, memory and CPU numbers screen by screen, with only the phone or TV. A debug or preview build
has a second launcher icon, "TMPlayer metrics" (`app/src/dev`); a release has none of it.

1. Open it once, press Start over, and turn the overlay on if you want live numbers in the corner.
2. Use the app: scroll each screen, then leave a screen alone for a few seconds for its idle number.
3. Open it again (its icon, or tap the overlay; a TV remote uses the icon). The worst screen is first.
4. Share sends the numbers as plain text: screen names and numbers only, no chats or titles.

Read the first line: a debug build, or one ART has not compiled yet (a fresh install), is much slower
than what users get. Screens are ranked by `hitch/s`: milliseconds past the frames' deadlines for every second
the screen was moving. Do not rank by `jank%`, which an app that redraws nonstop dilutes. The other columns:

- `frames`, `p50` to `worst` (ms), `jank%` (past the deadline; before Android 12, over two budgets), `idle/5s` (frames per 5 s on the screen).
- `missed` vsyncs, `gap` (longest ms between frames while moving), `frozen` (frames over 700 ms).
- `slow frames in`: the largest stage of the slow frames and its ms (`delay` is a busy main thread,
  `anim` holds Compose recomposition); `overrun` is ms past the deadline (Android 12).
- `open` and `ready`: ms from the screen naming itself (not from your tap) to its first frame and to its
  content; for the player, `ready` is the first picture. Search, About, Add chats and Lists have no `ready`.
- `cpu%` (100 is one core), memory in MB, GC count and time, threads, thermal status (0 none to 6),
  Hz, battery temperature. The last five and memory are sampled every 3 s, `-` if the visit was too short.
- Player: rebuffers after each video's first picture (seeks not counted) and dropped video frames.

The bottom lists the screens not visited yet. The last 20000 frames of a screen feed the percentiles
(`+` or "capped"); the other sums cover every frame. The overlay draws frames of its own, so turn it off
before reading idle numbers. The numbers live in the app's process: a restart or a swipe away from
Recents starts over. The overlay switch is remembered.

### Names dump (debug and preview builds)

How the videos in your chats are really named, and how the shelf groups them, in one command
instead of scrolling. Only the `debug` and `preview` builds have it (`app/src/dev`, declared in
`app/src/debug` and `app/src/preview`); a release compiles none of it. Sign in on the build first.
The dump runs in a foreground service (a "Dumping video names" notification), so the app may be
out of sight and the screen off; if logcat says the service was refused, open the app and keep it
open, since Android freezes a background app.

```sh
adb -s d3f7da23 shell am broadcast -n com.tmplayer.test/com.tmplayer.dev.NameDumpReceiver -a com.tmplayer.DUMP_NAMES
adb -s d3f7da23 logcat -s TMDump        # progress, counts only; "done:" when finished
adb -s d3f7da23 pull /sdcard/Android/data/com.tmplayer.test/files/dump/ <dir>
```

- No extras: the chats added in the app (every channel and group when nothing was picked).
- `--ez all true`: every channel and group of the chat list, at most 60; never People or Saved Messages.
- `--es chats "Title A,Title B"`: chats whose title contains one of these, any case.
- `--ei cap 3000`: videos read per chat (default 3000), paged like the chat screen, FLOOD_WAIT waited out.

The debug build is `com.tmplayer` instead of `com.tmplayer.test` in both paths. `dump/` holds
`names.jsonl` (one video per line: chat, kind, file name, caption's first line, size, length,
date, the parsed name and the shelf: `show:<key>` with `showSeason`/`showEpisode`,
`film-copy-group` or `file`), `summary.txt` (per chat counts, then LEFTOVERS: files whose name
holds a 1 to 3 digit number that is not a resolution, year or codec, the likely missed episodes),
`archives.jsonl` (one line per archive a chat lists and per ZIP or RAR it lists as a video: name,
size, volume, listed, reason; for a RAR also `probe`, its block headers read by range through
TDLib: version, the player's verdict and each entry's method, sizes and split flags, at most 60
probes a dump) and `done` (`ok ...` or `failed: ...`). Every file is written whole and then renamed into place.

### Chats dump (debug builds)

The last messages of chats you name, with their photos and image documents (screenshots), for
reading user reports off the phone. Compiled into the same builds as the names dump, with its
permission and foreground service ("Dumping chats"). Read only: it pages history with `getChatHistory` and downloads files,
never `openChat` or `viewMessages`, so nothing is marked read, and it never sends, reacts, joins
or leaves.

It writes to the app's internal folder (`files/dump/chats`), never the shared external one, since it
holds other people's messages and screenshots. adb reads it through a read only provider guarded by
DUMP (`ChatDumpProvider`, as `run-as` is refused on some ROMs, the POCO's among them); remove it
from the phone right after the pull. The debug build is `com.tmplayer`, or the id given with
`-PtmApplicationId`.

```sh
adb -s d3f7da23 shell "am broadcast -n com.tmplayer/com.tmplayer.dev.ChatDumpReceiver -a com.tmplayer.DUMP_CHATS --es chats '@someone,Exact Title'"
adb -s d3f7da23 logcat -s TMDump        # "chats done:" when finished
adb -s d3f7da23 shell content query --uri content://com.tmplayer.chatdump      # name and size of each file
adb -s d3f7da23 exec-out content read --uri content://com.tmplayer.chatdump/<name> >| <dir under private/>/<name>
adb -s d3f7da23 shell "am broadcast -n com.tmplayer/com.tmplayer.dev.ChatDumpReceiver -a com.tmplayer.DUMP_CHATS --ez clear true"
```

- `--es chats`: comma separated; `@name` is looked up by username, anything else by the whole
  title, any case (the chat search on the device, then the server, then the main and archived lists);
  `~text` takes the first title holding those letters and digits, styled letters folded, the rest ignored.
- `--ei count 300`: messages per chat, newest back (at most 3000).
- `--ei videoMb 0`: also save videos, video documents, animations and video notes up to this size (default 0: none).
- `--ez clear true`: delete `files/dump/chats` on the phone and dump nothing.

`dump/chats/` holds `<chat>.json` per chat (oldest message first: date, sender, reply, kind, text
or caption, file name, hidden links, the saved file or why not), `<chat>-<message id>.<ext>` for
each saved file (images and text documents such as logs up to 30 MB), `summary.txt` and `done`. Pull it into `private/`, never into
git.

## Toolchain notes

These version constraints are not free choices, and changing them breaks the build. The whole
toolchain was last moved forward on 2026-12-05 (Kotlin 2.5.0, Gradle 9.9.3, AGP 9.5.3). Held on
purpose, each with its reason beside it in `gradle/libs.versions.toml`: media3 1.11.1 (the newest
stable; 1.12 needs minSdk 24), the Compose BOM and the other AndroidX pins that would raise minSdk
above 23, nextlib 0.16.0 (the FFmpeg patch needs a rebase) and mediamp 0.5.2 (its source archive).

- **Kotlin must be 2.3.x or newer.** `dev.g000sha256:tdl-coroutines` 18 is built against
  `kotlin-stdlib` 2.3.21 (17 needed 2.4.21; 18 went back down for macOS 11, its #191); an older
  compiler rejects it outright. It brings `kotlinx-serialization-json` 1.11.0; the catalog pins
  1.13.0 (never 1.12.0's JsonException wrapping, which 1.13.0 rolled back).
- **Kotlin 2.5's unused return value checker** is on by default and warns where a value from a
  function the standard library marks as must-use is dropped, `runCatching { }` above all. A
  deliberate drop is written `val _ = runCatching { ... }` (a branch without braces gets them:
  `if (x) { val _ = runCatching { ... } }`), so a new warning of that kind is a real dropped value.
- **tdl-coroutines 15.0.0 killed TDLib's receiver (HX34); 17.0.0 fixed the root cause.** The
  wrapper decodes each update from TDLib's JSON on its own receive loop (`TdlEngine`, a private
  scope with a plain `Job` and no exception handler), and in 15.0.0 a field it required but TDLib
  left out threw `NoSuchElementException: Key background is missing in the map` (or
  `Key photo ...`). The throw never reaches our code: it ends that loop, cancels the wrapper's
  scope and goes to the thread's uncaught handler, so the app died. 17.0.0 (2026-10-27, TDLib
  1.8.69, used since 2026-12-05) makes the gift's background nullable (its #162), and 16.0.0 fixed
  updates after an authorization close (every update flow of a client now hears its Closed, #157)
  and the receiver start (#158). 18.0.0 (2026-11-17, TDLib 1.8.70, used since 2026-12-07) fixes
  JSON null handling (#185); its receive loop and scope (`TdlEngine`, `TdlServiceLocator`, a plain
  `Job()`) still have no handler, so the guard stays:
  `core/.../platform/TdUpdateFailure.kt`, asked first by the uncaught handlers in `CrashReports`
  and `SafeMode`, drops that one error off the main thread up to 5 times a run so Settings and Send
  logs stay reachable; TDLib is then silent until the process ends. A tdl-coroutines bump also
  means a new TDLib commit for `scripts/build-tdlib-linux.sh` and its pin in
  `natives/linux-2-35/PINS.txt`. The TDLib API delta of each bump is in the plan that made it
  (1.8.69 to 1.8.70: communities, widgets, speech recognition in files, story music; nothing
  TMPlayer reads changed shape).
- **AGP 9, because the libraries now require it.** `androidx.core` 1.19, Compose 1.12 (the BOM
  from 2026.09.00 on) and the rest of that generation declare `minAndroidGradlePluginVersion`
  9.1.0 in their AAR metadata, so staying on AGP 8 would freeze every AndroidX dependency.
  AGP 9.5 needs Gradle 9.6 or newer and supports API 37, so no `compileSdk` warning has to be
  silenced any more.
- **AGP 9 compiles Kotlin itself.** There is no `org.jetbrains.kotlin.android` plugin: `:app`
  applies `com.android.application` and the Compose compiler plugin, configures Kotlin under
  `kotlin { compilerOptions { } }`, and adds extra source folders through
  `android.sourceSets.<name>.kotlin.directories` (a folder added to `java` is no longer
  compiled as Kotlin). AGP 9 also only makes unit test tasks for the tested build type, so the
  app's tests are `:app:testDebugUnitTest` and there is no `testReleaseUnitTest`.
- **Kotlin and AGP compatibility.** The Kotlin Gradle plugin's own table lists 2.5.0 as fully
  supported with Gradle up to 9.8.1 and AGP up to 9.4.1. Gradle 9.9.3 and AGP 9.5.3 (2026-12-05)
  are one minor above it each and build, test and package everything here with no compatibility
  warning, so they are used; if a later Gradle or AGP bump misbehaves, the table's pair is the one
  to fall back to. AGP 9.5's R8 (9.5.29) still writes the whole mapping that the Sentry plugin
  uploads (9.5.0 fixed `l8DexDesugarLib` overwriting it). Check
  https://kotlinlang.org/docs/gradle-configure-project.html before moving either.
- **Compose Multiplatform and mediamp move together (2026-12-06).** mediamp draws mpv's frames
  into Compose's own Skiko layer and reflects on Skiko internals, so each mediamp line fits one
  Skiko: mediamp 0.5.x fits Compose Multiplatform 1.12 (Skiko 0.150); mediamp 0.6.0 is the first
  built for 1.13 (Skiko 0.156). 1.13.0 with mediamp 0.5.2 built and passed every test, and every
  Play crashed the desktop player (`NoSuchMethodException SkiaLayer.getRedrawer$skiko()` from
  mediamp's `SkiaLayerRedrawer`), so the desktop and iOS are back on 1.12.2 (Material 3
  1.12.0-alpha03, the Skiko test runtime 0.150.2) until mediamp 0.6.0 is on Maven Central; then
  bump the three together. `MediampSkikoLinkTest` and the self-test's `player surface` step load
  mediamp's picture classes against the Skiko on the classpath and fail on a mismatched pair. The
  pin of Skiko alone does not work: Compose 1.13 calls a `SkiaLayer` constructor and `RenderNode`
  setters that Skiko 0.150 does not have. On that bump, mediamp's GPL source archive is re-proven
  as for 0.5.3 (see the `mediamp` pin), and the iOS stand-ins (`ui/src/iosStandIns`, `Graphics.kt`)
  go back to Skiko 0.156's `FontStyle(FontWeight(weight), ...)` and `fontStyle.weight.value`.
- **Compose Multiplatform 1.12 on the desktop and iOS, the BOM on Android.** `:ui`'s jvm and
  iOS targets and `:desktop` build against Compose Multiplatform 1.12.2; `:app` and `:ui`'s
  android target stay on the BOM (2026.09.00, Compose 1.12), because Compose 1.13's Android AARs
  need minSdk 24 (`./gradlew :app:dependencies` shows no `org.jetbrains.compose` artifact). The
  1.13 fixes stay in, as they work on both: 1.13 made
  `onFocusedBoundsChanged` a no-op, and `keepTopInSight` hears the focused row through
  bring-into-view instead (tested on both, `PageKeysTest` and `IntentModifiersTest`).
  1.13 also sends a pointer move at the same place when the content under a resting pointer
  changes, so the desktop player only counts a move to a new place as the viewer's, and a plain
  JVM test that makes an `ImageBitmap` without a scene opens a throwaway `ImageComposeScene` first.
- **`:core` and `:ui` use `com.android.kotlin.multiplatform.library`**, AGP's plugin for the
  Android target of a Kotlin Multiplatform library, configured in `kotlin { android { } }`
  (`androidLibrary { }` is the deprecated spelling). AGP 9 does not allow
  `org.jetbrains.kotlin.multiplatform` beside `com.android.library`. The plugin has one variant
  and no build types, so neither module has a `BuildConfig` (the app's flags reach them through
  the platform interfaces), no Android resources (Android strings and drawables live in `:app`,
  the desktop's fonts and onboarding pictures in `ui/src/jvmMain/resources`, so the plugin's
  known gap with Compose Multiplatform resources does not apply) and no Android host tests:
  their tests are `jvmTest`.
- **16 KB page size.** Every 64-bit native library in the APK must have its ELF LOAD segments
  aligned to `0x4000` or more, and the zip must keep an uncompressed `.so` on a 16 KB boundary, or
  the app does not load on a 16 KB device and Google Play refuses the upload (apps targeting
  Android 15 or later, from 2025-11-01). NDK 25.2, which builds the FFmpeg extension, links at 4 KB
  by default, so `scripts/media3ext/tmplayer-decoders.patch` passes `-Wl,-z,max-page-size=16384`
  (NDK r28 and newer default to it). TDLib's 32-bit library is `0x1000`, which is allowed: 16 KB
  devices run 64-bit apps. `scripts/check-16kb.sh <apk|aab|jar|so|folder>` checks all of it
  (`--self-test` tests the script itself with generated 4 KB and 16 KB fixtures); the release job
  runs it on the universal APK, and `docs/RELEASING.md` lists it before tagging. Run it by hand on
  a build that adds or bumps a native package before the PR opens: libVLC (PR2, 3.7.7 and 3.7.8 measured
  `0x4000` on its 64-bit libraries, `docs/distribution/libvlc-spike.md`; only in a build made with
  `-PtmVlc=true`) and libmpv (PR2b) are checked this way before they ship, and a desktop bundle
  folder takes the same call.
- **`compileSdk` is 37** because `tdl-coroutines` 14+ declares that minimum in its AAR metadata.
  **`targetSdk` is 36** (T10a, 2026-12-05): Google Play has required it for new apps and updates
  since 2026-08-31. What Android 16 changes for an app that targets it, checked against
  <https://developer.android.com/about/versions/16/behavior-changes-16>: edge to edge cannot be
  opted out of (already the case at 35, `enableEdgeToEdge()` and every screen handle insets, no
  `windowOptOutEdgeToEdgeEnforcement` is set); predictive back is on by default (the manifest has
  declared `enableOnBackInvokedCallback="true"` all along, and Back goes through the
  `OnBackPressedDispatcher`); orientation, resizability and aspect ratio restrictions are ignored
  from a smallest width of 600 dp (the player is `fullUser` and the activities are resizable, so
  only a tablet set to the TV layout, which asks for sensor landscape, now rotates freely; the player's rotate button is hidden only there and from Android 16, `ScreenOrientation.honoured`);
  `scheduleAtFixedRate` replays one missed run, not all (unused); the Safer Intents matching is
  opt-in (`intentMatchingFlags`, not set); the local network permission is implicit up to 36 (below).
  `targetSdk` 37 is the next step (see the local network note).
- **The support flag `-PtmSupport=on|off`** (`BuildConfig.SUPPORT_ENABLED`, read by `App` into
  `SupportReminder.asking`, `.links` and `.notify`). One switch for every support surface: the
  first-run card, the Settings and About rows, the sponsor sheet and cards, the player end card, the
  thanks page and the reminder notification (UPI, Buy Me a Coffee, GitHub Sponsors; links only, no
  billing in any build). Default `off` with `-PtmPlay=true` and `on` in every other build (GitHub,
  F-Droid, the Amazon file, iOS sideload). `-PtmPlay=true -PtmSupport=on` fails the build with a
  message (Play rejects external donation links). Flip it with `-PtmSupport=off` on the command line
  or one line in `gradle.properties`, no code edit. Tested both ways by `SupportGateTest`
  (`:app:testDebugUnitTest --tests '*SupportGateTest'` plain, with `-PtmSupport=off`, and with
  `-PtmPlay=true`, where the flag is off and the merged manifest has no BILLING permission).
- **Store builds and their flags.** `-PtmFdroid=true` (F-Droid: no updater, no Cast, never VLC),
  `-PtmVlc=true` (libVLC and the other Android engines, off by default for every variant since
  2026-12-12; the player offers Auto, HW and SW without it),
  `-PtmPlay=true` (Google Play, built as an AAB: `./gradlew :app:bundleRelease -PtmPlay=true
  -PtmRequireMedia3ext=true -PtmVersionName=<v>`) and neither (GitHub, with its own updater);
  Play and F-Droid together fail the build. The Play build has `UPDATE_CHECK` false,
  `STORE_UPDATES` true (it marks the Play build), `SUPPORT_ENABLED` false (no support surface at all),
  `REQUEST_INSTALL_PACKAGES` removed
  (`app/src/play/AndroidManifest.xml`); no Play update library is linked (LG2) and `StoreUpdates` is `NoStoreUpdates`. No build has
  Play Billing or a purchase (never restored, see
  [distribution/play-console-setup.md](distribution/play-console-setup.md)). Check
  a build with `aapt2 dump badging` or `aapt2 dump xmltree --file AndroidManifest.xml` on the APK,
  or `bundletool dump manifest --bundle app-release.aab`: the Play one has no
  `REQUEST_INSTALL_PACKAGES` and `targetSdkVersion` 36; no build has `com.android.vending.BILLING`
  or a `com.android.billingclient` class (`ManifestCrashGuardsTest` holds the manifest side). `scripts/check-16kb.sh app/build/outputs/bundle/release/app-release.aab`
  covers the native libraries of the bundle. The Play tests need no flag: `PlayStoreUpdatesTest`
  runs the real class against `FakeAppUpdateManager` in a normal `:app:testDebugUnitTest`.
- **Local network permission (DLNA casting).** Verified 2026-11-15 against the Android developer
  docs, not assumed. From Android 17 (API 37) an app that **targets 37 or higher** needs the runtime
  permission `ACCESS_LOCAL_NETWORK` (group `NEARBY_DEVICES`, so a user who allowed Bluetooth nearby
  devices is not asked again) for any TCP connection and any UDP unicast, multicast or broadcast to
  or from the LAN: SSDP discovery, the description fetch, SOAP and the cast server all count, and a
  failure is a timeout (TCP) or `EPERM` (UDP). An app that targets **36 or lower** is granted it
  implicitly with `INTERNET`, and the docs say not to declare or request it there, so at `targetSdk`
  35 nothing is needed and nothing is asked. `NEARBY_WIFI_DEVICES` was only the Android 16 opt-in
  test switch (`RESTRICT_LOCAL_NETWORK`) and is deprecated; it is not what to request. Google's own
  way round it is the Cast output switcher or an `NsdManager` picker (mDNS only), neither of which
  covers DLNA's SSDP. Test with `adb shell am compat disable RESTRICT_LOCAL_NETWORK <package>`
  (Android 16 opt-in) or by targeting 37 on an Android 17 device.
  Before raising `targetSdk` to 37 (CP15/U30): add `<uses-permission
  android:name="android.permission.ACCESS_LOCAL_NETWORK" />` to the manifest. The request flow is
  already in the code behind the target check (`LocalNetworkPermission` in `app/.../cast/`: asked
  when the Cast picker opens, a denied answer says so in the picker and starts no search), so
  that line is the only change. The manifest holds `CHANGE_WIFI_MULTICAST_STATE` for SSDP.
  Sources: <https://developer.android.com/privacy-and-security/local-network-permission> and the
  `ACCESS_LOCAL_NETWORK` entry of
  <https://developer.android.com/reference/android/Manifest.permission#ACCESS_LOCAL_NETWORK>.
- **The FFmpeg extension is built from source** for releases: `scripts/build-media3ext.sh`
  builds nextlib-media3ext at its pinned commit with `scripts/media3ext/tmplayer-decoders.patch`
  (the extra FFmpeg decoders listed below, the container reader and the light video mode further
  down) into `build/media3ext/nextlib-media3ext-<version>-tm4.aar`, which `:app` uses when it is
  there.
  It needs NDK 25.2.9519653, CMake 3.22.1, meson, ninja and nasm, and about 8 minutes for the four ABIs with
  `JOBS=4` on a 12 thread machine (one ABI takes about 2 once FFmpeg's sources are cached; `TM_ABIS=armeabi-v7a` builds just that
  one into a `-partial-` AAR that `:app` never uses; `GRADLE_WORKERS` sets Gradle's workers apart
  from `JOBS`). Without the AAR a debug build takes nextlib from Maven Central (only its own
  decoders, no light mode) and says so; the release job and F-Droid's recipe pass
  `-PtmRequireMedia3ext=true`, which fails instead. A nextlib bump means checking that the patch
  still applies. Any change to the patch bumps `TM_REVISION` (`tm4` now), which renames the AAR
  and the corresponding source archive the release notes link (see RELEASING.md).
- **The decoders in the AAR** (tm3 and tm4; the list is `ENABLED_DECODERS` in the patch's `ffmpeg/setup.sh`,
  the single source the host test reads too). Nextlib's own: Vorbis, Opus, FLAC, ALAC, PCM A-law and
  mu-law, MP3, AMR-NB and WB, AAC, AC-3, E-AC-3, DTS, MLP, TrueHD, H.264, HEVC, MPEG-1 and 2 video,
  VP8, VP9 and AV1 (dav1d); tm1's MPEG-4 Part 2, DivX 3 (msmpeg4), VC-1 and Motion JPEG. tm3 adds:
  old video, MPEG-1 (explicit), WMV 1, 2 and 3, H.263 and H.263+, Sorenson/FLV, Theora, DV,
  SVQ1, SVQ3, VP6 and VP6F, RealVideo 1 to 4, Cinepak; exotic video, ProRes, FFV1, Huffyuv,
  FFVHuff, Ut Video, MJPEG-B; audio, WMA 1 and 2, WMA Pro, WMA Lossless, MP1, MP2, Cook,
  RealAudio 1.0 and 2.0 (`real_144`, `real_288`), QCELP, GSM and MS GSM, SIPR, ATRAC3 and
  ATRAC3+, Speex, WavPack, TTA, Monkey's Audio, Nellymoser, all 35 PCM kinds and 54 ADPCM kinds
  that are LGPL; and, folded into tm4 before its first release, G.723.1 and Siren (Vivo's sound). Left out: the eight ADPCM decoders and AHX that FFmpeg builds only with
  `--enable-gpl` (circus, ima_escape, ima_hvqm2, ima_hvqm4, ima_magix, ima_pda, n64, psxc), and the
  `*_at` decoders (Apple's AudioToolbox). The AAR stays LGPL v3: no `--enable-gpl`, nothing
  non-free. The build also has every FFmpeg parser nextlib enables (68), the demuxers of the
  container reader below (tm4; nextlib enabled all 367 and twelve network protocols, which tm4
  drops) and no encoder, muxer, protocol or filter. Media3's extractors name only some of these codecs, so
  `FfmpegLibrary` maps Media3's MIME types where they exist (MPEG-1 audio layers to mp1 and mp2,
  H.263, MS GSM) and takes every other decoder by the MIME type `video/x-ffmpeg-<decoder>` or
  `audio/x-ffmpeg-<decoder>` (the decoder's own name: `real_144`, `atrac3plus`, `g722`, `msmpeg4`
  differ from the configure names), with the container's extra data in the format's
  initialization data; the sample rate, channels, block size, bit rate, bits per coded sample,
  FourCC and picture size reach FFmpeg through `ffcodecparams.h`. The formats Media3's extractors
  read reach the new decoders by Media3's MIME types (MPEG-1, H.263, MP2, MS GSM); the rest come
  from the container reader below.
- **The container reader** (tm4, C2): libavformat behind a Media3 extractor
  (`app/.../player/demux/FfmpegExtractor`, added after every Media3 extractor by `FfmpegExtractors`,
  so it only gets a file none of them sniffs). Its demuxers (`ENABLED_DEMUXERS` in the patch's
  `ffmpeg/setup.sh`, `kDemuxers` in `ffdemux.h`): ASF/WMV/WMA, RealMedia and ivr, xWMA, DV, NUT,
  MXF, NSV, WTV, Monkey's Audio, TTA, WavPack, AIFF, AU, CAF, VOC, Wave64, Ogg (Theora), MPEG
  program streams (MPEG-1 system streams, which Media3's PsExtractor does not sniff; a VOB stays
  Media3's), SMJPEG and Vivo. No protocol is compiled and nested opens are refused: the bytes come
  from Media3's `ExtractorInput`, a read elsewhere being a reopen of `TdDataSource` at that byte.
  Streams keep Media3's MIME type where a device decoder or a receiver may take them (MPEG-2, H.264
  and HEVC in Annex B, AC-3, E-AC-3, DTS, TrueHD, MP1 to MP3) and are named by their FFmpeg
  decoder otherwise. libavformat.so is about 0.56 MB raw per ABI. AVI, FLV and Matroska files whose
  codec Media3 drops (WMV in AVI, RealVideo in Matroska) are still Media3's, without that track.
- **Host tests of the container reader**: `run-demux-tests.sh <dir>` (after `build-host-ffmpeg.sh`)
  makes a 6 s clip per container with the host's ffmpeg and runs the AAR's own `ffdemux.h` over it
  (`demuxtest.cpp`): the probe, every packet in range, the first packets of each stream decoded,
  a seek to the middle that reads a small part of the file and lands at or before the target, and
  12 damaged copies (cut, flipped, zeroed, random) that must not crash or hang. ivr, xWMA, NSV,
  Vivo, SMJPEG, APE and RealMedia with RealVideo 3/4 or Cook are untested (no host muxer or
  encoder).
- **Host tests of the decoders** run without a device: `scripts/media3ext/bench/build-host-ffmpeg.sh
  <dir>` builds the AAR's FFmpeg 9.0.1 for the host plus a reference `ffmpeg` of the same version,
  then `run-codec-tests.sh <dir>` makes a clip per decoder with the host's ffmpeg, decodes it the
  way the JNI glue sets a decoder up (`codectest.cpp` with the patch's own `ffcodecparams.h`) and
  compares the md5 with the reference's, then decodes the same clip eight times with its extra
  data and packets damaged (flipped, zeroed, cut, random) to show no decoder crashes or hangs on a
  bad file. It lists the decoders no clip could be made for (no host
  encoder: WMV 3, VP6, RealVideo 3 and 4, SVQ3, MJPEG-B, MP1, WMA Pro and Lossless, Cook, RealAudio
  2.0, QCELP, SIPR, ATRAC3, Monkey's Audio and most rare ADPCM and PCM kinds) as untested.
- **The light video mode** (HX2c) is for pictures the device decodes in software and cannot keep
  up with: `DeviceDecode` hands NextLib `DecodeJudge.wantsLightDecode` through
  `FfmpegLibrary.setLightVideoPolicy` (by reflection, so the Maven Central fallback still
  compiles), asked each time a video decoder is created. For those formats AV1 runs with dav1d's
  frame threads (frame delay 2) instead of `AV_CODEC_FLAG_LOW_DELAY`, film grain is exported
  instead of drawn, and frames go to the window as YV12 (a copy, or a rounded 10 to 8 bit shift
  with NEON, in `fflight.h`) instead of swscale's single-threaded RGBA conversion; a window that
  refuses YV12, and an emulator, gets RGBA after the same 8-bit step. A hardware decoder or a
  phone the table says keeps up sees no change. `adb logcat -s ffmpeg_jni` shows "light mode"
  when it is on; `adb shell setprop debug.tmplayer.av1_frame_delay 3` tries another frame delay
  on a device without a rebuild. `scripts/media3ext/bench/` times all of it on the host
  (`build-host-ffmpeg.sh`, then `run-bench.sh`), with no device or emulator.
- **media3 and NextLib versions are coupled**: `nextlib-media3ext` is published as
  `<media3-version>-<nextlib-version>`, and its FFmpeg renderers are built against that exact
  media3, so bumping one means bumping both to a pair that exists. A nextlib bump also changes
  the GPL corresponding source the release links to, which `release.yml` checks (see
  RELEASING.md), and a mediamp bump does the same for the desktop's mpv runtime.
- **Media3 1.11 sizes PCM AudioTrack buffers by one fixed length** and ignores the old floor and
  ceiling. The player asks for 1.5 s with `setTargetPcmBufferDurationUs` (the stutter fix for
  FFmpeg decoded tracks on the stick); a future media3 that renames that again has to keep it.
- **AGP 9 shrinks resources inside R8** (`android.r8.optimizedResourceShrinking`). Compared with
  AGP 8 the release APK carries about 360 fewer resource entries: library layouts, strings and
  PNG fallbacks that R8 finds no reference to (unused leanback widgets, density PNGs behind
  vectors, which minSdk 23 always uses). A resource looked up by name with `getIdentifier` in a
  release build would need a keep rule.
- **`org.json` belongs to `:core`'s jvm target only and must stay that way.** Android already
  ships `org.json` at runtime, and the Android side of `:core` compiles against that copy. Adding
  it to `commonMain` or to `:app` would ship a second copy of a library the platform already
  provides.
- **`:core` is Kotlin Multiplatform with three targets: android, jvm and js.** Its
  `commonMain` is read from `src/pureMain/kotlin` and must stay pure Kotlin, with no JDK and no
  TDLib, because the js target (the web player's rules, `:core:webRules`) compiles it too. What needs TDLib or the JDK goes in
  `jvmSharedMain` (`src/commonMain/kotlin`), shared by android and jvm only. It applies the Compose
  compiler plugin without drawing anything: that is what records its models as stable for the
  app's screens, as they were before they moved.

Cutting a release is a separate topic: see [RELEASING.md](RELEASING.md).
