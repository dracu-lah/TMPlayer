// The four "TMPlayer next to what you already use" pages under /alternatives/: Telegram Web,
// Telegram Desktop, VLC and the file-to-link bots. English only (see ../../components/article/types.ts).
// Facts about TMPlayer come from the app (core/ en.json, webapp/, desktop/); what is said about the
// other tools is kept to what is well known and dated, because their apps change. A bot is never
// named or linked, and nothing here tells anyone how to get around a chat that blocks saving.
import type { Article, Card } from '../../components/article/types';

const DAY = '2026-12-10';
const HUB = { name: 'Compare', path: '/alternatives/' };
const CHECKED = 'Telegram and VLC change their apps often; this is how they read in December 2026.';

const cardWeb: Card = { href: '/alternatives/telegram-web/', title: 'Telegram Web or TMPlayer', body: 'The browser version of Telegram, next to a player made for the videos in it.', art: 'web' };
const cardDesktop: Card = { href: '/alternatives/telegram-desktop/', title: 'Telegram Desktop or TMPlayer', body: 'The computer app for chatting, next to one made for watching.', art: 'desktop' };
const cardVlc: Card = { href: '/alternatives/vlc/', title: 'VLC or TMPlayer', body: 'A player for any file you have saved, next to one that reads your chats.', art: 'compare' };
const cardWebApp: Card = { href: '/web/', title: 'The web player (beta)', body: 'Nothing to install: sign in at web.tmplayer.org and play.', art: 'web' };
const cardDesktopApp: Card = { href: '/desktop/', title: 'TMPlayer for Windows, Mac and Linux', body: 'The computer app: MKV, subtitles and speed control built in.', art: 'desktop' };
const cardExternal: Card = { href: '/guides/external-player-for-telegram/', title: 'Open a Telegram video in another player', body: 'Hand a finished download to VLC or any app you already like.', art: 'guide-external-player' };
const cardSecurity: Card = { href: '/security/', title: 'Is TMPlayer safe?', body: 'What the app can see, where your data goes, and how to check a download.', art: 'shield-session' };
const cardFormats: Card = { href: '/formats/', title: 'Formats TMPlayer plays', body: 'Containers, video and sound codecs, and subtitles, by device.', art: 'format-mkv' };
const cardBots: Card = { href: '/alternatives/stream-bots/', title: 'Stream bots and file-to-link tools', body: 'What happens to a video when a bot turns it into a link.', art: 'link-risk' };

