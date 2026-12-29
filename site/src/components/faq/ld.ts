// The FAQPage JSON-LD, in English: JsonLd moves its text into the page's language from the ld.*
// catalog strings. The questions are the ones on the page, in the same order.
export const faqLd = {
  "@context": "https://schema.org",
  "@type": "FAQPage",
  "mainEntity": [
    {
      "@type": "Question",
      "name": "Is there a video player for Telegram? What does TMPlayer add?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Telegram's own apps play the videos in your chats. TMPlayer is a free, unofficial Telegram video player, a Telegram Media Player for the videos you already have in your own chats. It plays a video while it downloads, plays MKV with its subtitles and every audio track, remembers where you stopped, groups episodes into shows, has a layout made for a TV remote, and on Android hands a video to VLC or MX Player. It runs on Android phones, Android TV, Google TV and Fire TV, on Windows 10 and 11, on 64-bit Linux and, as a preview, on a Mac with Apple Silicon."
      }
    },
    {
      "@type": "Question",
      "name": "Can I download Telegram on my TV?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Telegram makes no app for televisions. Its Android phone app can be installed on an Android TV by hand, but it is laid out for touch and hard to use with a remote. TMPlayer is made for the TV: on an Android TV, Google TV or Fire TV it signs in to your own Telegram account with a QR code and plays the videos in your chats, without the messages. Samsung TVs on Tizen, LG TVs on webOS, Roku and Apple TV cannot install it, because they do not run Android; plug an Android TV stick or a Fire TV Stick into the TV's HDMI port, or, on a Samsung or LG TV from 2020 or later, open TMPlayer's web app in the TV's browser (a beta)."
      }
    },
    {
      "@type": "Question",
      "name": "Can I watch Telegram videos on Android TV?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes. Telegram has no app for televisions, but TMPlayer runs on Android TV and Google TV with Android 6.0 or above: a Chromecast with Google TV, a Mi TV Stick, an NVIDIA Shield or a television with Android TV built in. Install it with the free Downloader app by typing tmplayer.org/apk, open it and scan the QR code with Telegram on your phone. Your chats and channels appear with their videos as tiles, and a video starts within seconds while it keeps downloading. It is a player for the videos in your chats, so messages stay on your phone."
      }
    },
    {
      "@type": "Question",
      "name": "Is there a Telegram app for Fire TV Stick?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Not from Telegram: Amazon's store has no Telegram app for Fire TV. TMPlayer plays the videos in your Telegram chats on a Fire TV Stick, Fire TV Cube or Fire TV Edition television with Fire OS 6 or newer. It is installed with the free Downloader app and the remote: turn on Developer options, let Downloader install apps, type tmplayer.org/apk into it and install. Then open TMPlayer and scan its QR code with Telegram on your phone. It is tested on a stick with 1 GB of RAM, and it offers its own updates, so Downloader is only needed once."
      }
    },
    {
      "@type": "Question",
      "name": "How do I play Telegram videos on a PC or Mac?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Install TMPlayer on Windows 10 or 11, on 64-bit Linux or, as a preview, on a Mac with Apple Silicon running macOS 26 or newer. On Windows, one line in PowerShell installs it, or use the MSI installer; on Linux, take the AppImage; on a Mac, open the DMG and drag TMPlayer into Applications. Sign in by scanning the QR code with Telegram on your phone, or with your phone number. Videos play through mpv while they download, with their subtitles, every audio track and keyboard shortcuts."
      }
    },
    {
      "@type": "Question",
      "name": "Is there a Windows, macOS or Linux version?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes: Windows 10 and 11, 64-bit Linux and Macs with Apple Silicon running macOS 26 or newer, all from the same release and played through mpv. iPhone and iPad (iOS or iPadOS 26.4 or newer) have their own app, installed by sideloading; the web app at web.tmplayer.org, a beta, plays your videos in a browser with nothing to install."
      }
    },
    {
      "@type": "Question",
      "name": "Which file do I download?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Android TV or phone: the universal APK. Windows: one line in PowerShell, or the MSI installer. Mac with Apple Silicon: the DMG. Linux: the AppImage, or the PKGBUILD on Arch. The download page shows yours first."
      }
    },
    {
      "@type": "Question",
      "name": "Can I cast Telegram videos to a Chromecast or Google TV?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes, from TMPlayer on an Android phone or on a computer. Press the Cast button in the player, pick the TV on the same Wi-Fi, and the video plays on the TV while your phone or computer keeps the controls: pause, seek, audio tracks, subtitles and the TV's volume. TMPlayer sends the video from Telegram to the TV itself, so MKV videos play, and on a phone a soundtrack the TV cannot play is converted on the way. When you stop, your place is kept for Continue watching. It works with a Chromecast, a Chromecast with Google TV and televisions with Google Cast built in, and since 1.28.4 with DLNA TVs and speakers on the same Wi-Fi; AirPlay to an Apple TV is not supported. On an Android TV or Google TV you can also install TMPlayer on the TV itself, which leaves the phone free."
      }
    },
    {
      "@type": "Question",
      "name": "Is TMPlayer safe? Can it read my messages?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "It talks to Telegram directly through TDLib, Telegram's official client library, with no TMPlayer server or bot in between. The sign-in shows up in Telegram's list of devices, where you can end it at any time. It only ever shows the videos in your chats: you cannot read, reply or send anything from it. There is no analytics or advertising library, and a crash report goes out only if you agree to send it. All of the code is public under the GPL-3.0, every release is built by GitHub from that code, and the security page shows how to check the file you downloaded."
      }
    },
    {
      "@type": "Question",
      "name": "Is there a server or a bot involved?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Neither. The app talks to Telegram directly through Telegram's official library. No media or account data passes through any TMPlayer server."
      }
    },
    {
      "@type": "Question",
      "name": "Do trailers play inside TMPlayer? What does YouTube see?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes, in YouTube's own player, on the web app, Android phones, tablets and TVs, iPhone and iPad, and the desktop app. Nothing from Google loads until you open a trailer, and TMPlayer sends no ids of yours and no file names. YouTube sees what any embedded player sees: your IP address and the trailer's video id, and it sets its own cookies. Settings, Home and library, Play trailers in TMPlayer turns it off, and any failure opens YouTube instead. On Windows, macOS and Linux the desktop app first asks once to download a browser component (130 to 158 MB, 305 to 455 MB on disk)."
      }
    },
    {
      "@type": "Question",
      "name": "Do I need a phone to sign in?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Not always. You need your Telegram account and one of two ways in. The QR code, which a TV and a computer show first: in Telegram on your phone, open Settings, Devices, Link Desktop Device and scan it. Or Log in by phone number, which a phone shows first and a TV and a computer offer as the second choice: enter your number, then the code Telegram sends, usually to Telegram on a device that is already signed in, such as a computer, otherwise by text message or a call. If two-step verification is on, your Telegram password comes next."
      }
    },
    {
      "@type": "Question",
      "name": "Does TMPlayer work where Telegram is blocked?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes, through a proxy. On a phone, a TV or a computer, TMPlayer takes an MTProto, SOCKS5 or HTTP proxy, typed in or added from a t.me/proxy or tg://proxy link, before you sign in or later from Settings, and it shows whether each proxy answers. When connecting takes too long, TMPlayer says what the likely reason is and offers Use a proxy, Retry and Send logs. Use only a proxy you trust: it can see that you use Telegram, but not your messages or videos. The web app in a browser cannot go through a Telegram proxy, so there a proxy or VPN is set up in the device's or browser's network settings."
      }
    },
    {
      "@type": "Question",
      "name": "Is it the same as the official Telegram app?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "No. The official Telegram apps are messengers made by Telegram for phones and computers, and Telegram has no app for televisions. TMPlayer is an unofficial, independent player: it signs in to the same Telegram account through Telegram's own library and shows only the videos in your chats, laid out for a TV remote, a phone or a desktop window. It cannot send messages, make calls or change your account, so keep the official app for those. Both can be signed in to the same account at the same time."
      }
    },
    {
      "@type": "Question",
      "name": "Is TMPlayer affiliated with Telegram?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "No. It is an unofficial, independent app, not affiliated with, endorsed by or connected to Telegram FZ-LLC. It uses TDLib, Telegram's own open source client library."
      }
    },
    {
      "@type": "Question",
      "name": "Where do the skip intro times come from, and what is sent?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "First from the chapters inside the video file, which TMPlayer reads on your device and sends nowhere. Then, while online lookups are on, from the community databases TheIntroDB, IntroDB, AniSkip and anime-skip.com, with arm.haglund.dev turning an AniList id into the other ids for anime. Only a title id, the season and episode, and sometimes the episode's length are sent, never the video, its file name, a chat name or anything from your Telegram account. Turn the lookups off in Settings, under Posters and details or Skip intro buttons. The full list is on tmplayer.org/privacy."
      }
    },
    {
      "@type": "Question",
      "name": "What does the sync file in my Saved Messages hold?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Only if you say yes to Sync across my devices: where you stopped, what you watched, Watch later, your favourite chats and lists, and, in the file's version 3, your bookmarks and the titles you corrected, each by its chat and message number with a short title. Your chosen chats are in it too, but only offered to a new device. No chat names, file names or settings. It is one small file in your own Saved Messages, edited in place, and there is no TMPlayer server in between. Turn it off in Settings, or delete the file there too. The full list is on tmplayer.org/privacy."
      }
    },
    {
      "@type": "Question",
      "name": "Is TMPlayer free? Is there a paid version?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes, it is free. Optional support for the developer, with no paid version. Every feature works for everyone, with no TMPlayer account, no subscription and no trial. The code is open source under the GPL-3.0-or-later, so anyone can read it and build it. There are no ads of its own; Telegram's sponsored messages still appear in public channels, as Telegram requires."
      }
    },
    {
      "@type": "Question",
      "name": "Does TMPlayer provide any media of its own?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "No. It hosts, uploads, sells and recommends nothing. It shows the videos that are already in the chats and channels you have joined, and nothing else."
      }
    },
    {
      "@type": "Question",
      "name": "Do I have to wait for the video to download?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "No. It starts in seconds and downloads while you watch. If your connection cannot keep up, a setting in the app will fetch the whole video first instead."
      }
    },
    {
      "@type": "Question",
      "name": "Which video formats does it play?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "MKV, MP4, AVI and TS, with embedded subtitles including image-based ones, and multiple audio tracks you can switch during playback."
      }
    },
    {
      "@type": "Question",
      "name": "Does it play music and audio files?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "No. TMPlayer plays videos only, so music, audio files and voice messages in a chat are left out of its lists. The sound inside a video plays: AAC, MP3, Opus, FLAC, Dolby Digital, DTS, TrueHD and the rest, and a video with several audio tracks lets you switch between them during playback. On a phone a video can go on playing with the screen off, once that is turned on in Settings."
      }
    },
    {
      "@type": "Question",
      "name": "How much storage does it need?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "On a phone or TV, playing a video keeps only that one: the one before it is cleared, so an 8 GB TV stick is enough. Videos you download stay until you delete them, and on Android you can choose where they are saved: internal storage, an SD card or USB drive, or a folder you pick, with the free space shown. On a computer, recently played videos are kept up to a size you set in Settings."
      }
    },
    {
      "@type": "Question",
      "name": "Can I use an external player for Telegram videos, such as VLC?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes. TMPlayer is itself an external player for the videos in your Telegram chats: it signs in to your own account and plays them with their subtitles and every audio track, and remembers where you stopped, so there is no file to save and open elsewhere. On Android it can also pass a video on: the player's menu has Open in another app, which hands it to VLC, MX Player or any other player on the device. A finished download goes over whole, one still downloading goes over as far as it has got, and videos from chats that do not allow saving stay in TMPlayer. The desktop app plays everything itself, through mpv."
      }
    },
    {
      "@type": "Question",
      "name": "Video stutters? Try another decoder or another player",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Try these in order. In the player, press the engine chip and choose SW (the app's own software decoders; Auto starts on the device's hardware decoder and moves to software by itself when it fails), or set Settings, Playback, Video decoder to SW: on some chips the hardware decoder draws green, blocky or frozen frames without any error, and the app's own decoder does not. If it still stutters, choose Open in another app and play the video in VLC or MX Player (on a phone or TV; a video still downloading goes over as far as it has got, and videos from chats that do not allow saving stay in TMPlayer). If it keeps happening, Send logs tells the developer which device and codec it was, which is what lets a stutter be fixed."
      }
    },
    {
      "@type": "Question",
      "name": "Can I search for a video across all my chats?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes. Search looks through every chat at once and shows each video once, however often it was posted, with filters for quality, small clips and archived chats, and sorting by best match, newest, largest or best quality. Typos and missing accents still find the video. It also finds a person, group or channel by its @username, including public ones you have not joined. On a TV you can search by voice with the remote's microphone, and inside a chat its search box looks through that chat alone."
      }
    },
    {
      "@type": "Question",
      "name": "Can I open a t.me link in TMPlayer?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes. On Android, open a t.me link and pick TMPlayer when Android asks which app should open it; on a phone, a TV or a computer, you can also paste the link into Search. A link to a post plays its video, from the time in the link when it has one. A public channel or group can be browsed before you join it, and an invite link shows the chat's name, picture and description first. TMPlayer joins a chat only when you press Join, and a post in a private chat you have not joined stays closed."
      }
    },
    {
      "@type": "Question",
      "name": "Can I stop on one device and carry on watching on another?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes, once you turn on Sync across my devices in Settings on each device, on a phone, a TV or a computer signed in to the same account. TMPlayer then keeps your Continue watching places in one message in your own Saved Messages, edited in place and never sent again, and your other devices read it, so a video picks up where you stopped. Nothing goes through a TMPlayer server. It is off until you turn it on; to stop, turn it off, then delete that message if you like."
      }
    },
    {
      "@type": "Question",
      "name": "How does it update if it is not in the Play Store?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "It checks tmplayer.org, with GitHub as the fallback, and asks before installing a newer release, on Android, Windows and Linux. On Android 12 and later the update then installs without Android asking again. On a Mac it tells you and opens the release page."
      }
    },
    {
      "@type": "Question",
      "name": "Can TMPlayer tell me when a new episode is posted?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "Yes. In Settings, Notifications has a switch for each kind: a new episode of a show you are watching, new videos in the chats you starred, finished downloads, a missing part of a video you played, low storage and a new version of TMPlayer. A phone or TV checks every few hours while it is online; a computer checks about every 45 minutes while TMPlayer is open, minimised too. The web app shows them while it is open in a browser tab."
      }
    },
    {
      "@type": "Question",
      "name": "Is TMPlayer the same app as TMP - Telegram Media Player?",
      "acceptedAnswer": {
        "@type": "Answer",
        "text": "No. TMP - Telegram Media Player is an older app from another developer. When checked on 19 October 2026, its Google Play page was not found, and its Amazon Appstore listing was version 10.0.25, from 2020. TMPlayer is a separate, open source app with its own code, made by dracu-lah, and its downloads come only from this site and its GitHub releases. Several apps call themselves a Telegram media player, so check the developer before you install one."
      }
    }
  ]
};

// The one question that exists only once the app is on Google Play (data/play.ts).
export const PLAY_FAQ = {
  "@type": "Question",
  "name": "What is the difference between the Google Play app and the APK?",
  "acceptedAnswer": {
    "@type": "Answer",
    "text": "They are two separate apps. The Google Play one updates through Google Play. The APK from this site or GitHub updates itself. Both can be installed at the same time, neither updates the other, and moving from one to the other means signing in again."
  }
};
