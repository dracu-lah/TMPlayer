# Google Play: what a listing would take

Used by **Phase G** in the working plan (CP34 to CP36, U26 to U29), which is set aside while the
budget is $0 (U03). Nothing is submitted. Facts checked on 2026-10-19; recheck the dated ones
before acting on them.

## Why the GitHub APK cannot go to Play as it is

- **The in-app updater.** Play's Device and Network Abuse policy forbids an app from Play updating
  itself any other way than through Play, and `REQUEST_INSTALL_PACKAGES` is a restricted
  permission that needs a declared core use. The Play build (`-PtmPlay=true`) drops both, as the
  F-Droid build already does for its store (`-PtmFdroid=true`): `BuildConfig.UPDATE_CHECK` is
  false, and `app/src/play/AndroidManifest.xml` removes the permission (T10a, done 2026-12-05).
  What it has instead is **Play In-App Updates** (`com.google.android.play:app-update` and
  `app-update-ktx` 2.1.0, only in this build): the same dot, pill and dialog, driven by Play.
  See "In-app updates" below.
- **Target API level.** Since 2026-08-31 new apps and updates on Play must target API 36 (Android
  16); an extension to 2026-11-01 can be asked for in the console. The TV-only floor (API 34) does
  not cover TMPlayer, which also ships to phones. The app targets 36 (`app/build.gradle.kts`, T10a:
  the player's Back already goes through the predictive back dispatcher, edge to edge was already
  on at 35, `docs/BUILDING.md` lists what Android 16 changes and what was checked).
  <https://developer.android.com/google/play/requirements/target-sdk>
- **Foreground service types.** `FOREGROUND_SERVICE_DATA_SYNC` (downloads) and
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (background audio) each need a declaration in the console
  with a short video of the feature.