export const telegramWeb: Article = {
  path: '/alternatives/telegram-web/',
  hub: HUB,
  crumb: 'Telegram Web',
  title: 'Telegram Web or TMPlayer: which plays your videos',
  description: 'Telegram Web is a chat client in a browser; TMPlayer is a player for the videos in your chats. A table of what each does, when each wins, and how to use both.',
  h1: 'Telegram Web or TMPlayer,',
  em: 'which should play it?',
  lede: 'Telegram Web is the place to read and write. TMPlayer is the place to watch what was sent. They share one Telegram account, so you can use both, and this page says when to reach for which.',
  art: 'web',
  datePublished: DAY,
  sections: [
    {
      id: 'glance',
      h: 'At a glance',
      blocks: [
        { p: `${CHECKED} TMPlayer here means the apps for phone, TV and computer, with the web beta noted where it differs.` },
        {
          table: {
            caption: 'Telegram Web next to TMPlayer',
            head: ['', 'Telegram Web', 'TMPlayer'],
            rows: [
              ['What it is', 'Telegram\'s own chat app, in a browser tab', 'A player that signs in to your Telegram account and shows your videos'],
              ['Messaging', 'Everything: read, write, send, call', 'None. It cannot send messages, and it never changes your chats'],
              ['Install', 'None', 'An app for phone, TV and computer; the web beta needs none'],
              ['A typical MP4', 'Plays in the page', 'Plays'],
              ['An MKV', 'Usually offered as a download instead of playing', 'Plays on the phone, TV and computer apps. The web beta repackages it in the browser'],
              ['HEVC or AV1', 'Only if your browser can decode it', 'The apps use the device\'s decoders or their own. The web beta converts HEVC to H.264 on the fly when the browser cannot decode it'],
              ['Choosing a soundtrack', 'Whatever its player menu offers', 'Pick the audio track in the player; your language is kept for the next episode'],
              ['Your own subtitle file', 'Whatever its player menu offers', 'Load an SRT, ASS, SSA or VTT file, or search online'],
              ['Shows and seasons', 'Videos stay in chat order', 'Episodes are grouped under their show, with a Continue watching row'],
              ['Price', 'Free', 'Free and open source (GPL-3.0)'],
            ],
          },
        },
      ],
    },
    {
      id: 'wins',
      h: 'When each one wins',
      blocks: [
        { h3: 'Telegram Web wins when' },
        { ul: [
          'you want to read, reply, forward or join something, because TMPlayer does none of that',
          'you are on a borrowed computer and want to look at one short clip',
          'the video is a plain MP4 and play and pause are all you need',
        ] },
        { h3: 'TMPlayer wins when' },
        { ul: [
          'the video is an MKV, or Telegram Web says it cannot be played',
          'you watch a whole show or a course and want the next episode, your place and your playback speed remembered',
          'you want subtitles, or a different soundtrack from the one that starts',
          'you are on a TV, where there is no browser worth using',
        ] },
        { note: 'When Telegram Web says a video cannot be played, the file is usually fine and the browser is the limit. The <a href="/formats/">formats page</a> lists what plays where.' },
      ],
    },
    {
      id: 'both',
      h: 'Using both',
      blocks: [
        { p: 'Telegram allows many devices on one account, so TMPlayer does not sign Telegram Web out. In Telegram, under Settings and Devices, TMPlayer shows up as one more device, and your other Telegram apps stay signed in.' },
        { p: 'A sensible split: keep chatting in Telegram Web or the Telegram app, and open TMPlayer when you reach for a video. It reads the same chats, so there is nothing to copy over.' },
        { p: 'There is a web version of TMPlayer too, in beta, at <a href="/web/">web.tmplayer.org</a>. It runs in the browser with nothing to install, and when a video needs something a browser cannot do, it says so and points you to the app.' },
      ],
    },
  ],
  cta: { after: 'wins', title: 'Try it on your own chats', body: 'Sign in with Telegram\'s QR code or your phone number. There is no TMPlayer account.', href: '/download/', label: 'Get TMPlayer' },
  faq: [
    { q: 'Does signing in to TMPlayer sign me out of Telegram Web?', a: 'No. Each app is its own session. TMPlayer appears in Telegram\'s list of devices, and you can end it there at any time. <a href="/security/">The security page</a> shows how.' },
    { q: 'Can TMPlayer send or read my messages?', a: 'It shows the videos in your chats. It never sends, forwards, joins or reports, and what it writes to Telegram is listed on <a href="/privacy/">the privacy page</a>.' },
    { q: 'Why would a video play in TMPlayer but not in Telegram Web?', a: 'A browser plays only the formats it was built with. MKV files, HEVC video and some surround sound formats are the usual cases. The apps carry their own decoders for them.' },
    { q: 'Is the web version of TMPlayer the same as the app?', a: 'It is a beta with fewer abilities: it always streams, keeps the video in memory while it plays, and cannot cast. It is a good first try because nothing is installed.' },
  ],
  more: [cardDesktop, cardWebApp, cardFormats],
};

