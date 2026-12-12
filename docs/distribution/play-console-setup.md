# Google Play Console: the setup pack (T10c)

Written 2026-12-05 for the user, who does every step here: the console, the uploads, the
submission and the release are user-only (`~/.claude/CLAUDE.md`, publishing rules). Nothing in
this file has been done. The policy background is in [play.md](play.md); the build is in
[RELEASING.md](../RELEASING.md) ("The Google Play build"). Console menu names move around: where a
name here differs, search the console for the setting's name. Facts marked "check" were not
confirmed against the console on the day of writing.

## What the Play build sells (and what it does not)

- **Four sponsor steps and one grandfathered product** (S5, owner 2026-12-07): `supporter_49`,
  `supporter_99`, `supporter_199` and `supporter_499` are one-time products the app consumes, so a
  Supporter can give again any number of times; `supporter`, the earlier one-time product, is kept
  only so whoever bought it keeps the badge (the app restores it and never sells it again). None
  of them locks anything: every feature stays free in every build. A buyer gets a thank-you screen
  and a small Supporter badge on their profile and in About. The prices are Play's: the app shows
  Play's own formatted price in the buyer's currency for each step and has no price in code.
- **Telegram's sponsored messages stay on for everyone, Supporters included.** The user asked
  (2026-12-05) for Supporter to hide them. Telegram's API terms 3.3 say an app that shows channel
  content "must include support for official sponsored messages" and "may not interfere with this
  functionality", and <https://core.telegram.org/api/sponsored-messages> says apps that do not
  display them "will have to be disconnected". Hiding them for a payment to us is interfering, so
  that part was not built (checked 2026-12-05). Telegram's own way to hide them is Telegram
  Premium, decided by Telegram's servers, not by TMPlayer.
- **Nothing to buy anywhere else.** The GitHub, F-Droid and preview builds have no billing
  library, no `com.android.vending.BILLING` permission and no Supporter row
  (`ManifestCrashGuardsTest`); their Buy Me a Coffee and UPI support stays as it is. The Play build
  has no donation links (`SUPPORT_LINKS` false).

## Order of work

The console only lets you create an in-app product once a build that declares the BILLING
permission is uploaded to a track, so the order is: account, app, first upload to internal
testing, then the product, then testers.

### 1. Account and app (once)

1. Personal developer account (U07): the $25 fee and the identity check. Keep a second card for
   the fee. A personal account made after 2023-11-13 needs the closed test in step 6 before
   production opens.
2. **Payments profile.** Selling the Supporter product needs a merchant (payments) profile linked
   to the developer account: Setup, Payments profile. Add the bank account for payouts and the tax
   details it asks for (for India: PAN; GST only if registered). Check: the console asks for this
   the first time you open Monetize, Products.
3. Create app: name `TMPlayer` (never with "Telegram" in it), default language English (United
   States), App, Free. "Free" stays true: an app with in-app products is still a free app.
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

- The first builds the Play bundle (no GitHub updater, no support links, Play's In-App Updates and
  Play Billing). The second is the 16 KB page gate; it must print no `::error::`. The third must
  show `targetSdkVersion` 36 and `com.android.vending.BILLING`, and no `REQUEST_INSTALL_PACKAGES`.
  If `AD_ID` shows up, answer "Yes" to the advertising ID question in step 8 or remove it with a
  `tools:node="remove"` line in `app/src/play/AndroidManifest.xml` (TMPlayer itself never reads it).