- **An AAB.** Play takes an Android App Bundle, so the release job builds one beside the APKs.
- **libVLC, which no Play build carries since 2026-12-12** (PR2; off by default, `-PtmVlc=true` brings
  it back, see [libvlc-spike.md](libvlc-spike.md)). What follows applies only to a Play build made
  with the flag. 16 KB pages: met, every 64-bit `.so` in libvlc-all 3.7.8 has 16 KB LOAD alignment
  (Play requires it for apps targeting Android 15 and later since 2025-11-01,
  <https://developer.android.com/guide/practices/page-sizes>). Downloaded code: the library and
  its Lua scripts ship inside the bundle and nothing is fetched at run time, which the Device and
  Network Abuse policy allows (<https://support.google.com/googleplay/android-developer/answer/9888379>).
  Data safety: no change, libVLC sends nothing for a local file or a 127.0.0.1 stream. Size: the
  AAB gives each device one ABI, 20 to 24 MB more. Licence: the GPL source offer goes in the
  listing's description link and the release notes, as for NextLib.

## In-app updates

Play delivers every update of the Play build; the app only asks Play and shows the answer
(`StoreUpdates`, `PlayStoreUpdates`, docs/ARCHITECTURE.md, "Updates by store"). Checked against
<https://developer.android.com/guide/playcore/in-app-updates/kotlin-java> on 2026-12-05.

- **Flexible by default.** Update now opens Play's consent screen, Play downloads in the
  background (the dialog shows the progress and can be closed), then the dialog and the pill say
  **Restart to update**. A downloaded update asks once per launch.
- **Immediate only when it matters.** Priority 4 or 5 (`inAppUpdatePriority`, set through the Play
  Developer API, see docs/RELEASING.md) uses Play's blocking screen and cannot be skipped; it is
  resumed when the app comes back with one in progress, as Play's guide says. Priority 3 and above,
  or an update 3 days old on Play (`clientVersionStalenessDays`), opens the dialog by itself; a
  newer, low priority one only shows the dot.
- **Edge cases handled.** No Play on the device (a TV without it, a ROM without Play services):
  quiet, and not asked again that run, with a plain sentence from the Settings button. A copy Play
  did not install (adb or GitHub APK, `ERROR_APP_NOT_OWNED`): the same. The viewer says no or
  cancels the download: the offer comes back, no error. A download that fails: the error code and
  Try again, and Open in Google Play as the way out. An update already downloading is shown as
  such, never offered twice. Offline: the last known offer stays.
- **TV.** The dialog is the same card with the remote's buttons, first one focused, Right steps
  along (`StoreUpdateDialogTest`). Play's own consent screen on a TV is Play's: if it cannot open,
  Open in Google Play falls back to the store page. Check it on a TV with Play before the first
  release (the one thing machine tests cannot show).
- **Policy fit.** Updates go through Play, so no self updater, no `REQUEST_INSTALL_PACKAGES`, no
  download from outside Play. Data safety: the library talks to Play on the device and the app
  sends nothing to the developer; no change to the form.

## The account

- A personal developer account costs a one time $25 and an identity check (U07, which also covers
  Android developer verification for the GitHub APK).
- A personal account made after 2023-11-13 must run a closed test with at least 12 testers, opted
  in for the last 14 days without a break, before production opens.
  <https://support.google.com/googleplay/android-developer/answer/14151465>
- Data safety form: nothing collected by the developer; crash reports opt-in (Sentry); the
  Telegram session stays on the device. It must match `site/src/pages/privacy/`. What to fill in
  since S1 and S2 is in "Data safety after S1" below.
- Reviewers need to get in without a Telegram code, hence CP35's demo mode with openly licensed
  clips. Reviewer access is done: "Try a demo" under the sign in, the three Blender videos, and the
  texts to paste are in [play-console-setup.md](play-console-setup.md) (App access, steps 7 and 8).
- Three risks the demo leaves, to recheck before each submission: (1) the clips come from a public
  r2.dev URL, so a 404 or a rate limit at review time looks like a broken app (move to a custom
  domain if traffic grows); (2) the browse only cards must keep plain names, never real titles;
  (3) the mediaPlayback video must turn on background audio (on in the demo, off elsewhere).

## Lessons from another app's Play launch

Prav (a chat app) wrote up its launch: <https://vishnusanal.github.io/posts/publishing-prav-on-play-store>.
The app was finished, and it still took about six months. What applies here:

- **Plan in weeks, not days.** Most of the time went on the account, finding testers and the
  14 day test, not on code. The 14 days only start once 12 testers are opted in.
- **Line up the 12 testers first.** Collect their Google account emails (from the TMPlayer channel
  and community) before the build is ready, and ask for more than 12 since some drop out. Anyone
  who leaves resets the "without a break" count, so check the console's tester count daily.
- **Reviewer access is the usual first rejection.** Prav's first production submission was rejected
  for having no demo account. CP35's demo mode must be easy to find from the first screen, and the
  steps go in the console's "App access" section. Test it on a fresh install before submitting.
- **Script the foreground service videos early.** Prav lost time working out what to record. Data
  sync (downloads) and media playback each need a short clip; the demo mode content can be reused.
- **Decide personal or organization on purpose.** A personal account ties the app to one developer
  and shows their details publicly on the listing. An organization account avoids that but needs a
  DUNS number, which stalled Prav for weeks. Check what will be shown before U07.
- **Have a second card for the $25 fee.** Prav's card was blocked at payment.
- **Check which track counts.** Prav's post says an internal test unlocked production; the policy
  above says a closed test. Confirm in the console before starting the 14 days.

## How listings like this get removed

Other players for Telegram videos have left Play, none with a published reason: TMP (Telegram
Media Player), whose developer wrote that Google removed it "for an unknown reason", Telegram Video
Player (2024-08-25) and TelePlayer (2021-09-26). In 2015 Google removed Telegram+ under its
intellectual property and impersonation rules and restored it once it said it was unofficial.
What keeps TMPlayer clear of the same:

- **Name and look.** "TMPlayer" as the title, the app's own icon, and "unofficial, not affiliated
  with Telegram" in the description (Telegram API terms 2.3 and 2.4, see
  [telegram-apps.md](telegram-apps.md)).
- **What it is for.** A player for the videos already in your own chats. The listing, the
  screenshots and the reviewer's demo show only demo or openly licensed content, never a real
  title, and the wording rules in `AGENTS.md` (video, not film or movie) apply to every field.
- **Telegram's own restrictions.** TDLib hides posts restricted for the platform unless
  `ignore_platform_restrictions` is set, and `MediaMapper` skips any message with a restriction
  reason. Never set that option in a store build.
- **A way to report.** CP35's Report action for chats, since Play treats an app that shows other
  people's posts as user generated content.

## What the research found (2026-11-02)

No source states why TMP, Telegram Video Player or TelePlayer left Play; nothing public was found
beyond the TMP developer's own words. The documented cases of look-alike and player apps show the
likely routes:

- **Telegram+ (2015).** Removed for "intellectual property and impersonation" after Google asked
  for proof the client was authorized. Telegram said it had not asked for the removal. It came
  back with an all caps "unofficial" disclaimer and one feature cut at Telegram's request.
  <https://www.androidpolice.com/2015/03/03/telegram-from-the-former-dev-of-whatsapp-pulled-from-the-play-store-by-google-for-impersonation-of-telegram/>
- **Perfect Player (2019).** A pay-TV company's copyright complaint said the app let people watch
  its channels. The app ships with no playlists, yet it was removed until a counter-notice. A
  player with no content of its own is not safe from a complaint.
  <https://torrentfreak.com/google-play-removes-perfect-player-after-bogus-copyright-complaint-191019/>
- **Downloader (browser app).** Removed under the "Unauthorized Use of Copyrighted Content"
  policy after an infringement notice. <https://torrentfreak.com/?p=235348>
- **Pirate Bay front ends (2014).** Pulled with no notice and no chance to fix, appeals refused,
  policy strikes on the accounts. Too many strikes end the developer account.
- **User generated content.** An app that shows other people's posts must let users report and
  block content and users, and moderate it. <https://support.google.com/googleplay/android-developer/answer/9876937>

So the three routes are: look-alike or impersonation, a copyright complaint about what the app can
play, and the user generated content rules. A removal can also come without a stated reason.

## Don't dos

- **Don't use Telegram's name, logo or colours as the app's identity.** Title "TMPlayer", own
  icon, and "unofficial, not affiliated with Telegram" in the first line of the description.
- **Don't show real titles, posters or channel names** in the listing, screenshots, the demo or
  the reviewer notes. Demo clips only, openly licensed.
- **Don't say "watch movies", "free movies", "stream any film" or "uploader"**, in any field or
  language. A player for the videos already in your own chats, nothing more.
- **Don't ship or link content.** No built-in channel list, no search that finds public channels
  for the viewer, no link to a channel that carries copyrighted video. Perfect Player shows an
  empty player still gets a complaint.
- **Don't set `ignore_platform_restrictions`** and don't remove the `MediaMapper` restriction
  skip in the Play build.
- **Don't keep the updater, `REQUEST_INSTALL_PACKAGES`, donation or sponsor links** in the Play
  flavor (the updater and the permission are gone since T10a: a check is `bundletool dump manifest`). Play policy bans self updates and outside payment prompts.
  Build it with `-PtmPlay=true`: `BuildConfig.SUPPORT_LINKS` goes false, which removes the support
  window (Buy Me a Coffee and UPI cards), the Settings and About rows and the reminder (D1,
  `design/redesign/support-cards.md`). Amazon and F-Droid keep them: voluntary, unlock nothing.
- **Don't sell anything but the Supporter thank-you, and never let it hide Telegram's
  sponsored messages** (T10b, 2026-12-05). Telegram's API terms 3.3: an app showing channels "may
  not interfere" with sponsored messages; the sponsored messages page says apps that do not show
  them get disconnected. The sponsor steps (`supporter_49` to `supporter_499`, consumable) and
  the grandfathered `supporter` (Play Billing in the Play build only) give a thank-you and a
  badge, nothing else. The console steps, the Data safety
  answers and the checklist are in [play-console-setup.md](play-console-setup.md).
- **Don't submit without reviewer access.** The demo mode is found from the first screen and the
  steps are in "App access". Test it on a fresh install.
- **Don't skip Report and Block.** Chats and their videos get a Report action and a hide option
  before the first submission.
- **Don't let the Data safety form drift** from the privacy page or the real behaviour (Sentry is
  opt in, the Telegram session stays on the device).
