# Telegram's terms and the stores

TMPlayer stays a client Telegram and the stores have no reason to remove. Check these whenever a
change touches sign in, what is shown from a chat, the manifest, the updater or any store text
(details and sources in `docs/distribution/telegram-apps.md` and `docs/distribution/play.md`):

- **Telegram API terms.** The app's own `api_id` from secrets, never a sample one. No "Telegram"
  in any app or store title and no paper plane logo; "unofficial, not affiliated with Telegram" in
  every description. Telegram's sponsored messages stay shown in channels. Nothing is done on the
  user's behalf without them knowing, and read state is never faked or hidden.
- **The viewer's own API ID (HX112).** Optional, off by default: someone may sign in with an
  `api_id` and hash they made at my.telegram.org in place of the app's. It is their own app ID
  under their own account, which the terms allow; the copy says what it is, links my.telegram.org
  and says the hash goes only to Telegram. The hash stays on the device (`ApiPairStore`: a file
  beside the profile's TDLib database, owner only, outside settings, backups and sync), never in a
  log or crash report (`ApiSecretScrub`), and a pair is whole or not used at all (`ApiPairRules`).
- **Telegram's own restrictions stay on.** Never set TDLib's `ignore_platform_restrictions`, and
  keep `MediaMapper` skipping messages with a restriction reason.
- **The loopback hand-off stays on the device.** The external player hand-off and the VLC engine
  (PR2) read a video from `LoopbackStream`: 127.0.0.1 only, a token per session, loopback clients
  only, closed when playback ends. The bytes are the same TDLib download the built-in player
  reads, for the signed in user, of a message they can open; nothing is relayed off the device,
  and a chat known to restrict saving is never served (it gets no hand-off, and its videos stream
  in ExoPlayer, never VLC), and no Telegram limit is bypassed. Checked 2026-11-15 against the API terms
  (<https://core.telegram.org/api/terms>): no item is touched. Re-check if the server ever listens
  beyond 127.0.0.1.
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