- Console: Testing, Internal testing, Create new release, upload `app-release.aab`, release name
  `<v>`, notes from `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. Add an email
  list of testers (you, plus the licence testers of step 4) and open the opt-in link on each tester
  device.

### 3. Create the sponsor products

Monetize with Play, Products, One-time products, Create one-time product, once for each row. The
ids are permanent: Play never lets an id be used again, and the app asks for exactly these.

| Product ID | Name | Kind in the app | India price |
| --- | --- | --- | --- |
| `supporter_49` | `Sponsor TMPlayer` | consumable step | ₹49, if the console allows it (see the floor below) |
| `supporter_99` | `Sponsor TMPlayer` | consumable step, the default on the slider | ₹99 |
| `supporter_199` | `Sponsor TMPlayer` | consumable step | ₹199 |
| `supporter_499` | `Sponsor TMPlayer` | consumable step | ₹499 |
| `supporter` | `Supporter` | grandfathered, non-consumable, never sold again | leave as it is |

For each of the four steps (the name carries no amount: Play's sheet shows its own price in the
buyer's currency beside it, and outside India that is not a rupee number):

| Field | Value |
| --- | --- |
| Description | `A one-time thank you to the developer. Nothing is locked: every feature stays free. You get a small Supporter badge.` |
| Tax and compliance | Digital content, not a subscription; leave "this is a donation" unticked unless the console's category list has an exact fit (check) |
| Purchase option | One "Buy" option, no limited quantity. The console has no consumable switch: the app makes a step consumable by consuming it after the thank-you screen, which is what lets the same step be bought again |
| Base price | Set it in INR as in the table and let Play convert the rest |
| Other countries | Review Play's converted prices once; round the large markets if you like. Outside India the app shows Play's local price for each step |

- **INR floor (check, not verified):** Play has a lowest price per country. When the console
  refuses ₹49 for India, set `supporter_49` to the lowest price it allows, or leave it inactive:
  the app then shows that step as not offered and keeps the others.
- **The legacy `supporter`:** if it was created and sold before, keep it as it is: the app still
  restores it on every start and after a reinstall, and a refund of it removes the badge. If it
  was never created, do not create it now.
- **What a consumed step means:** Play stops listing a consumed purchase, so the badge from a step
  is a record on that device only. It does not come back after a reinstall or on another device,
  and a refund of a step cannot be seen by the app (nothing is locked, so nothing needs taking
  back). Only `supporter` restores.

Then **Activate** the purchase option and the product. A product that is not active is answered as
"not offered": a step without a price is drawn as not offered, and with no step offered (and the
account not yet a Supporter) the app hides the Supporter row in Settings, Settings search and About,
and shows it again as soon as a later ask finds a price. Network and service problems keep the row
with Retry.

Wording rules for the name and description (and any promo): "thank you", "one-time", "nothing is
locked"; never "premium", "unlock", "ad-free", "remove ads", "limited", or a countdown. No word
about UPI, GPay, Buy Me a Coffee or any outside way to pay anywhere in the Play build or its
listing: Play allows only its own billing for this.

### 4. Licence testers and test cards

1. Setup (All apps), License testing: add the Google accounts that will test (the same Gmail
   accounts as the internal test list). Licence response: RESPOND_NORMALLY.
2. On a tester's device, signed in to Play with that account, install from the internal testing
   link (never by adb or from GitHub: a copy not installed by Play cannot buy).
3. Play's purchase sheet then offers test cards instead of real payment:
   - **Test card, always approves**: the Supporter row turns into "Supporter: thank you", the
     thank-you screen opens once, the badge shows in Settings (Account) and About.
   - **Test card, always declines**: the row says Google Play could not finish the purchase and
     that nothing was charged.
   - **Slow test card, approves after a few minutes**: the row says "Waiting for payment" and
     grants nothing; when Play approves, the row turns into the Supporter state (the thank-you
     opens if TMPlayer is open on Settings).
   - **Slow test card, declines after a few minutes**: back to the price.
4. Give twice: buy the same step again after the thank-you closed; Play's sheet opens again (the
   first purchase was consumed). Close the app while the thank-you is open, start it again: no
   second thank-you, and the step can be bought again.
5. Refund test: Order management (in the console), find the test order, Refund, tick "Remove
   entitlement". For the legacy `supporter`, the badge goes on the next start or return to the
   app. For a step, the badge stays (a consumed purchase cannot be checked).
6. Test purchases are free and Play cancels them after a few minutes to days; buy again after
   that, or refund as above to test again sooner.
7. TV: install the internal test on a Google TV or Android TV with Play, press the Supporter row
   with OK, and check that Play's sheet works with the remote. A TV without Play never shows the row.

No emulator purchase is possible without a Google account signed in to the Play Store app in the
image, so none of this was run by Claude; the app's states are covered by `SupporterBillingTest`
(core, FakeBilling) and `SupporterSettingsTest` (app).

### 5. Store listing

- **Title:** `TMPlayer: Video Player for TV` (29 of 30). Never "Telegram" in the title (Telegram API terms 2.3).
  The words after the brand are the two Play search keywords that fit ("video player", "TV"); no
  emoji, no "best" or "free" claims in the title (Play metadata policy).
- **Short description (80):** `Video player for your Telegram chats on Android TV, phone and PC. Unofficial.`
- **Full description (4,000):** paste [play-full-description.txt](play-full-description.txt)
  (3,990 characters). It is the F-Droid master with the last paragraph but one rewritten for Play:
  the Telegram API statement (terms 2.2), every monetisation method (terms 3.1 and 3.2: the
  optional one-time Supporter purchase, and Telegram's sponsored messages), and no Buy Me a
  Coffee or UPI link (Play bans outside payment prompts). The last line keeps "unofficial ... not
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
| Content rating | IARC questionnaire, category "All other app types" (a utility, not a game or a social network). Answer: users can see content from other people (videos in Telegram chats and channels): Yes; users can interact or exchange content: Yes, through Telegram; shares the user's location: No; digital purchases: Yes (the optional Supporter product); unrestricted internet access: No browser (Yes only if the questionnaire counts the YouTube trailer player). Expect a teen or higher rating. |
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
- **Financial info / purchase history: not collected by the app.** Google Play takes the payment
  and keeps the purchase; TMPlayer asks Play on the device which sponsor products this account
  holds and keeps only a local record (the legacy purchase owned, a step given, pending, when Play
  last said so, the date the badge started) in its private storage,
  out of every backup, never sent anywhere. Play's own handling of payments is Google's, under
  Google's privacy policy; check the form's help text on Play Billing when you fill it in.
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

Since 2024 Play asks every developer whether they are a trader. Selling an in-app product is a
commercial activity, so the honest answer for the Play build is most likely **trader**, which
shows a verified address, phone number and email to users in the EU on the store page. Declaring
non-trader while selling the Supporter product is risky. Decide with this in mind (a business
address or a virtual office avoids showing a home address); check the console's own guidance
(Policy, Developer account, Trader status) before answering.

### 10. Release to production (after step 6)

Production, Create new release, the same AAB, staged rollout (start at 20 percent), notes from the
changelog. Run the release cadence guard first (`gh release list --limit 10`,
`git tag --sort=-creatordate | head`): a Play rollout of a version already tagged needs no new tag.

## Checklist (tick in order)

- [ ] Developer account verified, payments profile and tax details done
- [ ] App created as `TMPlayer`, free, Play App Signing set, upload key noted
- [ ] AAB built with `-PtmPlay=true`, 16 KB check passed, manifest shows BILLING, targetSdk 36, no REQUEST_INSTALL_PACKAGES
- [ ] Internal testing release uploaded, testers opted in
- [ ] One-time products `supporter_49`, `supporter_99`, `supporter_199`, `supporter_499` created with the names and description above, INR floor checked, India prices set, activated; `supporter` left as it is
- [ ] Licence testers added; approve, decline, slow approve and refund tested on a phone
- [ ] Supporter row and Play's sheet tested on a TV with Play by remote
- [ ] A device or TV without Play shows no Supporter row and no error
- [ ] While no product is active (before step 3 is done) the Supporter row is hidden, not shown as "not offering"
- [ ] Store listing: title, short and full description (play-full-description.txt), graphics, TV banner
- [ ] App content: privacy URL, app access steps, ads Yes, content rating, target audience 18+, foreground service videos
- [ ] Data safety form filled as in step 8 and matching the privacy page
- [ ] Trader status answered
- [ ] Closed test: 12 testers opted in for 14 days in a row
- [ ] Production access granted, staged rollout started
