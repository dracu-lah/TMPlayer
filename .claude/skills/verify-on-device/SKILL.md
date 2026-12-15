---
name: verify-on-device
description: Use to see a TMPlayer change working on a real device: install the debug build, open it and take a screenshot on the phone, the Mi TV or the desktop AppImage. Not for unit tests.
---

Drive the app the way a user does and look at the result. Commands come from `docs/BUILDING.md`; check there if a flag changed. Devices: phone `387acac9`, Mi TV `10.27.27.34:5555` (connect first), desktop AppImage on this machine. Another worker may hold a device: run `adb devices` and `ps` first, and skip a device that is busy.

Build only what you need, in the background (`run_in_background`), own Gradle daemon (`-Dorg.gradle.daemon.registry.base=/tmp/claude-1000/gdr-<name>`), after `free -g` (7 GB free) and `uptime` (load under 8). If it fails, use the `gradle-failure` skill, never paste the log.

## Android phone or TV

```zsh
DEV=387acac9                     # TV: DEV=10.27.27.34:5555; adb connect $DEV first
./gradlew assembleDebug          # APK under app/build/outputs/apk/debug/ (pick the arm64 or universal one)
adb -s $DEV install -r <apk>
adb -s $DEV shell cmd package compile -m verify -f com.tmplayer   # TV, before timing a cold start: debug installs run from the APK (cold start about 30 s without this, about 12 s with it)
adb -s $DEV shell am start -n com.tmplayer/.MainActivity
sleep 4; adb -s $DEV exec-out screencap -p >| /tmp/claude-1000/shot-$DEV.png
```

- The package is `com.tmplayer` (`org.tmplayer` for a Play build, `com.tmplayer.test` for the test flavour; `-PtmApplicationId=<id>` overrides).
- Read the PNG with the Read tool. Check `adb -s $DEV logcat -d -s AndroidRuntime | tail -20` for a crash.
- TV: move with `adb -s $DEV shell input keyevent KEYCODE_DPAD_RIGHT|DOWN|CENTER|BACK`, screenshot after each step. Which key does what: `docs/agents/tv-keys.md`.
- Phone: `adb -s $DEV shell input tap X Y` or `swipe`. The screen must be unlocked; if it is not, stop and tell the user.
- Sign in needs the user (code or QR): never type credentials.

## Desktop AppImage

```zsh
./gradlew :desktop:createReleaseDistributable      # folder under desktop/build/compose/binaries/main-release/
# or use an existing build: desktop/build/compose/binaries/TMPlayer.AppImage
swaymsg 'workspace number 9'; <AppImage or folder launcher> &    # note the PID
sleep 6; grim -o <output> /tmp/claude-1000/shot-desktop.png      # or: swaymsg -t get_outputs for the name
```

Stop the app by its PID when done (never `pkill -f`). Report what you saw, one line per device, and the screenshot paths.
