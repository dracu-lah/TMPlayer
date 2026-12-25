# Store text: one source for every listing

Written 2026-11-16 (FQ15 follow-up, plan "store text"). **Draft, nothing submitted.** The user
pastes or uploads these; Claude never submits to a store. It covers what the app does since the
UX pass: one question setup, Stream and Download while playing, the Downloads tab, offline Home, season
pages, skip sources, format badges, keep my place on all devices through your own Saved
Messages.

The rules every line follows (docs/agents/telegram-terms.md, AGENTS.md "Writing"): no "Telegram"
in a title, "unofficial, not affiliated with Telegram" in every description, "video" never "film"
or "movie", no real titles, no logos of other brands (badges are plain words), no em or en dashes.
Dolby, DTS and HDR names appear only as words describing what a file declares.

| Store | Where the text lives | Limits |
| --- | --- | --- |
| F-Droid style clients and Obtainium pages | `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/<versionCode>.txt`) | title 30, short 80, full 4,000, changelog 500 characters |
| Google Play (see [play.md](play.md) and [play-console-setup.md](play-console-setup.md)) | the fastlane title, short description and changelogs; the full description is [play-full-description.txt](play-full-description.txt) | title 30, short 80, full 4,000, what's new 500 |
| Amazon Appstore | [amazon.md](amazon.md) | short 2,000 bytes (Fire TV shows the first 200 characters), long 4,000, 3 to 5 bullets |
| Microsoft Store (not planned yet) | this file | description 10,000, short description 1,000, release notes 1,500, up to 20 feature lines of 200 characters (checked from memory, confirm in Partner Center) |
| winget | [winget/](winget/) | ShortDescription 256, Description 10,000, ReleaseNotes 10,000 |
| AlternativeTo, Uptodown | [telegram-apps.md](telegram-apps.md) | none that matter |

## Title (30 characters, Play, F-Droid)

`TMPlayer: Video Player for TV` (29). Never "Telegram" in a title. Written 2026-12-07 for Play search
(the title carries the most weight); change it only with the console's listing.

## Short description (80 characters, Play, F-Droid)

`Video player for your Telegram chats on Android TV, phone and PC. Unofficial.` (77)

"Telegram" is fine here: it is not the title, and the sentence says it is unofficial.

## Full description

The F-Droid file `fastlane/metadata/android/en-US/full_description.txt` is the master (3,967
characters of 4,000). Play does not take it: it has its own file below. Microsoft Store takes it too: it asks for a line per
feature, so use the bullets below.

Order, in both files (2026-12-22): Easy to start, then "Keep my place on all my devices" (start on
the phone, finish on the TV), then "A real player", then the device blocks. What is free is said
plainly in the money paragraph: every feature, no account of ours, no trial.

## What's new (500 characters, one per release, the release job copies the tag's list)

Draft for the release that carries this work (put it in `changelogs/<versionCode>.txt` when the
version is known; RELEASING.md says how). 478 characters:

```
One question after sign in: which chats hold your videos.
Stream or Download while playing, and a Downloads tab with Free up space.
Home works offline: what is on your phone comes first.
Pages for a run of videos with every season, and skip intro, recap and credits buttons.
Badges for 4K, HDR, Dolby Vision and Atmos.
Sync across my devices, through your own Saved Messages.
If the picture stops while the sound goes on, TMPlayer tries another decoder by itself.
```

For a store that shows one line only (Microsoft's "What's new" is a short paragraph), the first
two lines are enough.

## Feature lines (Microsoft Store, Amazon bullets, any "highlights" box)

- Start on the phone, finish on the TV: your place kept in your own Saved Messages
- One question after sign in: which chats hold your videos
- Starts playing within seconds, keeping only the part you watch
- MKV and more without converting, several audio tracks, subtitles you can restyle and delay
- Stream or Download while playing, and a Downloads tab with Free up space
- Home that works offline, with what is on your phone first
- Pages for a run of videos with every season, plus skip intro, recap and credits
- Badges for 4K, 1080p, HDR, Dolby Vision, Atmos and 5.1
- Another decoder or player tried by itself when the picture freezes
- Free: every feature, no account of ours, no trial, no ads of its own, no analytics
- Never sends, forwards, joins or marks anything read in your Telegram

## Money line

Decided 2026-12-15 (DONATIONS-RESTORE, U1 and U3). Google Play: no support line of any kind (the
Play build has no support surface); only Telegram's sponsored messages are named. F-Droid, GitHub,
Amazon and AltStore: "Free. Optional support for the developer, through Buy Me a Coffee, GitHub
Sponsors or UPI: it unlocks nothing and hides nothing." plus Telegram's sponsored messages (terms
3.2: every monetisation method). Never "no donations" or "non-commercial".

## Google Play description (T10c, 2026-12-05)

Play gets its own full description, [play-full-description.txt](play-full-description.txt)
(under 4,000 characters): the master above with the paragraph about money rewritten, because Telegram's
API terms 3.1 and 3.2 want every monetisation method in every store description, so it names
Telegram's sponsored messages, which make the store page say "Contains ads". The fastlane master keeps
"no ads of its own". Change both files together when a feature line
changes. The console steps are in [play-console-setup.md](play-console-setup.md).

### What a store text may say about Telegram writes and ads (2026-12-05)

Every store text must stay true to the allow list in
[telegram-terms.md](../agents/telegram-terms.md) ("What TMPlayer writes to Telegram"):

- Say "never sends, forwards, joins or marks anything read" and nothing wider such as "read only" or
  "uploads nothing": the opt in sync file, the sign out backup and the sponsored message signals are
  writes. Say "in your own Saved Messages", never "on your device only", for the sync file.
- Ads: "no ads of its own" is true everywhere; Play adds Telegram's sponsored messages and answers
  "Contains ads: Yes". Never write that anything hides them or makes the app
  "ad-free" (Telegram's API terms 3.3 forbid interfering with them).
- Nothing is sold: never write a price, a purchase or a badge. A support line goes in the
  non-Play texts only, worded as above; a Play text never has one.

## Microsoft Store description (if the user ever lists it)

Use the full description above. Title `TMPlayer`, category Photos and video, privacy URL
<https://tmplayer.org/privacy/>. A Windows package from the store would need the signing and
update decisions in [winget.md](winget.md) first; this is the text only.

## Checks before pasting

- Character counts: `wc -m` on each file; the short description stays under 80.
- `grep -rInP '\x{2014}|\x{2013}'` finds no dash; no "film", "movie" or "uploader".
- "Unofficial" and "not affiliated with Telegram" are in the description's last paragraph and its
  first sentence.
- The skip sources and lookups are named on the privacy page, not in the store text, which says
  only "a title or an id".