export const telegramDesktop: Article = {
  path: '/alternatives/telegram-desktop/',
  hub: HUB,
  crumb: 'Telegram Desktop',
  title: 'Telegram Desktop or TMPlayer for watching videos',
  description: 'Telegram Desktop is the computer app for chatting; TMPlayer for Windows, Mac and Linux is built for watching. What each does with MKV, subtitles, speed and shows.',
  h1: 'Telegram Desktop or TMPlayer,',
  em: 'on a computer',
  lede: 'Telegram Desktop is a full chat app that also plays video. TMPlayer does one thing, plays the videos in your chats, and goes further at it. Here is where the line falls, and why many people keep both.',
  art: 'desktop',
  datePublished: DAY,
  sections: [
    {
      id: 'glance',
      h: 'At a glance',
      blocks: [
        { p: CHECKED },
        {
          table: {
            caption: 'Telegram Desktop next to TMPlayer on a computer',
            head: ['', 'Telegram Desktop', 'TMPlayer desktop app'],
            rows: [
              ['What it is', 'Telegram\'s own app: chat, calls, channels, and a built-in player', 'A video player that reads your Telegram chats'],
              ['Runs on', 'Windows, macOS and Linux', 'Windows 10 and 11, macOS 26 on Apple Silicon, and Linux'],
              ['Chatting', 'Everything', 'Nothing. It cannot send messages'],
              ['A typical MP4', 'Plays in the app', 'Plays'],
              ['An MKV or other file the built-in player skips', 'Usually saved, then opened in whatever app your system picks', 'Plays straight from the chat, through the mpv engine bundled inside'],
              ['Starting before the download ends', 'Plays a video as it arrives', 'Starts in seconds, and skipping ahead re-aims the download'],
              ['Soundtrack and subtitles', 'Whatever its player menu offers', 'Choose the audio track, load your own subtitle file, search online, restyle subtitles'],
              ['Speed', 'Whatever its player menu offers', '0.5x to 3x in presets, and fine steps from 0.25x to 4x'],
              ['Where you stopped', 'Not a feature we know of', 'Resumes, and syncs between your devices if you switch it on'],
              ['Shows', 'One long chat list', 'Episodes grouped under the show, with a Continue watching row'],
              ['Price', 'Free', 'Free and open source (GPL-3.0)'],
            ],
          },
        },
      ],
    },
    {
      id: 'wins',
      h: 'When each one wins',
      blocks: [
        { h3: 'Telegram Desktop wins when' },
        { ul: [
          'you are in the middle of a conversation and the video is a quick reply',
          'you need to send, forward, pin or search messages',
          'you want one app for everything, and the video is a plain MP4',
        ] },
        { h3: 'TMPlayer wins when' },
        { ul: [
          'the video will not open in Telegram, or opens in some other program',
          'you are working through a course or a show, and want the order, the speed and your place kept',
          'you want a second soundtrack or subtitles in your own language',
          'you want the same library on your TV afterwards: the same chats, one sign in',
        ] },
      ],
    },
    {
      id: 'both',
      h: 'Using both at once',
      blocks: [
        { p: 'Both can be signed in to the same account at the same time. Telegram Desktop stays where you talk; TMPlayer is where you press play. Neither takes over the other\'s files, and TMPlayer keeps its own downloads in a folder you choose.' },
        { p: 'TMPlayer is not a replacement for the Telegram app on the computer: there is no message list, no composer and no calls.' },
        { note: 'A chat that does not allow saving plays in TMPlayer but cannot be downloaded from it, the same as in Telegram itself.' },
      ],
    },
  ],
  cta: { after: 'wins', title: 'TMPlayer for your computer', body: 'A free download for Windows, macOS and Linux. It signs in with a QR code from your phone.', href: '/desktop/', label: 'See the desktop app' },
  faq: [
    { q: 'Does TMPlayer need Telegram Desktop installed?', a: 'No. It signs in to your account itself, through Telegram\'s own library, and appears under Devices in Telegram.' },
    { q: 'Can I keep using Telegram Desktop while TMPlayer is signed in?', a: 'Yes. Telegram allows several sessions, and your other apps stay signed in.' },
    { q: 'Will TMPlayer use my downloads from Telegram Desktop?', a: 'No. Each app keeps its own files. You can save a video from TMPlayer to a folder you choose, and hand a finished download to another app with <em>Open in another app</em>.' },
    { q: 'What if my video is an MKV with two soundtracks?', a: 'Open it in TMPlayer, pick the track in the player, and it is remembered for the next episode of that show.' },
  ],
  more: [cardWeb, cardDesktopApp, cardVlc],
};

