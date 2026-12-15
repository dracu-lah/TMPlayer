# Google Play Console: the setup pack (T10c)

Written 2026-12-05 for the user, who does every step here: the console, the uploads, the
submission and the release are user-only (`~/.claude/CLAUDE.md`, publishing rules). Nothing in
this file has been done. The policy background is in [play.md](play.md); the build is in
[RELEASING.md](../RELEASING.md) ("The Google Play build"). Console menu names move around: where a
name here differs, search the console for the setting's name. Facts marked "check" were not
confirmed against the console on the day of writing.

## What the Play build sells (and what it does not)

- **Nothing is sold.** The Play build has no in-app products, no Play Billing and no donation link.
  Every feature is free in every build. The Supporter purchase was removed 2026-12-14 and stays
  removed; the support links (U1, 2026-12-15) exist in non-Play builds only and the Play build
  shows none, so the console needs no merchant setup and no products. Write no support line in
  any Play text.
- **Telegram's sponsored messages stay on for everyone.** The user once asked (2026-12-05) for a
  paid way to hide them. Telegram's API terms 3.3 say an app that shows channel
  content "must include support for official sponsored messages" and "may not interfere with this
  functionality", and <https://core.telegram.org/api/sponsored-messages> says apps that do not
  display them "will have to be disconnected". Hiding them is interfering, so
  that was never built (checked 2026-12-05). Telegram's own way to hide them is Telegram
  Premium, decided by Telegram's servers, not by TMPlayer.
- **Check:** no build has a billing library, a `com.android.vending.BILLING` permission, a
  Supporter row or a donation link (`ManifestCrashGuardsTest`).

## Order of work

The order is: account, app, first upload to internal testing, then testers.

### 1. Account and app (once)

1. Personal developer account (U07): the $25 fee and the identity check. Keep a second card for
   the fee. A personal account made after 2023-11-13 needs the closed test in step 6 before
   production opens.
2. **No payments profile is needed.** The app sells nothing, so skip Setup, Payments profile and
   Monetize.
3. Create app: name `TMPlayer` (never with "Telegram" in it), default language English (United
   States), App, Free. "Free" is true: nothing is sold.
4. **Play App Signing** is required for a new app that uploads AABs. Choose "Use Google-generated
   key" or upload the release key (U08 decides; using the GitHub release key keeps signatures the
   same, a Google key keeps the release key off Google's servers). The key in
   `keystore.properties` becomes the **upload key** either way. Keep the upload key's certificate
   SHA-256 for step 2 of the checks below.

### 2. Build and upload the first AAB to internal testing

```sh
export JAVA_HOME=$HOME/.jdks/jdk-21.0.12+8
./gradlew :app:bundleRelease -PtmPlay=true -PtmRequireMedia3ext=true -PtmVersionName=<v>
scripts/check-16kb.sh app/build/outputs/bundle/release/app-release.aab
bundletool dump manifest --bundle app/build/outputs/bundle/release/app-release.aab | grep -E 'targetSdkVersion|REQUEST_INSTALL_PACKAGES|vending.BILLING|AD_ID'
```

