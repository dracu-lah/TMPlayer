# TMPlayer for iPhone and iPad: changes

Every iOS and iPadOS release of TMPlayer, newest first. A version's section is the text of its
GitHub release and of its entry in the AltStore source, so it is written for the people who use the
app: what changed for them, in plain words. The release stops if its section is missing or empty
(`iosApp/release/altstore_source.py notes`).

<!--
A section starts with "## <version>", or "## <version> build <n>" for an iOS-only fix, and may
add the date in brackets, for example:

## 1.28.5 build 2 (2026-11-20)

- What the fix changes, in plain words.

A test version, tagged apple-v1.28.6-beta.1, has "## 1.28.6-beta.1" and is a pre-release only (docs/IOS.md, "Test versions").

The version and build are the ones the tag names: apple-v1.28.5 releases 1.28.5, build 1, and
apple-v1.28.5-2 its build 2. docs/IOS.md, "Releasing", has the rest.
-->

## 1.29.18 (2027-01-01)

- Episodes named with the number first and a year now form one show
- A decade such as 1970s stays in the title instead of being read as the year

## 1.29.17 (2027-01-01)

- Home can show new releases from your own chats first, in a row of their own. Hide it or move it in Edit Home
- Recently added has filters: New releases, Unwatched, shows or single videos, chat and more, and can be sorted by release date
- Two whole videos named as parts now play one after the other
- Subtitles stay clear of the player's controls
- Settings have a clearer look: filled buttons for the chosen option, and related settings grouped together
- Reduce blur is now a setting of its own, and Fast mode shows its choices in words
- Menus, sheets and downloaded episodes are grouped into cards, and running times no longer shift sideways
- Titles and posters from Spain when the app is in Spanish and your device is set to Spain, or by choice in Settings
- Choosing which lists to keep on a device takes fewer words, with clear buttons
- What the labels mean is now behind an info button
- A saved place past the end of a video starts it from the beginning
- Many smaller fixes

## 1.29.15 (2026-12-31)

- Home has new rows you can add: My channels, your Telegram folders, Watch later, Unwatched videos and New episodes. Edit Home adds, removes, renames and reorders them
- Telegram folders open as their own page, with search and a choice of icon
- Browse your own videos by year and genre, or let Pick one for me choose
- Search finds videos the app has already listed at once, even offline
- Search shows videos from your own chats; online titles are now off unless you turn them on
- Choose how the Chats tab behaves: shown, asking for your PIN, or hidden
- Forgot a profile PIN? You can reset it with your Telegram two-step password, after the PIN was entered once in this version with two-step verification on
- Hold a video to select several and mark them watched or unwatched
- Hide watched videos on Home
- One video in several copies gets one card, grouped by quality, and you can join or split cards
- Series show seasons and episodes with the missing ones marked, and you can download a whole season
- Better reading of video names, seasons and episodes in many languages, and better posters
- A downloaded video brings the subtitle from its chat along, so it shows offline
- A subtitle you picked from a chat comes back the next time you play the video
- Option to show subtitles for a moment after you jump back
- Settings: Reduce animations, Fast mode for slower devices, and a choice of card shape
- Keeping your place across devices is quicker, and finished or removed videos stay away
- A new app icon, fewer words and clearer menus, and many smaller fixes

## 1.29.3 build 3 (2026-12-17)

- A refreshed look across the app
- Settings with solid colour tiles, sliders for choices, a search that marks what it found, and a red Sign out
- Search your chats
- RAR video sets play
- Sign-in waits for Telegram instead of timing out, and chats retry quietly before showing an error
- Faster app start and smoother seek thumbnails
- A new app icon

## 1.28.6-beta.1

A test version for people trying TMPlayer before the release. It is the same app, so the release installs over it. What is new since 1.28.5:

- Skip intro, recap, credits and preview from one Skip button, from the file's chapters, online lists and your own marks, and you can mark an intro yourself
- Quiet loud scenes: a switch in the player that holds loud parts back and makes dialogue clearer
- While streaming: choose Keep video or Save space, and TMPlayer offers Save space when a video does not fit
- On mobile data: one answer (Ask first, Never or Allow) replaces the Wi-Fi only and Save mobile data switches
- Keep my place on all my devices: one small file in your own Saved Messages carries where you stopped, bookmarks, lists and corrections
- Offline: Home shows what is already on this device, with a Needs internet cover on the rest
- Series: Specials, whole seasons in one file, a note for episodes not in your chats yet, Find in other chats and Only mine
- Subtitles: Size and Position now apply to styled (ASS) tracks
- When a picture looks wrong, the player tries another way to show it and keeps the last minute for Send logs
- Choose chats asks Which chats have your videos? and no longer counts videos
- Hide small clips under a size you choose
- Buttons, switches and menu rows are named and at least 48 pt, and large text no longer cuts words

## 1.29.0 (2026-11-26)

- Add more than one Telegram account and switch between them, each with its own library, history and settings, and an optional PIN for a profile
- A hidden or PIN-locked profile stays private: the app switcher shows a cover instead of your video, and Now Playing shows only the app's name
- AirPlay and Picture in picture for MP4 and MOV files, from the player's More panel
- Trailers play in a sheet inside the app, with Close and Watch on YouTube
- A Downloads tab: one list, a storage page, and a question before a running download is cancelled
- Search shows what it is doing at every step, has one clear button, and a result with progress has a Resume button
- Skip intro, recap, credits and preview from one Skip button, from the file's chapters, online lists and your own marks, and you can mark an intro yourself
- Quiet loud scenes: a switch in the player that holds loud parts back and makes dialogue clearer
- Audio and subtitle languages are an ordered list: the first match wins
- While streaming: choose Keep video or Save space, and TMPlayer offers Save space when a video does not fit
- On mobile data: one answer (Ask first, Never or Allow) replaces the Wi-Fi only and Save mobile data switches
- Keep my place on all my devices: one small file in your own Saved Messages carries where you stopped, bookmarks, lists and corrections. The switch is called Sync across my devices everywhere
- Offline: Home shows what is already on this device, with a Needs internet cover on the rest
- Series: Specials, whole seasons in one file, a note for episodes not in your chats yet, Find in other chats and Only mine
- The player's Episodes list is a sheet with 16:9 pictures and a Next up card
- Subtitles: Size and Position now apply to styled (ASS) tracks
- When a picture looks wrong, the player tries another way to show it and keeps the last minute for Send logs
- Choose chats asks Which chats have your videos? and no longer counts videos
- Hide small clips under a size you choose
- Settings, About and Downloads keep a fixed top bar, the bottom bar is more compact, and large text no longer cuts words
- Home no longer says Get your first video while a slow account is still loading

## History: TMPlayer for Apple

The port started from TMPlayer for Apple by Pietro Giuseppe D'Amico
(github.com/Killua99x/TMPlayer-for-apple, GPL-3.0), released there under the bundle identifier
io.github.killua99x.tmplayer. Its changes, as it published them, are kept below for the record;
docs/IOS.md, "Changelog of the port", says where each one is in this repository. They are not
release notes of this app (their headings are one level down, so the release script never reads
them as such). In its build 14 that app took its own name and icon; this one is TMPlayer, with
TMPlayer's.

### 1.28.5 build 15 (2026-11-16)

- Home, the chats, Settings and About now run to the bottom edge of the screen, as iOS's own lists
  do: they no longer stop short above the home indicator and leave an empty strip there. The last
  row still ends above it.
- A downloaded video plays from the device at once, without waiting for Telegram's sign in, which
  could leave it on "This video hasn't started".

### 1.28.5 build 14 (2026-11-16)

- TMPlayer for Apple has its own name and icon: a white chat bubble with a play button on blue,
  and "TMPlayer for Apple" under it and at the top of sign in, Home and About. The name TMPlayer
  and its logo belong to the original app for Android, TV and computers, which this one is based
  on. On the Home Screen, iOS may shorten the name to fit under the icon.

### 1.28.5 build 13 (2026-11-16)

- Coming back to TMPlayer after reading the sign in code in Telegram goes back to the code step.
  If iOS had closed the app meanwhile, it showed "This account requires a step TMPlayer cannot
  do", and trying again asked Telegram for a new code each time, until Telegram stopped sending
  them.