- **Don't change the foreground service types or permissions** after approval without a new
  declaration and video. `READ_EXTERNAL_STORAGE` (up to Android 12 only) is declared for the TV
  subtitle file browser, asked at the press of "Allow access to files" and never at launch; it needs
  no declaration form. Never add `MANAGE_EXTERNAL_STORAGE`: it is for file managers and backup tools.
- **Don't ignore a complaint.** Reply within the stated days, with a counter-notice if the claim is
  wrong. Don't upload a second listing or a second account to get around a removal: that
  endangers the whole developer account.
- **Don't let strikes pile up.** After any warning, fix the cause in the next update before it
  repeats.
- **Don't test with a real account in a recording.** Videos and screenshots use a throwaway
  account with demo chats.
- **Don't let a release silently change the store build.** Every Play update re-reads this list
  and the Telegram terms check in [telegram-apps.md](telegram-apps.md).

## Data safety after S1 (2026-11-15)

What the form says once crash reports are asked at first run (S1) and carry the player's tags
(S2). Not legal advice; check it against the privacy page before every submission.

- **Does the app collect or share user data?** Yes, collected: crash reports leave the device for
  Sentry, which processes them for the developer. Sentry is a service provider, so nothing is
  "shared".
- **Data types:** App info and performance, **Crash logs** (the stack trace) and **Diagnostics**
  (app and OS version, device model, chipset, and during a video the engine, decoder, codec, size
  class and stutter verdict). Nothing else: no personal info, no device or other IDs (the
  installation ID is removed), no location, no app activity, no files.
