<p align="center">
  <img src="art/player.svg" width="88" alt="TMPlayer logo" />
</p>

<h1 align="center">TMPlayer</h1>

<p align="center">Your Telegram videos, on the TV, in your hand and on your computer. Start watching before the download finishes.</p>

<p align="center"><sub>TMPlayer is a free, open source, unofficial Telegram media player that plays the videos in your own Telegram chats on Android TV, Fire TV, Android phones, Windows, macOS and Linux.</sub></p>

<p align="center">
  <img alt="License" src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue" />
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%206.0%2B%20(TV%20and%20phone)-3ddc84" />
  <img alt="Desktop" src="https://img.shields.io/badge/desktop-Windows%20%7C%20macOS%20%7C%20Linux-0078d4" />
  <img alt="Tests" src="https://img.shields.io/badge/tests-209%20passing-brightgreen" />
</p>

<p align="center">
  <a href="https://t.me/tmplayer_chat/1376"><img alt="Telegram group" src="https://img.shields.io/badge/Telegram-group-26A5E4?logo=telegram&logoColor=white" /></a>
  <a href="https://github.com/dracu-lah/TMPlayer/discussions"><img alt="GitHub Discussions" src="https://img.shields.io/badge/GitHub-Discussions-181717?logo=github" /></a>
  <a href="https://github.com/sponsors/dracu-lah"><img alt="Sponsor on GitHub" src="https://img.shields.io/badge/Sponsor-GitHub-EA4AAA?logo=githubsponsors&logoColor=white" /></a>
  <a href="https://buymeacoffee.com/nevil.dev"><img alt="Buy me a coffee" src="https://img.shields.io/badge/Buy%20me%20a%20coffee-FFDD00?logo=buymeacoffee&logoColor=black" /></a>
</p>

---

TMPlayer plays the videos in your own Telegram chats and channels on an Android TV, a phone, or a
Windows, Mac or Linux computer. It starts within seconds. Stream, the default, keeps only the part you are
watching, so very little storage is used; Download while playing fetches the whole video as it
plays, so seeking back is instant.

Sign in by scanning a QR code with your phone, pick a chat, and only its playable videos appear.
No messages, no server, no account except yours.

<p align="center">
  <img src="docs/screenshots/tv-chats.webp" width="90%" alt="Browsing chats on TMPlayer on a television" />
</p>

<p align="center">
  <img src="docs/screenshots/devices.webp" width="90%" alt="TMPlayer on a television and a phone: Home on the TV with the newest video from starred chats across the top and Continue watching below it, and a show's page on the phone with its artwork, overview and resume button" />
</p>

<p align="center">
  <img src="docs/screenshots/desktop-grid.webp" width="45%" alt="A chat's videos in the TMPlayer desktop app, a grid of posters with years and sizes under the chat's name, and the chat's bar of actions at the foot" />
  <img src="docs/screenshots/desktop-player.webp" width="45%" alt="The TMPlayer desktop player, its title, timebar and controls over a playing video" />
</p>

## Runs on

- **Android 6.0 and up**, TV and phone from the same APK. It was built and tested on an 8 GB TV
  stick with a gigabyte of RAM, so a cheap device is the target.
- **Windows 10 and 11**, 64-bit, as an MSI installer.
- **Linux**, 64-bit x86 with glibc 2.35 or newer, as an AppImage, with an Arch PKGBUILD in
  [desktop/packaging/aur](desktop/packaging/aur).
- **macOS 26 Tahoe or newer** on Apple Silicon (M1 and later), as a DMG. It is not notarized by
  Apple yet, and Intel Macs are not supported.