export const vlc: Article = {
  path: '/alternatives/vlc/',
  hub: HUB,
  crumb: 'VLC',
  title: 'VLC or TMPlayer for Telegram videos',
  description: 'VLC plays almost any file you have saved, but it cannot sign in to Telegram. How to use VLC with Telegram videos, what TMPlayer does differently, and when to pick each.',
  h1: 'VLC or TMPlayer',
  em: 'for Telegram videos',
  lede: 'VLC is a player for files. It cannot open a chat. So a Telegram video must first reach VLC as a saved file, and that is the whole difference between the two. Here is how they compare and how to use them together.',
  art: 'compare',
  datePublished: DAY,
  sections: [
    {
      id: 'why',
      h: 'Why VLC cannot open a chat',
      blocks: [
        { p: 'VLC reads files on your device and addresses on the network. A Telegram video is neither: it lives in your account, and only an app that is signed in can ask Telegram for it. VLC has no Telegram sign in.' },
        { h3: 'The way that works: save it, then open it' },
        { ol: [
          'In the Telegram app, save the video to your device.',
          'Open VLC and open that file.',
        ] },
        { p: 'That is safe and simple, at the cost of waiting for the whole file before you press play, and keeping a full copy afterwards. The <a href="/guides/external-player-for-telegram/">external player guide</a> shows how to make the hand-off a single step from TMPlayer.' },
        { p: 'There is a second route: a link made by a third-party tool, opened in VLC as a network stream. We do not recommend it. <a href="/alternatives/stream-bots/">The stream bots page</a> explains why.' },
      ],
    },
    {
      id: 'glance',
      h: 'At a glance',
      blocks: [
        { p: CHECKED },
        {
          table: {
            caption: 'VLC next to TMPlayer',
            head: ['', 'VLC', 'TMPlayer'],
            rows: [
              ['What it is', 'A free, open source player for files and streams', 'A free, open source player for the videos in your Telegram chats'],
              ['Signs in to Telegram', 'No', 'Yes, with a QR code or your phone number'],
              ['Needs the whole file first', 'Yes, unless you give it a stream link', 'No: it streams while you watch and keeps only the part you watch'],
              ['Range of formats', 'Very wide, old and unusual formats included', 'Wide. On computers it plays WMV, RealMedia and Ogg video too; on Android these open in another app'],
              ['Works offline', 'Yes, on any saved file', 'Yes, on videos you have saved to the device'],
              ['Copy left on your device', 'A full one, because you saved it', 'None by default; you choose which videos to keep'],
              ['Shows, seasons, Continue watching', 'You manage the files', 'Built from the chat: episodes grouped, your place remembered'],
              ['Runs on', 'Almost every platform', 'Android phone and TV, Fire TV, Windows, macOS, Linux, iPhone and iPad by sideloading, and a web beta'],
            ],
          },
        },
      ],
    },
    {
      id: 'wins',
      h: 'When each one wins',
      blocks: [
        { h3: 'VLC wins when' },
        { ul: [
          'you already have the file saved, from anywhere, and want one player for everything on the device',
          'you need a format TMPlayer does not read',
          'you want your own tweaks to filters, equalizer or video effects',
        ] },
        { h3: 'TMPlayer wins when' },
        { ul: [
          'the video is still in Telegram and you want to start it now',
          'you watch many videos from the same chats and want them kept in order',
          'you are on a TV with a remote, where saving files to open elsewhere is a chore',
        ] },
        { p: 'On Android, TMPlayer even carries a VLC engine you can switch to under Settings, Playback, for files its default engine struggles with, so you do not have to leave the app.' },
      ],
    },
  ],
  cta: { after: 'glance', title: 'Skip the saving step', body: 'Open the video straight from your chat, and still send a finished file to VLC if you want to.', href: '/guides/external-player-for-telegram/', label: 'The external player guide' },
  faq: [
    { q: 'Can I make Telegram open its videos in VLC?', a: 'Telegram\'s apps open a saved file with whatever your system uses for that kind of file, so changing the default app for videos on your computer decides it. TMPlayer\'s <a href="/guides/external-player-for-telegram/">external player guide</a> covers the TMPlayer side.' },
    { q: 'Is VLC better than TMPlayer at playing files?', a: 'VLC reads more unusual formats. TMPlayer reads your chats. For the ordinary video and sound formats in Telegram they both do the job, so the choice is about how the video gets to the player.' },
    { q: 'Does TMPlayer use VLC?', a: 'On Android it can: a VLC engine is one of the player engines you can pick in Settings. It is not a separate program you need to install.' },
    { q: 'Can I hand a finished download to VLC from TMPlayer?', a: 'Yes. On Android, set the default player to Ask every time or Always. On the desktop apps, <em>Open in another app</em> appears for a video that has finished downloading.' },
  ],
  more: [cardExternal, cardBots, cardFormats],
};