- "Scan a QR code instead" on the code step shows the QR code at once, instead of starting the
  sign in over, which could keep a spinner up for half a minute.

### 1.28.5 build 12 (2026-11-15)

- Save logs and Send logs now hold what the app did on an iPhone or iPad: each sign in step,
  Telegram's own messages and the player's, kept across restarts and updates. Until now the file
  held only its first few lines.
- Logs and bug reports name the device as iOS does, such as "iPad (iPad13,18), iPadOS 27.0.1",
  instead of calling it Android, and give the app's build.
- When the sign in code goes to the Telegram app, the code screen offers "Scan a QR code instead".
  Telegram sometimes does not deliver the code, and the QR code needs none.

### 1.28.5 build 11 (2026-11-15)

- With large text, Home's first card, and the pages shown when a list is empty or something
  failed, now scroll far enough to read their last line and reach their buttons above the bar at
  the bottom.

### 1.28.5 build 10 (2026-11-15)

- On a narrow screen, such as an iPhone with Display Zoom, the player's buttons no longer hide
  behind Episodes. Episodes and the copy button show only their icons when the words do not
  fit, and if there is still no room, speed is left to More.
- Info and help no longer ends with a separate version line: the About TMPlayer row just above
  it already shows the version and build.

### 1.28.5 build 9 (2026-11-15)

- The setup's last step is called "Storage and data", without the reports this app does not send.
- The chat picker no longer says the chats with the most videos are already ticked: it
  recommends them, and you tick them.
- Renaming a video keeps its page under the box, instead of showing the screen behind it.
- On an iPad, the theme, rotation and privacy lines say "device" instead of "phone".
- Info and help ends with the version and build installed, such as "Version 1.28.5 (build 9)",
  and the other places that show the version say the build the same way.

### 1.28.5 build 8 (2026-11-14)

- Settings, About and a bug report show the app's version and build, where they showed 0.
- Choosing a poster without a TMDB key of your own says how to add one, instead of saying
  that TMDB refused a key.

### 1.28.5 build 7 (2026-11-14)

- On an iPad, the player's title and buttons no longer sit under the clock and battery when
  the controls come up.

### 1.28.5 build 6 (2026-11-14)

- A failure while opening a video no longer closes the app.

### 1.28.5 build 5 (2026-11-14)

- Sound and picture stay together. After opening a video where you left it, the sound could run
  seconds ahead and the picture then rushed to catch up.

### 1.28.5 build 4 (2026-11-14)

- A video with sound in more than one language now plays one language at a time and lists them
  all, with all of its subtitles, as on Android. Some MP4 files played two languages over each
  other and listed only one.
- "TMPlayer is struggling on this device" no longer appears when it is other apps that fill the
  device's memory.

### 1.28.5 build 3 (2026-11-14)

- Removing your own TMDB key now clears the posters and details it found, as adding or
  changing one does: series and anime find theirs again from TVmaze and AniList, and other videos
  show their Telegram picture again.

### 1.28.5 build 2 (2026-11-14)

- Pictures on Home and in a video's details no longer go black, or show another video's picture,
  after the app is opened again.
- Adding your own TMDB key now finds posters and details again by itself, with no need to clear
  them in Settings.

### 1.28.5 (2026-11-14)

The first version for iPhone and iPad, built from TMPlayer 1.28.5.

- Sign in with your phone number or a QR code, then browse your chats and channels and see only
  their videos.
- Playback starts while the video is still downloading, and seeking moves the download to the new
  spot.
- MP4 plays in Apple's own player, which uses the least battery; MKV, AVI, TS and the rest in mpv.
  Both use the hardware decoder, with embedded subtitles (PGS and VobSub too) and several audio
  tracks.
- Episodes recognised from file names, Continue watching, Favourites and Downloads, as in TMPlayer
  for Android.
- One app for iPhone and iPad: the layout follows the window, in either orientation and beside
  another app.
- 22 languages: Czech is new in this version, and the Russian wording is fixed throughout.
- Not on iPhone and iPad: casting (Google Cast, DLNA, AirPlay video), Picture in Picture, and
  downloads while the app is in the background.

Needs iOS or iPadOS 26.4 or later. Unofficial, not affiliated with Telegram.