- **Collection is optional:** yes. Off until the user answers Yes (setup, first-run card, Settings,
  or Send on one crash).
- **Processed ephemerally:** no, kept up to 90 days.
- **Purpose:** Analytics (crash diagnosis) only. Not advertising, not personalisation.
- **Encrypted in transit:** yes (HTTPS to Sentry).
- **Deletion:** users can ask by email (hello@tmplayer.org), as the privacy page says.
- If the opt-out default in [crash-consent.md](crash-consent.md) is ever turned on, "optional"
  still holds, but the form and the privacy page change together, in the same release.
- **Trailers (2026-11-17):** a trailer plays in YouTube's own embedded player
  (youtube-nocookie.com) in a WebView, loaded only after the viewer opens one; the developer
  receives nothing from it. YouTube sees the device's IP address and the video id like any
  embedded player, and sets its own cookies. The privacy page says so (Services TMPlayer
  contacts, YouTube). Not checked against Play's wording for embedded third party content: read
  the form's questions on third party data collection before the next submission.

## Developer verification (also for the GitHub APK)

Since 2026-09-30 certified Android devices in Brazil, Indonesia, Singapore and Thailand install
only apps from registered developers, and Google plans the same everywhere in 2027. Unregistered
apps still install through adb or an advanced flow, which most people will not use. Registering
`com.tmplayer` and the release key (U07, U08, CP15) keeps the GitHub, Obtainium and site downloads
working, Play or no Play. The Play build itself is `org.tmplayer` (`-PtmPlay=true`), because
`com.tmplayer` is taken on Play; if registration refuses `com.tmplayer` for the same reason, the
GitHub build has to move to `org.tmplayer` too, and installed copies then need a reinstall (open,
2026-12-10).
<https://android-developers.googleblog.com/2026/06/android-developer-verification.html>