- The first builds the Play bundle (no GitHub updater, Play's In-App Updates). The second is the 16 KB page gate; it must print no `::error::`. The third must
  show `targetSdkVersion` 36, and no `com.android.vending.BILLING` and no `REQUEST_INSTALL_PACKAGES`.
  If `AD_ID` shows up, answer "Yes" to the advertising ID question in step 8 or remove it with a
  `tools:node="remove"` line in `app/src/play/AndroidManifest.xml` (TMPlayer itself never reads it).
- Console: Testing, Internal testing, Create new release, upload `app-release.aab`, release name
  `<v>`, notes from `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. Add an email
  list of testers (you, plus the licence testers of step 4) and open the opt-in link on each tester
  device.

### 3. In-app products: none

Create no product. If the console lists one from an earlier upload (`supporter`, `supporter_49`,
`supporter_99`, `supporter_199` or `supporter_499`), leave it inactive: no build declares the
BILLING permission or asks Play for it any more.

### 4. Licence testers

1. Setup (All apps), License testing: add the Google accounts that will test (the same Gmail
   accounts as the internal test list). Licence response: RESPOND_NORMALLY.
2. On a tester's device, signed in to Play with that account, install from the internal testing
   link (never by adb or from GitHub).
3. TV: install the internal test on a Google TV or Android TV with Play and check that the app
   opens, signs in and plays with the remote. Settings and About show no Supporter or donation row.

### 5. Store listing

- **Title:** `TMPlayer: Video Player for TV` (29 of 30). Never "Telegram" in the title (Telegram API terms 2.3).
  The words after the brand are the two Play search keywords that fit ("video player", "TV"); no
  emoji, no "best" or "free" claims in the title (Play metadata policy).
- **Short description (80):** `Video player for your Telegram chats on Android TV, phone and PC. Unofficial.`
- **Full description (4,000):** paste [play-full-description.txt](play-full-description.txt)
  (under 4,000 characters). It is the F-Droid master with the last paragraph but one rewritten for Play:
  the Telegram API statement (terms 2.2), every monetisation method (terms 3.1 and 3.2: only
  Telegram's sponsored messages), and no donation link of any kind. The last line keeps "unofficial ... not
  affiliated with Telegram" (terms 2.3 and 2.4).
- **Wording:** "video", never "film" or "movie"; no real titles, posters or channel names in the
  text, the screenshots or the feature graphic; demo content only (see [play.md](play.md), Don't dos).
- **Category:** Video players and editors. **Tags:** video player, media player.
- **ASO (2026-12-07):** Play ranks on the title, short and full description text, then on retention,
  Android vitals (crash and ANR rates), ratings and update cadence, so the text is only a part. The
  full description names the main phrase ("video player") in its first sentence and one heading, and
  once more for Android TV, never stuffed. Console-only items the user does: a short, localized
  listing for the languages the app has (the 22 locales are the user's), screenshots whose first two
  show the Android TV and phone player with demo content, a Listing experiment on the icon and first
  screenshot after 1,000 views, and answering reviews. Keywords change only with the truth: do not
  add a keyword the app cannot do.
- **Contact:** hello@tmplayer.org, website https://tmplayer.org, privacy policy
  https://tmplayer.org/privacy/.
- **Graphics:** the app's own icon (512 px), a 1024x500 feature graphic with no Telegram logo,
  phone screenshots and Android TV screenshots (TV needs a 1280x720 banner and TV screenshots to
  be offered on TVs; check Advanced settings, Form factors, Android TV opt-in).

### 6. Closed testing: 12 testers for 14 days (new personal accounts)

1. Testing, Closed testing, create a track, upload the same AAB (or a newer one).
2. Add at least 12 testers (collect more than 12 Google account emails from the channel first;
   anyone who leaves breaks the run of days). Each must opt in through the link and keep the app.
3. The 14 days count from when 12 testers are opted in, without a break. Check the console's
   count daily.
4. Then Production, Apply for production access, and answer the questions about the test.

### 7. App content (Policy, App content)

| Section | Answer |
| --- | --- |
| Privacy policy | https://tmplayer.org/privacy/ |
| App access | Restricted: a Telegram sign in, with a demo mode that needs no account. Paste the text under "App access text" below (play.md has the background). Required before the first review. |
| Ads | **Yes, contains ads.** Telegram's own sponsored messages show in public channels (Telegram API terms 3.3). TMPlayer has no ad SDK of its own. The store page then shows "Contains ads". |
| Content rating | IARC questionnaire, category "All other app types" (a utility, not a game or a social network). Answer: users can see content from other people (videos in Telegram chats and channels): Yes; users can interact or exchange content: Yes, through Telegram; shares the user's location: No; digital purchases: No; unrestricted internet access: No browser (Yes only if the questionnaire counts the YouTube trailer player). Expect a teen or higher rating. |
| Target audience | **18 and over** only. Not designed for children; nothing in the listing appeals to them. This keeps the app out of the Families policy. |
| News app | No. |
| Data safety | See step 8. |
| Government apps, financial features, health | No, none. |
| Foreground service permissions | Data sync (downloads) and media playback (background audio, DLNA cast): paste the two descriptions under "Foreground service declarations" below and add a short video of each (play.md). |
| Photo and video permissions | None requested (the app reads only its own and Telegram's files). `READ_EXTERNAL_STORAGE` (up to Android 12, the TV subtitle file browser) is not a photo and video permission declaration on Android 13 and later; answer the question if the console asks. |
| Advertising ID | No, unless the manifest check in step 2 showed `AD_ID`. |

#### App access text

Paste into App access, "All or some functionality is restricted", instruction name "Demo mode, no
account needed" (under 500 characters; this is 423):

```text
No account needed. On the first screen choose "Try a demo" under the sign in.
Phone: tap it. TV: Right, Right (to More), Down (Try a demo), OK.
Open "Open video samples": Big Buck Bunny, Sintel and Tears of Steel play (CC BY 3.0); other
cards are browse only. Download shows progress in the notification. Background audio: Settings,
Playback, Picture in picture off, play, press Home. Sign in on the banner leaves the demo.
```

#### Foreground service declarations

Policy, App content, Foreground service permissions. One description and one video each (record
the videos in the demo, as `play.md` says).

**Data sync** (`FOREGROUND_SERVICE_DATA_SYNC`):

```text
What the user does: taps Download on a video (in the demo, one of the three sample videos; in the
app, a video from their own Telegram chats) and may leave the app while it saves.
Why a foreground service: the file is copied to the device, which can take minutes. It must go on
when the user switches app or turns the screen off, and the system would otherwise stop it. The
service shows a notification with progress and a Cancel button, runs only while a download is
active, and stops when it ends, is cancelled, or Android reaches the time limit.
```

**Media playback** (`FOREGROUND_SERVICE_MEDIA_PLAYBACK`):

```text
What the user does: plays a video, then switches app, turns the screen off or uses picture in
picture, and keeps listening. A setting (Settings, Playback) controls it.
Why a foreground service: audio must keep playing when the activity is not visible. The service
holds the media session and shows a playback notification with play, pause and seek controls. It
runs only while something plays and stops when playback ends or the user closes it. The same
service type carries the optional DLNA cast to a TV on the user's network.
```

### 8. Data safety form

Must match the privacy page (`site/src/pages/privacy/index.astro`) and the real behaviour; recheck
both before every submission. "Collected" means it leaves the device.

- **Does the app collect or share any of the required user data types?** Yes (collected, not
  shared): the items below, each optional and sent only after the user agrees or presses a button.
- **Is all user data encrypted in transit?** Yes (HTTPS to Sentry and to TMPlayer's log inbox).
- **Can users request deletion?** Yes, by email to hello@tmplayer.org (the privacy page says how).
- **Data types:**

| Data type | Why it leaves the device | Optional | Purpose |
| --- | --- | --- | --- |
| App info and performance: Crash logs | Crash, ANR and native crash reports to Sentry, only with crash reporting on or one Send | Yes | Analytics (crash diagnosis) |
| App info and performance: Diagnostics | The device model, chipset, OS, memory class and, during a video, the decoder facts in a crash report; the "Send to developer" log report (device facts, decoders, the app log, playback sessions); the "could not play smoothly" report | Yes | Analytics, App functionality |
| App activity: Other user-generated content | "Report a problem" and "Request a feature" text, and "Tell the developer the right title" lines, only when the user presses Send or ticks the box | Yes | App functionality (support) |
| Photos and videos: Photos | Up to three screenshots attached to a problem report, only when the user attaches them | Yes | App functionality (support) |

- **Not collected:** personal info, financial info, location, contacts, messages, files, audio,
  calendar, device or other IDs, web history, search history.
- **Financial info / purchase history: not collected by the app.** The app sells nothing and
  has no billing library.
- **Processed ephemerally:** No (crash reports up to 90 days, uploads 30 days).
- **Telegram:** the session, chats and media go between the device and Telegram directly; the
  developer receives none of it, so it is not "collected" by the developer.
  The writes TMPlayer makes to Telegram (the opt in sync file in the user's own Saved Messages or
  private channel, the sign out backup, ending a session the user taps, telling Telegram which chat
  is open, and the sponsored message seen, tap and report signals) go to Telegram, never to the
  developer; the privacy page lists them under "What TMPlayer does to your Telegram" and
  `TelegramWritesPolicyTest` keeps the list closed. Do not describe the app as "read only" in any
  answer or text.
- **Demo mode (Google Play build): no change.** The demo fetches its three sample videos from a
  Cloudflare R2 public URL (`r2.dev`). That request carries an IP address and the request itself, no
  account data and nothing the user typed. It is the same kind
  of request as the update check, so no new data type is collected. The privacy page says so.
- **YouTube trailers:** loaded only when the viewer opens one; YouTube sees what an embedded player
  sees. Read the form's question on third party SDKs and embedded content before submitting
  ([play.md](play.md), Data safety after S1).

### 9. Trader status (EU Digital Services Act)

Since 2024 Play asks every developer whether they are a trader. The app sells nothing, so the
answer depends on whether the account is run as a business; check the console's own guidance
(Policy, Developer account, Trader status) before answering. A trader's verified address, phone
number and email show to users in the EU on the store page (a business address or a virtual
office avoids showing a home address).

### 10. Release to production (after step 6)

Production, Create new release, the same AAB, staged rollout (start at 20 percent), notes from the
changelog. Run the release cadence guard first (`gh release list --limit 10`,
`git tag --sort=-creatordate | head`): a Play rollout of a version already tagged needs no new tag.

## Checklist (tick in order)

- [ ] Developer account verified
- [ ] App created as `TMPlayer`, free, Play App Signing set, upload key noted
- [ ] AAB built with `-PtmPlay=true`, 16 KB check passed, manifest shows targetSdk 36 and no BILLING, no REQUEST_INSTALL_PACKAGES
- [ ] Internal testing release uploaded, testers opted in
- [ ] Licence testers added; the app opened on a phone and a TV with Play
- [ ] Store listing: title, short and full description (play-full-description.txt), graphics, TV banner
- [ ] App content: privacy URL, app access steps, ads Yes, content rating, target audience 18+, foreground service videos
- [ ] Data safety form filled as in step 8 and matching the privacy page
- [ ] Trader status answered
- [ ] Closed test: 12 testers opted in for 14 days in a row
- [ ] Production access granted, staged rollout started