export const streamBots: Article = {
  path: '/alternatives/stream-bots/',
  hub: HUB,
  crumb: 'Stream bots',
  title: 'Stream bots and file-to-link tools: the risks',
  description: 'File-to-link and stream bots turn a Telegram video into a web link. What they do with your file, the risks of using one, and what to use for watching instead.',
  h1: 'Stream bots and file-to-link tools:',
  em: 'what to know first',
  lede: 'A stream bot takes a video you send it and gives you back a web link you can open in a player or a browser. That is handy, and it is also a stranger handling your file. We do not name or link any of them, and this page explains why.',
  art: 'link-risk',
  datePublished: DAY,
  sections: [
    {
      id: 'what',
      h: 'What these bots do',
      blocks: [
        { p: 'You forward a video to a bot. The bot, which is a program run by whoever built it, fetches the file on its own servers and makes a link that serves it over the web. Open the link in a player that accepts web addresses and the video plays.' },
        { p: 'Bots are an ordinary Telegram feature, and some are made carefully. The point is not that every bot is bad. It is that you hand over the file, and you rely on its operator for everything after that.' },
      ],
    },
    {
      id: 'risks',
      h: 'The risks',
      blocks: [
        { ul: [
          '<strong>The operator holds your file.</strong> The video passes through, and may be kept on, a server you know nothing about, under rules you did not read.',
          '<strong>A link is a key.</strong> Anyone who gets the address can usually open it. If you paste it into a group or a forum, the video goes with it.',
          '<strong>Links die.</strong> Bots go offline, change owners, hit limits or are shut down. The link you saved last month may be gone, and so may the video behind it.',
          '<strong>The operator sees what you send.</strong> What they do with the files, and whether they look at them, is up to them, not Telegram.',
          '<strong>Chats that do not allow saving.</strong> If a chat blocks saving, it blocks it for a reason. Forwarding its videos to a third party works against what the person who shared them asked for, and we do not suggest it.',
        ] },
      ],
    },
    {
      id: 'glance',
      h: 'Side by side',
      blocks: [
        {
          table: {
            caption: 'A stream bot next to TMPlayer',
            head: ['', 'A stream bot', 'TMPlayer'],
            rows: [
              ['Where the video goes', 'To the bot\'s servers, then to you', 'Straight from Telegram to your device, with no TMPlayer server in between'],
              ['Who can see it', 'The operator, and anyone with the link', 'You and Telegram. Chats that do not allow saving play only inside the app'],
              ['Sign in', 'None, which is why the link works for others too', 'Your own Telegram account, which you can end in Telegram\'s Devices list'],
              ['Lasts', 'As long as the operator keeps it up', 'As long as the video is in the chat'],
              ['Source', 'Often closed', 'Open source, GPL-3.0'],
            ],
          },
        },
      ],
    },
    {
      id: 'when',
      h: 'When a bot makes sense',
      blocks: [
        { p: 'If you have a video of your own, nothing private, and you want to share it as a link for a few days, a bot you trust and understand can be fine. Read what its operator says it does with files, and treat the link like a password.' },
        { p: 'For watching what is already in your chats, you do not need a link at all. A player that signs in to your account reads the chat directly, so the video never leaves Telegram on its way to you.' },
      ],
    },
  ],
  cta: { after: 'when', title: 'Watch without a link', body: 'TMPlayer streams from your chat with no middleman. Nothing is uploaded anywhere.', href: '/download/', label: 'Get TMPlayer' },
  faq: [
    { q: 'Is it safe to use a stream bot?', a: 'It depends on the bot and what you send it. Treat the file as handed over to a stranger and the link as a shared password. For private videos, we would not.' },
    { q: 'Can I share a TMPlayer link with someone?', a: 'No. TMPlayer plays from your own signed-in account and has no server of its own that holds your videos, so there is nothing for a link to point at.' },
    { q: 'What if the video is in a chat that does not allow saving?', a: 'It plays in TMPlayer and cannot be saved from it, as in Telegram itself. We have no way around that, and do not offer one.' },
    { q: 'Why does a link stop working?', a: 'Because it points at a server somebody has to keep running. When they stop, or the file expires, the address goes dead.' },
  ],
  more: [cardVlc, cardSecurity, cardWebApp],
};

export const compare = { 'telegram-web': telegramWeb, 'telegram-desktop': telegramDesktop, vlc, 'stream-bots': streamBots };
