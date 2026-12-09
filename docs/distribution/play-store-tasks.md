# Play Store Roadmap and Tasks

Work split between the developer (console, legal, tester management) and Claude or other contributors (code, CI, demo fixtures, localized listings).

## 1. Developer tasks (Console and account)

These tasks must be done in Google Play Console by the account owner:
- [ ] Create the app `TMPlayer: Video Player for TV` in the console.
- [ ] Upload `app/build/outputs/bundle/release/app-release.aab` to Internal Testing.
- [ ] Set up Merchant Account and Payments Profile for supporter purchases.
- [ ] Create consumable in-app products: `supporter_49`, `supporter_99`, `supporter_199`, `supporter_499`.
- [ ] Add license testers for testing Play Billing without real charges.
- [ ] Fill App Content questionnaires: Data Safety, Ads (Yes), Target Audience (18+), Content Rating (IARC), EU Trader status.
- [ ] Create Closed Testing track and invite 15 to 20 testers.
- [ ] Maintain 12 active opted-in testers for 14 continuous days.
- [ ] Request Production access after 14 days and start a staged rollout.

## 2. Engineering tasks for Claude and future contributors

Tasks that can be implemented and automated in the repository:

### Task A: Demo mode for store reviewers (CP35)
- Reviewers often reject apps that require a phone number or SMS verification.
- Connect the promo catalog (`PromoCatalog.kt`) to an optional "Reviewer Demo Mode" button on `LoginScreen.kt` for the Play flavor (`-PtmPlay=true`).
- When activated, load demo channels and openly licensed video clips without requiring TDLib or Telegram authentication.
- Add UI tests verifying demo mode activates and plays video offline.

### Task B: Foreground service video captures
- Google requires video demonstrations for both declared foreground services:
  1. Data sync: screen recording showing a download started, app minimized, and progress continuing in system notification shade.
  2. Media playback: screen recording showing video playback transitioning to background audio or Picture-in-Picture.
- Script headless emulator screen recording using `adb shell screenrecord` with promo build fixtures.
- Store the recorded clips in `docs/distribution/review-videos/` ready for upload.

### Task C: Fastlane Supply automation
- Set up automated metadata and bundle uploading via Google Play Developer API.
- Create Fastlane Supply configuration pointing to `fastlane/metadata/android/`.
- Add a script or task in `scripts/` to upload release notes and AABs automatically once the user generates a service account key.

### Task D: Store listing localization
- Translate `title.txt`, `short_description.txt`, and `play-full-description.txt` into the other 21 languages TMPlayer supports.
- Place translations into `fastlane/metadata/android/<locale>/` following Fastlane structure.
- Ensure wording rules are preserved in every language: use "video" (never film or movie), no piracy or unapproved terms.

### Task E: In-App Updates verification test
- Write an automated or robolectric test verifying `PlayStoreUpdates` behaves correctly under all states:
  - Flexible download in progress.
  - Download completed (triggers "Restart to update" dialog).
  - Immediate update required (priority 4 or 5).
  - Staleness threshold reached.
  - Failure cases: no network, app not owned by Play, or Play Services unavailable.

## 3. Tasks during the 14-day closed test

- Monitor Android Vitals in the console daily: crash rate must stay below 1.09 percent and ANR rate below 0.47 percent.
- Check active tester count: ensure at least 12 testers remain opted in every single day.
- Collect and resolve bug reports from closed testers on Android TV and mobile devices.
