# Telegram's terms and the stores

TMPlayer stays a client Telegram and the stores have no reason to remove. Check these whenever a
change touches sign in, what is shown from a chat, the manifest, the updater or any store text
(details and sources in `docs/distribution/telegram-apps.md` and `docs/distribution/play.md`):

- **Telegram API terms.** The app's own `api_id` from secrets, never a sample one. No "Telegram"
  in any app or store title and no paper plane logo; "unofficial, not affiliated with Telegram" in
  every description. Telegram's sponsored messages stay shown in channels, for everyone: a
  supporter included (terms 3.3 "may not interfere", checked 2026-12-05), so no payment or
  setting of ours ever hides them. Every store description names every monetisation method (3.2):
  Play names only the sponsored messages (it has no support surface); the F-Droid, GitHub, Amazon
  and AltStore texts also say "Free. Optional support for the developer." and name Buy Me a
  Coffee, GitHub Sponsors and UPI. Nothing is done on the
  user's behalf without them knowing, and read state is never faked or hidden.
- **What TMPlayer writes to Telegram (user, 2026-12-05): a closed allow list.** TMPlayer does not
  manipulate the user's Telegram: it never sends a message of its own, forwards, joins, leaves,
  marks anything read, posts a live stream or changes chats, folders or
  contacts. The only writes, all on purpose, all on the public pages (privacy page, section "What
  TMPlayer does to your Telegram"):
  1. the opt in sync file in Saved Messages, or in the one private channel the user turned on or had
     made with "Create it for me" (`ResumeSync`, `SyncDestinations`; the web player only Saved Messages);
  2. the settings backup posted when signing out, only while the box is ticked (`SavedMessagesBackup`);
     signing out itself ends this device's session (`Td.logOut`, web `tg.logOut`);
  3. "End other sessions" and ending one session in Devices, behind a confirm (`AccountSessions`);
  4. `openChat` and `closeChat` for the chat on screen, so Telegram delivers its updates and media
     (`Td.watchChat`; never a read mark);
  5. sponsored message seen, click and report signals (`SponsoredMessageRepository`, web
     `tg/sponsored.ts`), which Telegram's terms require;
  6. a report of a chat or a video to Telegram's moderators, Android only, from the chat's menu or the
     video's details, filed only once the user picks one of Telegram's reasons (`ChatReports`, CP35
     DM14, Google Play's user generated content policy).
  The list is enforced by `TelegramWritesPolicyTest` (core, TDLib methods by reflection) and
  `webapp/src/tg/writesPolicy.test.ts` (mtcute calls and raw TL methods). A new write fails them
  until it is added there on purpose, and then it must be added to the privacy page, the legal page,
  `docs/FEATURES.md` and the store texts in the same change. Never describe the app as "read only".
- **Sponsored messages are shown for everyone, supporters included (2026-12-05).** Terms 3.3: an app
  that shows channel content "must include support for official sponsored messages" and "may not
  interfere" with them; <https://core.telegram.org/api/sponsored-messages> says apps that do not
  show them will be disconnected. So supporting the developer hides nothing and no setting, build or
  text may suppress them or call the app ad-free. The Play listing answers "Contains ads: yes" and
  names them (terms 3.1 and 3.2: every monetisation method is stated). Telegram Premium hides them,
  decided by Telegram's servers (`sponsored_premium`).
- **The viewer's own API ID (HX112).** Optional, off by default: someone may sign in with an
  `api_id` and hash they made at my.telegram.org in place of the app's. It is their own app ID
  under their own account, which the terms allow; the copy says what it is, links my.telegram.org
  and says the hash goes only to Telegram. The hash stays on the device (`ApiPairStore`: a file
  beside the profile's TDLib database, owner only, outside settings, backups and sync), never in a
  log or crash report (`ApiSecretScrub`), and a pair is whole or not used at all (`ApiPairRules`).
- **Telegram's own restrictions stay on.** Never set TDLib's `ignore_platform_restrictions`, and
  keep `MediaMapper` skipping messages with a restriction reason.
- **18+ is listed but blurred (LG6).** A post or chat Telegram marks 18+ (`hasSensitiveContent`) stays
  in the lists and plays, drawn blurred by default on every build and revealed per tap. It is
  unblurred only when the app setting "Show sensitive media without blur" is on AND the Telegram
  account's own `ignore_sensitive_content_restrictions` option is true (`SensitivePolicy.reveal`);
  the setting row says Telegram controls it when `can_ignore_sensitive_content_restrictions` is
  false. A backup restore may turn the setting off, never on. A restriction reason other than the
  sensitive mark still hides the video. Never set the `ignore_*` options: they are read only. The
  chat's mark is read in `ChatSensitivity` and fails closed (blurred) when TDLib cannot answer.
  Drawing (LG7): every picture of a video goes through `SensitiveGate` (`SensitiveShield`,
  `BackdropSource.gated`, `rememberLoaderContent(gated)`); a hidden video draws its minithumbnail
  only (blurred where the platform blurs), never the sharp thumbnail or an online poster, and the
  first press reveals it for the session (`openOrReveal`). Nothing 18+ leaves the app: no Play next
  entry, TV channel card, widget picture, notification or media session artwork.
- **The loopback hand-off stays on the device.** The external player hand-off (to an app such as VLC)
  and the VLC engine (PR2, only in a build made with `-PtmVlc=true`, off by default) read a video from `LoopbackStream`: 127.0.0.1 only, a token per session, loopback clients
  only, closed when playback ends. The bytes are the same TDLib download the built-in player
  reads, for the signed in user, of a message they can open; nothing is relayed off the device,
  and a chat known to restrict saving is never served (it gets no hand-off, and its videos stream
  in ExoPlayer, never VLC), and no Telegram limit is bypassed. Checked 2026-11-15 against the API terms
  (<https://core.telegram.org/api/terms>): no item is touched. Re-check if the server ever listens
  beyond 127.0.0.1.
- **Cast and every hand-off follow the same restriction (LG5).** Chromecast, DLNA, the external
  player stream, "Open with" and AirPlay carry a video out of TMPlayer only when Telegram says its
  chat lets it be saved (`Td.maySave`, `HandOffGate`). A chat that restricts saving, a lookup that
  failed and a lookup not answered yet all fail closed: no Cast button, no hand-off, and a cast
  already running ends and plays here. Cast stays (user decision, 2026-12-14).
- **A store build has no updater.** Google Play and Amazon get a file without the in-app updater
  and without `REQUEST_INSTALL_PACKAGES`, as the F-Droid build already is; only the GitHub APK
  updates itself.
- **Google Play** wants API 36 as the target for new apps and updates since 2026-08-31 (the app
  targets 35), a declaration for each foreground service type, an AAB, and a demo reviewers can
  use without a Telegram code. It is set aside while the budget is $0 (working plan, Phase G).
- **Amazon** is Fire OS only: the Appstore left other phones on 2025-08-20, and Vega OS sticks run
  neither the APK nor sideloaded apps.
- **Developer verification.** Since 2026-09-30 certified devices in Brazil, Indonesia, Singapore
  and Thailand install only apps from registered developers, everywhere in 2027. Registering
  `com.tmplayer` and the release key (U07, U08, CP15) is what keeps the GitHub APK installable.
  The GitHub, F-Droid and sideload builds stay `com.tmplayer`; only the Play build is `org.tmplayer`
  (`com.tmplayer` is taken there). Changing the GitHub id strands every install: check here first.