Everything is on the same [GitHub release](../../releases), and
[tmplayer.org/download](https://tmplayer.org/download/) lists it by platform.

## Install

### Android TV and Google TV

With just the remote: install the free **Downloader** app from the Play Store, type
`tmplayer.org/apk` into it, press **Go**, and allow the install when the TV asks. On a Fire TV,
follow the [Fire TV guide](https://tmplayer.org/fire-tv/). A phone with Send files to TV, or `adb`
from a computer, work too; [INSTALL.md](INSTALL.md#other-ways-onto-a-tv) has both.

### Android phones

Open [tmplayer.org/download](https://tmplayer.org/download/) on the phone, download the APK, open
it and allow the install. [Obtainium](https://github.com/ImranR98/Obtainium) can also install it
straight from the releases and keep it up to date:

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/dracu-lah/TMPlayer"><img src="site/public/badges/obtainium.png" width="161" height="48" alt="Get it on Obtainium" /></a>

<!-- GOOGLE PLAY: off until the page is live. To switch it on, delete this line and the line "GOOGLE PLAY END".
#### Google Play

TMPlayer is also [on Google Play](https://play.google.com/store/apps/details?id=org.tmplayer): a
player for the videos already in your own Telegram chats. It is a separate app from the APK here,
so both can be installed, neither updates the other and you sign in again in the new one. Your lists
and places come along only with **Sync across my devices** turned on.
GOOGLE PLAY END -->

### Windows

Open **PowerShell** and paste:

```powershell
irm https://tmplayer.org/install.ps1 | iex
```

It downloads the MSI from the release, checks it against the published SHA-256 and installs it for
your user, with no SmartScreen warning. Prefer an installer? Download
`TMPlayer-<version>-windows-x64.msi` and open it. It is not code signed yet, so SmartScreen says
*Windows protected your PC*: click **More info**, then **Run anyway**.

### macOS

Download `TMPlayer-<version>-macos-arm64.dmg`, open it and drag **TMPlayer** onto
**Applications**. It is not notarized by Apple yet, so the first launch says *"TMPlayer" Not
Opened*: click **Done**, then **Open Anyway** in **System Settings**, **Privacy and Security**.
[INSTALL.md](INSTALL.md#macos) has every step, and how updates work on a Mac.

### Linux

```bash
chmod +x TMPlayer-<version>-x86_64.AppImage
./TMPlayer-<version>-x86_64.AppImage
```

Arch: build the PKGBUILD in [desktop/packaging/aur](desktop/packaging/aur) (it is not on the AUR),
or use the AppImage. The deb, rpm, Flatpak and Windows portable zip are no longer published;
[INSTALL.md](INSTALL.md#moving-from-a-format-that-is-no-longer-published) says how to move over.

[INSTALL.md](INSTALL.md) has the full steps for every platform, how to put the app on the desktop,
in the app menu and on the taskbar, the remote, touch and keyboard references, and troubleshooting.

## Build it yourself

You need JDK 21, Android SDK platform 37, and your own free Telegram credentials from
[my.telegram.org](https://my.telegram.org) in `local.properties`:

```properties
sdk.dir=/path/to/Android/Sdk
TG_API_ID=1234567
TG_API_HASH=your_api_hash
```

[.env.example](.env.example) lists every optional value the build reads, what each one turns on,
and how to set the same ones as repository secrets. All of them are optional: with none of them
present the app builds, runs and carries none of this project's own endpoints, which is what a
fork and every CI run get.

```bash
./gradlew test
./gradlew assembleDebug        # the Android app
./gradlew :desktop:run         # the desktop app, on the computer you are at
```

[docs/BUILDING.md](docs/BUILDING.md) covers release builds, the desktop app and its installers,
the reference test devices, and the version pins that are not free choices.

## Read more

- [Feature list](docs/FEATURES.md): everything the app does, and what it deliberately does not.
- [Changelog](https://tmplayer.org/changelog/): every release, with an RSS feed.
- [Install guide](INSTALL.md): sideloading, Windows, macOS and Linux, shortcuts, the remote and the keyboard, troubleshooting.
- [Architecture](docs/ARCHITECTURE.md): TDLib, the streaming `DataSource`, why it is built this way.
- [Building](docs/BUILDING.md) and [releasing](docs/RELEASING.md).
- [Contributing](CONTRIBUTING.md): ground rules, style, how to report an issue.
- [Third-party notices](THIRD_PARTY_NOTICES.md): dependency licences and source locations.

## Community and support

- **News:** the Announcements topic of the [Telegram group](https://t.me/tmplayer_chat/1376) announces every release.
- **Help and chat:** the [Telegram group](https://t.me/tmplayer_chat) or
  [GitHub Discussions](https://github.com/dracu-lah/TMPlayer/discussions). Bugs go in
  [Issues](https://github.com/dracu-lah/TMPlayer/issues); security reports follow [SECURITY.md](SECURITY.md).
- **Chip in:** TMPlayer has no ads of our own (Telegram's sponsored messages appear in public channels, as Telegram requires) and no paid tier. TMPlayer never sends, forwards, joins or marks anything read in your Telegram; what it does write is on [the privacy page](https://tmplayer.org/privacy/). If it helps you,
  [sponsor it on GitHub](https://github.com/sponsors/dracu-lah) or
  [buy me a coffee](https://buymeacoffee.com/nevil.dev). Either way, a star helps the next person trust it.
- **Email:** [hello@tmplayer.org](mailto:hello@tmplayer.org).

## Legal

Unofficial client. Not affiliated with, endorsed by, or connected to Telegram FZ-LLC. It uses the
official Telegram API through TDLib with your own Telegram account, as
[permitted for third-party clients](https://core.telegram.org/api/obtaining_api_id).

TMPlayer does not provide media, recommend channels, or bypass access controls. Use it only with
content you own or are authorized to access. See the website's [Privacy](https://tmplayer.org/privacy/)
and [Lawful use](https://tmplayer.org/legal/) pages.

## Making your own version

You may not redistribute TMPlayer, or an app made from it, unless you keep the copyright and licence notices, say clearly that it is a modified version of TMPlayer, give your users its complete source code, and keep it under the GPL. This applies however the copy was made, including with AI coding tools. Copies that break these terms get a formal notice, and are reported to GitHub, the app stores and their hosts if they are not corrected.

The GPL permits modified versions on these terms. Before you give your app to anyone:

The licence requires:

- [ ] Keep every copyright and licence notice, including "Copyright (C) 2026 Nevil Krishna K".
- [ ] Say clearly, in the app and where you publish it, that it is a modified version of TMPlayer, and give the date of your changes.
- [ ] Give everyone who gets the app its complete source code, including your changes.
- [ ] Keep the whole of it under GPL-3.0-or-later.

Also use your own, because these belong to this project or to you, not to the code:

- [ ] Name, logo and icon ([TRADEMARK.md](TRADEMARK.md)).
- [ ] Package id and bundle id.
- [ ] Telegram `api_id` and `api_hash` from [my.telegram.org](https://my.telegram.org).
- [ ] Keys for every other service you use.
- [ ] Servers: do not point your app at this project's workers, proxies or update feed.
- [ ] Support, sponsor and report links.

An unchanged copy needs the notices, the licence and the source, without the note about changes.

## License

[GNU GPL-3.0-or-later](LICENSE) © 2026 Nevil Krishna K (dracu-lah), with an [additional permission for OpenSSL](LICENSE-OPENSSL-EXCEPTION.md)
(the Android app's TDLib links OpenSSL 1.1.1w). Bundled libraries and their sources:
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Player mark via [SVG Repo](https://www.svgrepo.com), recoloured.
