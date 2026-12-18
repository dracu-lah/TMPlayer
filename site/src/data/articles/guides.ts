// The guides for the problems people search for (2026-12-10): English only, in literal English,
// like the troubleshooting guides, so a new guide never lowers a language's share of the catalog.
// Each one says what Telegram's own apps do first, then where TMPlayer helps, and every TMPlayer
// claim is a menu or setting the app has (core/src/commonMain/resources/i18n/en.json): Playing
// videos (Stream, Download while playing), Download the whole video first, Keep the next episode,
// Pause downloads while playing, Storage location, Save to folder, Save to gallery, Save to device
// (web), Sync across my devices, Playback speed, Play the next episode automatically, Continue
// watching, Open in another app, Default player. Topics follow the research in
// private/plans/site-vs-tgplayer.md; the words are ours. "Video", never "movie".
import type { Article } from '../../components/article/types';

const HUB = { name: 'Guides', path: '/guides/' };
const DL = { title: 'Play it in TMPlayer', body: 'Free and open source, for Android phones and TVs, Fire TV, Windows, macOS, Linux and iPhone, with a web beta that needs no install.', href: '/download/', label: 'Download TMPlayer' };

export const GUIDES: Article[] = [
  {
    path: '/guides/telegram-video-not-playing/',
    hub: HUB,
    crumb: 'Video not playing',
    title: 'Telegram video not playing? Find the fix by symptom',
    description: 'A Telegram video shows a black screen, has no sound, says it cannot be played or never starts? Pick what you see and go straight to the fix that matches.',
    h1: 'Telegram video not playing?',
    em: 'Start with what you see.',
    lede: 'A video that will not play almost always shows one of a few symptoms, and each has its own cause. Pick yours below: every line leads to the steps for that case, so you do not have to read the rest.',
    art: 'guide-not-playing',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'pick',
        h: 'Pick what you see',
        blocks: [
          { symptoms: [
            { see: 'Black screen, but the sound plays', why: 'The picture uses a codec this device or browser cannot decode, often HEVC (H.265).', fix: 'Fix the picture', href: '/troubleshooting/sound-without-picture/' },
            { see: 'Picture, but no sound', why: 'The soundtrack is AC-3, E-AC-3 or DTS, which many browsers and phones do not decode.', fix: 'Fix the sound', href: '#no-sound' },
            { see: '"This video cannot be played" in Telegram Web', why: 'The browser cannot open this file type or codec, so Telegram Web stops.', fix: 'Read the Telegram Web guide', href: '/guides/telegram-web-video-cannot-be-played/' },
            { see: 'It shows as a file to download', why: 'It was sent as a file (often MKV), not as a video, so Telegram does not stream it.', fix: 'Play files without converting', href: '#sent-as-file' },
            { see: 'It never starts, or keeps loading', why: 'The connection, the space on the device or a slow download.', fix: 'Get it to start', href: '/troubleshooting/video-will-not-start/' },
            { see: 'It stutters, freezes or skips', why: 'The line, the device or the file itself.', fix: 'Smooth it out', href: '/troubleshooting/video-stutters/' },
            { see: 'Downloads stopped, storage full', why: 'The device ran out of room for the video.', fix: 'Free the space', href: '/troubleshooting/phone-storage-full/' },
          ] },
          { note: 'The fixes on the troubleshooting pages are written for TMPlayer. The two sections below cover what you can try in Telegram\'s own apps first.' },
        ],
      },
      {
        id: 'no-sound',
        h: 'Picture but no sound',
        blocks: [
          { p: 'When the picture plays and the sound does not, the soundtrack is usually in a format the player cannot decode. Dolby Digital (AC-3), Dolby Digital Plus (E-AC-3) and DTS are common in larger files and are often missing from browsers and from some phones.' },
          { p: 'In Telegram\'s own apps there is no switch for this: the app hands the sound to the system, and if the system has no decoder there is silence. Telegram Desktop handles more formats than Telegram Web, so trying the same video there is a quick test.' },
          { p: 'TMPlayer\'s native apps decode these soundtracks in software, and a file with more than one soundtrack lets you pick another one under <strong>Audio</strong> in the player. With <strong>Audio passthrough</strong> on, a TV or receiver that takes Dolby and DTS gets the sound as it is. The <a href="/formats/dolby-dts-sound/">page on Dolby and DTS sound</a> has the details.' },
        ],
      },
      {
        id: 'sent-as-file',
        h: 'A video that arrives as a file',
        blocks: [
          { p: 'Telegram treats a video in one of two ways. Sent as a video, it gets a preview and plays as it arrives. Sent as a file (common for MKV, AVI and large MP4 files), it shows a file icon, and Telegram\'s apps want to download it first and then hand it to another app.' },
          { p: 'TMPlayer plays both the same way: it reads the file straight from the chat and starts while it is still arriving, MKV included, with its subtitle and audio tracks. Nothing is converted and nothing is uploaded anywhere. See <a href="/formats/mkv/">MKV files from Telegram</a>.' },
          { p: 'A video posted in pieces (Name.part001, Name.mkv.001) plays once every piece is in the chat; TMPlayer says which piece is missing. A video inside a compressed ZIP or RAR has to be unpacked first. <a href="/guides/split-large-video-for-telegram/">Splitting a large video</a> without compressing it avoids that.' },
        ],
      },
      {
        id: 'telegram-apps',
        h: 'Quick checks in Telegram\'s own apps',
        blocks: [
          { ul: [
            'Update the Telegram app: older versions miss formats and fixes.',
            'Try another Telegram app: a video that fails in Telegram Web often plays in Telegram Desktop or on a phone.',
            'Let it finish downloading: a file that is still arriving can fail to open in another player.',
            'On a phone, check the free space: Telegram needs room in its cache for the video.',
            'If a chat does not allow saving, its videos play only inside Telegram, and no other player can open them either.',
          ] },
        ],
      },
    ],
    cta: { after: 'sent-as-file', ...DL },
    faq: [
      { q: 'Why does a video play on my phone but not on my computer?', a: 'The phone and the browser on the computer have different decoders. A phone often decodes HEVC in hardware where a browser cannot, and the reverse happens with some sound formats. Telegram Desktop or a player that decodes in software, such as TMPlayer, plays more of them.' },
      { q: 'Do I need to convert the video?', a: 'Usually not. Converting costs time and quality. A player that reads the format directly plays the file as it is, MKV and HEVC included.' },
      { q: 'Can TMPlayer play videos from chats that do not allow saving?', a: 'It plays them inside TMPlayer, as Telegram does, and does not save or export them: the chat\'s rule stays in force.' },
      { q: 'Is TMPlayer made by Telegram?', a: 'No. It is an independent, open source app that signs in to your own Telegram account and plays the videos already in your chats.' },
    ],
    more: [
      { href: '/guides/telegram-web-video-cannot-be-played/', title: 'Telegram Web video error', body: 'What the message means and the ways around it.', art: 'guide-web-error' },
      { href: '/troubleshooting/video-will-not-start/', title: 'A video will not start', body: 'The connection, the space and the player, in the order to check them.', art: 'error' },
      { href: '/formats/', title: 'What plays where', body: 'The formats each TMPlayer app plays, on TV, phone, computer and the web.', art: 'format-mkv' },
    ],
  },

  {
    path: '/guides/telegram-web-video-cannot-be-played/',
    hub: HUB,
    crumb: 'Telegram Web video error',
    title: 'Telegram Web "video cannot be played": why and fixes',
    description: 'Telegram Web says a video cannot be played, or only offers a download? Why the browser refuses it, and four ways to watch it anyway without converting.',
    h1: 'Telegram Web says the video',
    em: 'cannot be played',
    lede: 'Telegram Web runs inside your browser, so it can only play what the browser itself can decode. When a video uses something the browser lacks, Telegram Web stops with an error or offers the file as a download.',
    art: 'guide-web-error',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'why',
        h: 'Why the browser refuses it',
        blocks: [
          { p: 'A video file is a container (MP4, MKV, AVI) holding a picture track, one or more sound tracks and sometimes subtitles. A browser has to understand all of them. The usual reasons it cannot:' },
          { table: {
            caption: 'Common causes, by part of the file',
            head: ['Part of the file', 'What trips the browser', 'Typical result'],
            rows: [
              ['Container', 'MKV, AVI or TS instead of MP4 or WebM', 'Offered as a download'],
              ['Picture', 'HEVC (H.265) without hardware support, older codecs such as XviD', 'Black screen or an error'],
              ['Sound', 'AC-3, E-AC-3 or DTS', 'Picture with no sound'],
              ['Size', 'A very large file over a slow line', 'Endless loading'],
            ],
          } },
          { p: 'Nothing is wrong with your account or the file. The same video often plays in Telegram Desktop or on a phone, which decode more formats than a browser does.' },
        ],
      },
      {
        id: 'ways-out',
        h: 'Four ways to watch it',
        blocks: [
          { steps: [
            { h: 'Open it in Telegram Desktop or on your phone', p: 'Telegram\'s installed apps decode more than the browser. Desktop plays many MKV and HEVC files directly or downloads them for your system player.' },
            { h: 'Try another browser', p: 'Browsers differ: support for HEVC depends on the browser, its version and the graphics hardware. Updating the browser and the graphics driver sometimes adds it.' },
            { h: 'Download it and use a desktop player', p: 'Save the file and open it in a player that decodes everything, such as VLC or mpv. This needs the whole file on disk first, and it does not work in chats that do not allow saving.' },
            { h: 'Play it in a player made for Telegram', p: 'TMPlayer signs in to your account and plays the video from the chat as it arrives, decoding MKV, HEVC and Dolby sound in software in its native apps. Nothing to convert, nothing kept unless you ask.' },
          ] },
        ],
      },
      {
        id: 'web-beta',
        h: 'What TMPlayer\'s own web beta can and cannot do',
        blocks: [
          { p: 'TMPlayer also has a web beta at web.tmplayer.org, and it lives under the same browser rules, so it is honest about them. It plays MP4, MOV and WebM directly, repackages MKV and TS into MP4 inside the browser, and converts an HEVC picture to H.264 on the fly when the browser cannot decode it.' },
          { p: 'When a file still cannot play in the browser, it says why (for example, which codec the browser lacks) and points to the app instead of failing silently. The installed apps for TV, phone and computer have none of these limits.' },
        ],
      },
    ],
    cta: { after: 'ways-out', ...DL },
    howTo: { section: 'ways-out' },
    faq: [
      { q: 'Is the video broken?', a: 'Almost never. The browser lacks a decoder for one part of the file. The same video usually plays in an installed app.' },
      { q: 'Will converting it help?', a: 'It works, but it takes time, needs the whole file and loses some quality. A player that reads the format directly is quicker.' },
      { q: 'Does signing in to another player sign me out of Telegram Web?', a: 'No. Each app that signs in is its own session, listed under Devices in Telegram\'s settings, where you can end any of them.' },
      { q: 'Why does it ask me to download instead of playing?', a: 'Telegram Web offers a download when the file was sent as a file, or when the container is one the browser does not play, such as MKV.' },
    ],
    more: [
      { href: '/guides/telegram-video-not-playing/', title: 'Video not playing', body: 'Pick the symptom you see and go to its fix.', art: 'guide-not-playing' },
      { href: '/formats/hevc/', title: 'HEVC black screen', body: 'Why HEVC needs hardware or software decoding, and where each works.', art: 'format-hevc' },
      { href: '/web/', title: 'TMPlayer on the web', body: 'The browser beta: what it plays and what it hands to the app.', art: 'web' },
    ],
  },

  {
    path: '/guides/watch-telegram-videos-without-downloading/',
    hub: HUB,
    crumb: 'Watch without downloading',
    title: 'Watch Telegram videos without downloading them first',
    description: 'How streaming works in Telegram, how to stop automatic downloads on phone, desktop and web, and how to play big files from your chats without filling the device.',
    h1: 'Watch Telegram videos',
    em: 'without downloading first',
    lede: 'Telegram can play a video while it arrives, but not every video, and its apps also keep copies in a cache that grows. Here is how streaming works, how to keep the cache small, and how to stream files Telegram itself will not.',
    art: 'guide-streaming',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'how',
        h: 'Streaming and downloading are not the same',
        blocks: [
          { p: 'Streaming plays the part of a video you are watching as it arrives, so playback starts in seconds. Downloading fetches the whole file first and keeps it. Telegram streams videos that were sent as videos. A file sent as a document, often an MKV, usually has to download first.' },
          { p: 'Even a streamed video is kept for a while in Telegram\'s cache, which is why a phone fills up after a few long videos.' },
          { p: 'Read more: <a href="https://nevil.dev/blog/telegram-video-before-it-finishes-downloading">how a Telegram video can play before it finishes downloading</a>.' },
        ],
      },
      {
        id: 'auto-download',
        h: 'Stop automatic downloads in Telegram',
        blocks: [
          { ul: [
            '<strong>Android and iPhone:</strong> Settings, Data and Storage, Automatic Media Download. Turn videos and files off for mobile data and, if you like, for Wi-Fi too.',
            '<strong>Telegram Desktop:</strong> Settings, Advanced, Automatic media download. Untick videos and files for private chats, groups and channels.',
            '<strong>Telegram Web:</strong> recent versions have similar switches in their settings; a browser keeps less in its cache anyway.',
            '<strong>Cache:</strong> Data and Storage, Storage Usage lets you clear it and set how long media is kept.',
          ] },
        ],
      },
      {
        id: 'tmplayer',
        h: 'Stream every video in TMPlayer',
        blocks: [
          { p: 'TMPlayer streams every video in your chats, including the ones sent as files: MKV, MP4, AVI and TS start in seconds, and seeking to a part that has not arrived yet jumps straight there instead of waiting for the rest.' },
          { p: 'How much it keeps is your choice, under Settings, <strong>Playing videos</strong>:' },
          { table: {
            head: ['Choice', 'What it keeps', 'Good for'],
            rows: [
              ['Stream', 'Only the part you are watching', 'Full phones and small TV sticks (the default)'],
              ['Download while playing', 'The whole video, as it plays', 'Seeking back and forth, watching again'],
            ],
          } },
          { p: 'For a slow connection there is also <strong>Download the whole video first</strong>, and <strong>Keep the next episode</strong> fetches the next one in a series ahead of time. In the web beta, Stream is always on and the video is held in memory only.' },
        ],
      },
      {
        id: 'data',
        h: 'Data use',
        blocks: [
          { p: 'Streaming does not save data: watching a whole video moves about as much as downloading it. What it saves is storage, and time before the picture starts. On mobile data, watch the speed and the size shown in the player.' },
        ],
      },
    ],
    cta: { after: 'tmplayer', ...DL },
    faq: [
      { q: 'Does streaming use less data than downloading?', a: 'Only if you stop early. Watching all of a video transfers about the whole file either way.' },
      { q: 'Why does Telegram download some videos before playing?', a: 'Videos sent as files, rather than as videos, are not streamed by Telegram\'s apps. TMPlayer streams both kinds.' },
      { q: 'Where does TMPlayer keep what it streams?', a: 'In its own cache on the device. With Stream it keeps only the part you are watching; Downloads, Free up space clears what is left.' },
      { q: 'Can I seek to the end of a video that has not arrived?', a: 'Yes. TMPlayer asks Telegram for that part of the file directly, so the jump takes about as long as a normal start.' },
    ],
    more: [
      { href: '/guides/telegram-download-speed/', title: 'Telegram download speed', body: 'Why videos arrive slowly and what actually helps.', art: 'guide-speed' },
      { href: '/guides/save-telegram-videos/', title: 'Save Telegram videos', body: 'Keep a copy on each device, and where the files go.', art: 'guide-download' },
      { href: '/troubleshooting/phone-storage-full/', title: 'Storage full', body: 'When downloads stop because the device is out of room.', art: 'downloads' },
    ],
  },

  {
    path: '/guides/telegram-download-speed/',
    hub: HUB,
    crumb: 'Download speed',
    title: 'Telegram download speed: why it is slow and what helps',
    description: 'Why Telegram videos download slowly without Premium, the other causes (network, VPN, other transfers), what helps, and what a player can and cannot change.',
    h1: 'Telegram download speed:',
    em: 'why it is slow',
    lede: 'A video that crawls in Telegram is usually not your connection alone. Telegram limits download speed for accounts without Premium, and a few other things slow it further. Here is what you can change and what you cannot.',
    art: 'guide-speed',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'premium',
        h: 'The limit for accounts without Premium',
        blocks: [
          { p: 'Telegram Premium lists faster downloads among its features, and accounts without it are held to a lower speed on Telegram\'s servers. The limit is applied by Telegram, so it is the same in every app that signs in to your account.' },
          { note: 'No app can lift this limit, and an app that claims to is not telling the truth. TMPlayer does not try: when a video arrives slowly for this reason, it says so.' },
        ],
      },
      {
        id: 'other-causes',
        h: 'Other causes worth checking',
        blocks: [
          { ul: [
            '<strong>The connection:</strong> Wi-Fi far from the router, mobile data with a weak signal, or a busy network at home.',
            '<strong>A VPN or proxy:</strong> it adds a detour; try with it off, or pick a server closer to you.',
            '<strong>Other transfers:</strong> several downloads at once share the same speed. Pausing the others helps the one you are watching.',
            '<strong>A freshly posted video:</strong> a large file that was just uploaded can be slow for a while.',
            '<strong>Telegram\'s data centre:</strong> your account and the file can live in different regions, which adds distance.',
          ] },
        ],
      },
      {
        id: 'what-helps',
        h: 'What helps',
        blocks: [
          { steps: [
            { h: 'Watch the speed, not the wheel', p: 'Check how fast the file is actually arriving. At zero the network is the cause; a low steady number is usually the account limit.' },
            { h: 'One transfer at a time', p: 'Pause other downloads and uploads while you watch, in Telegram and on the rest of the network.' },
            { h: 'Start sooner, not faster', p: 'Streaming starts playback as soon as the first part arrives, so a slow line still plays if the speed is above the video\'s bitrate.' },
            { h: 'Fetch ahead', p: 'For a series, getting the next video while you watch the current one hides the wait.' },
          ] },
        ],
      },
      {
        id: 'tmplayer',
        h: 'What TMPlayer does about it',
        blocks: [
          { ul: [
            'Shows the download speed and how much has arrived while the controls are up, and in Downloads on Android.',
            'Says plainly when Telegram\'s limit for accounts without Premium is why a video is slow.',
            'Fetches the start of a video when you press Play or focus it on the TV, so playback begins sooner.',
            '<strong>Keep the next episode</strong> fetches the next one in a series ahead of time.',
            '<strong>Pause downloads while playing</strong> gives the video you are watching the whole line.',
            'Runs downloads one at a time, so the one you care about is not split with others.',
          ] },
          { p: 'None of this raises Telegram\'s limit. It makes the time you wait shorter and tells you why.' },
        ],
      },
      {
        id: 'limits',
        h: 'Size limits',
        blocks: [
          { p: 'Telegram accepts files up to 2 GB, or 4 GB with Premium. Telegram does not set a total storage limit for what you keep in your chats.' },
        ],
      },
    ],
    cta: { after: 'tmplayer', ...DL },
    howTo: { section: 'what-helps' },
    faq: [
      { q: 'Does a different app download faster?', a: 'Not past Telegram\'s limit. An app can start playback sooner and fetch ahead, which feels faster, but the speed cap is the same for every app on the same account.' },
      { q: 'Does a VPN make Telegram faster?', a: 'Rarely. It can help where Telegram is blocked or throttled, but usually it adds a detour.' },
      { q: 'Why is one video fast and another slow?', a: 'Files live on different servers, and a file that was just posted can be slow at first.' },
      { q: 'How big can a Telegram video be?', a: 'Up to 2 GB per file, or 4 GB with Telegram Premium.' },
    ],
    more: [
      { href: '/guides/watch-telegram-videos-without-downloading/', title: 'Watch without downloading', body: 'Start in seconds, and keep the cache small.', art: 'guide-streaming' },
      { href: '/troubleshooting/telegram-blocked-on-this-network/', title: 'Telegram blocked on this network', body: 'Another network, a proxy by link or by hand.', art: 'chats' },
      { href: '/troubleshooting/video-will-not-start/', title: 'A video will not start', body: 'When it stays on the loading screen.', art: 'error' },
    ],
  },

  {
    path: '/guides/save-telegram-videos/',
    hub: HUB,
    crumb: 'Save videos',
    title: 'How to save Telegram videos on phone, PC and Mac',
    description: 'Save a Telegram video on Android, iPhone, Windows, macOS, Linux and the web: the menus, where the files end up, and what to do when saving is blocked.',
    h1: 'Save Telegram videos',
    em: 'on every device',
    lede: 'Every Telegram app can save a video from a chat, but the menu and the place the file lands differ on each device. Here they are side by side, plus what TMPlayer adds when you want a copy that stays.',
    art: 'guide-download',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'telegram',
        h: 'In Telegram\'s own apps',
        blocks: [
          { table: {
            head: ['Device', 'How', 'Where it goes'],
            rows: [
              ['Android', 'Open the video, the three dots menu, Save to Gallery or Save to Downloads', 'A Telegram album in the gallery, or Downloads'],
              ['iPhone and iPad', 'Open the video, the share button, Save Video', 'The Photos app'],
              ['Windows, macOS, Linux (Telegram Desktop)', 'Right click the video, Save As', 'The folder you pick; the default is Downloads, Telegram Desktop'],
              ['Telegram Web', 'Open the video, the download button', 'The browser\'s download folder'],
            ],
          } },
          { p: 'Menus move a little between versions; the words above are the ones the apps use today.' },
        ],
      },
      {
        id: 'blocked',
        h: 'When saving is blocked',
        blocks: [
          { p: 'A channel or group can turn on protected content, which stops saving and forwarding. Telegram\'s apps then hide the save option, and no other app can save from that chat either. That is the chat owner\'s choice, and the only fix is to ask them.' },
          { p: 'TMPlayer plays those videos inside the app like Telegram does, and says "This chat does not allow saving, so it plays here only."' },
        ],
      },
      {
        id: 'tmplayer',
        h: 'Saving with TMPlayer',
        blocks: [
          { ul: [
            '<strong>Android phone and TV:</strong> <strong>Download</strong> keeps a video in TMPlayer\'s Downloads; <strong>Save to folder</strong> and <strong>Save to gallery</strong> copy it out. <strong>Storage location</strong> in Settings moves where TMPlayer keeps its files, a memory card included.',
            '<strong>Windows, macOS, Linux:</strong> Download keeps it in the folder you chose for TMPlayer\'s files, and Open in another app hands a finished file to your other player.',
            '<strong>Web beta:</strong> <strong>Save to device</strong> hands the file to the browser\'s downloads.',
            '<strong>Several at once:</strong> select videos and choose <strong>Download selected</strong>, or in a series <strong>Download season</strong>; the queue runs one at a time, with Pause all and Resume all.',
          ] },
          { p: 'Before a download, TMPlayer checks the free space and says how much is needed. Saving to a FAT32 memory card warns about its 4 GB per file limit.' },
        ],
      },
      {
        id: 'size-speed',
        h: 'Size and speed',
        blocks: [
          { p: 'A file can be up to 2 GB, or 4 GB with Telegram Premium, and accounts without Premium download more slowly. The <a href="/guides/telegram-download-speed/">download speed guide</a> covers what helps.' },
        ],
      },
    ],
    cta: { after: 'tmplayer', ...DL },
    faq: [
      { q: 'Where do Telegram videos go on Android?', a: 'Saved to the gallery they appear in a Telegram album; saved to Downloads they go to the Downloads folder. TMPlayer\'s own downloads stay in its Storage location until you copy them out.' },
      { q: 'Can I save a video from a channel that blocks saving?', a: 'No. The channel turned saving off, and respecting that is part of Telegram\'s rules. You can still watch it inside Telegram or TMPlayer.' },
      { q: 'Can I download a whole chat at once?', a: 'TMPlayer has Select all and Download selected, and Download season for a series; the downloads queue and run one at a time.' },
      { q: 'Do saved videos use my Telegram storage?', a: 'No. Telegram keeps the original in the chat; a saved copy only uses space on your device.' },
    ],
    more: [
      { href: '/guides/keep-videos-in-telegram/', title: 'Telegram as a video cloud', body: 'Keep your own videos in Saved Messages or a private channel.', art: 'guide-cloud' },
      { href: '/guides/telegram-download-speed/', title: 'Download speed', body: 'Why it is slow without Premium and what helps.', art: 'guide-speed' },
      { href: '/troubleshooting/phone-storage-full/', title: 'Storage full', body: 'Free up space and keep playing.', art: 'downloads' },
    ],
  },

  {
    path: '/guides/keep-videos-in-telegram/',
    hub: HUB,
    crumb: 'Telegram as a video cloud',
    title: 'Use Telegram as a video cloud: Saved Messages and more',
    description: 'Keep your own videos in Telegram: Saved Messages or a private channel, how much it holds, file sizes, naming, the inactivity rule and a second copy.',
    h1: 'Telegram as a',
    em: 'video cloud',
    lede: 'Telegram keeps whatever you send to it, with no total storage cap, which makes it a handy place for your own videos: recordings, lessons, family clips. A few habits keep that library easy to find and safe.',
    art: 'guide-cloud',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'where',
        h: 'Saved Messages or a private channel',
        blocks: [
          { table: {
            head: ['', 'Saved Messages', 'A private channel'],
            rows: [
              ['Who sees it', 'Only you', 'You, and anyone you invite'],
              ['Good for', 'A personal inbox of videos', 'A library by topic, one channel per subject'],
              ['Order', 'The order you sent them', 'The order you post them'],
              ['Sharing later', 'Forward one by one', 'Add a person to the channel'],
            ],
          } },
          { p: 'Make one private channel per topic (a course, a year of family clips) and keep Saved Messages for the rest.' },
        ],
      },
      {
        id: 'limits',
        h: 'What it holds',
        blocks: [
          { ul: [
            'No total storage limit: Telegram does not cap how much you keep in your chats.',
            'Each file up to 2 GB, or 4 GB with Premium. Larger videos have to be <a href="/guides/split-large-video-for-telegram/">split</a> or compressed.',
            'Send a video as a file to keep it exactly as it was; sent as a video, Telegram may compress it (<a href="/guides/send-videos-on-telegram-without-losing-quality/">how</a>).',
            'Uploads use the same connection as everything else; a large one goes faster on Wi-Fi with nothing else running.',
          ] },
        ],
      },
      {
        id: 'naming',
        h: 'Name things so you can find them',
        blocks: [
          { p: 'A clear file name and a caption make a library searchable. Start names with the topic and a number (Lesson 01, Trip 2026 part 2) so they sort in order, and add a line of caption with what is in it.' },
          { p: 'TMPlayer reads those names: videos with numbers group into episodes in order, sorting by <strong>Name A to Z</strong> or <strong>Oldest</strong> follows them, and its search covers every chat you choose.' },
        ],
      },
      {
        id: 'safety',
        h: 'Keep it safe',
        blocks: [
          { ul: [
            '<strong>Inactivity:</strong> Telegram deletes an account that stays away longer than the period set in Settings, Privacy and Security. Check that period and set it long enough.',
            '<strong>Auto-delete:</strong> make sure auto-delete is off for the chats that hold your library.',
            '<strong>Two-step verification:</strong> turn it on, so a stolen login code alone cannot open the account.',
            '<strong>A second copy:</strong> anything you cannot lose belongs in a second place too, such as a drive at home.',
          ] },
        ],
      },
      {
        id: 'watch',
        h: 'Watching your library',
        blocks: [
          { p: 'TMPlayer shows Saved Messages and the chats you pick on its Home, with <strong>Continue watching</strong> for what you started and <strong>Chats for Recently added</strong> to choose which chats feed the new row. It plays on the TV, phone and computer, and <strong>Sync across my devices</strong> keeps your place in step using one small file in your own Saved Messages.' },
        ],
      },
    ],
    cta: { after: 'naming', ...DL },
    faq: [
      { q: 'Is there a storage limit in Telegram?', a: 'Not for the total. Each file is limited to 2 GB, or 4 GB with Premium.' },
      { q: 'Does Telegram compress my videos?', a: 'A video sent as a video can be compressed. Send it as a file to keep the original.' },
      { q: 'Can Telegram delete my videos?', a: 'If the account is deleted after the inactivity period you set, everything in it goes. Keep that period long and stay signed in on a device you use.' },
      { q: 'Can others see my Saved Messages?', a: 'No. Saved Messages is visible only to you. A private channel is visible to the people you add.' },
    ],
    more: [
      { href: '/guides/telegram-course-lectures/', title: 'Course lectures', body: 'Watch in order, faster, and pick up where you stopped.', art: 'guide-courses' },
      { href: '/guides/save-telegram-videos/', title: 'Save Telegram videos', body: 'Keep a copy on each device too.', art: 'guide-download' },
      { href: '/troubleshooting/nothing-in-home/', title: 'Nothing in Home', body: 'When the library looks empty in TMPlayer.', art: 'chats' },
    ],
  },

  {
    path: '/guides/telegram-course-lectures/',
    hub: HUB,
    crumb: 'Course lectures',
    title: 'Watch Telegram course lectures in order, faster',
    description: 'Watch course lectures from Telegram in the right order, at 1.5x or 2x, and pick up where you stopped on any device, with tips for whoever posts the course.',
    h1: 'Course lectures from Telegram,',
    em: 'in order',
    lede: 'Courses shared in Telegram are long lists of videos: easy to lose your place in, slow at normal speed, and out of order when someone reposts one. Here is how to watch them well, in Telegram and in TMPlayer.',
    art: 'guide-courses',
    datePublished: '2026-12-10',
    sections: [
      {
        id: 'telegram',
        h: 'In Telegram\'s own apps',
        blocks: [
          { ul: [
            'Playback speed: Telegram\'s players offer a few speeds, up to 2x, from the speed button while a video plays.',
            'Order: a chat lists videos by when they were posted, newest at the bottom. Scroll up to the first lecture, or search the chat for its number.',
            'Your place: Telegram does not keep a list of the lectures you finished, so it is easy to lose track in a long course.',
          ] },
        ],
      },
      {
        id: 'tmplayer',
        h: 'In TMPlayer',
        blocks: [
          { steps: [
            { h: 'Pick the course\'s chat', p: 'Open the chat, or add it to Home with Add chats. Sort it by Oldest, or Name A to Z when the files carry lecture numbers; numbered files also group into episodes in order.' },
            { h: 'Set the speed once', p: 'Playback speed has 0.5x to 3x in steps, and a fine control from 0.25x to 4x. On a phone, Hold to speed up runs fast while your finger is down.' },
            { h: 'Let the next one start by itself', p: 'Play the next episode automatically moves on at the end of each lecture, with a countdown you can stop.' },
            { h: 'Pick up anywhere', p: 'Continue watching on Home holds every lecture you started, and Watched marks the finished ones. Sync across my devices carries your place between TV, phone and computer.' },
          ] },
        ],
      },
      {
        id: 'notes',
        h: 'Taking notes',
        blocks: [
          { p: 'On a computer, TMPlayer\'s keyboard shortcuts keep your hands on the keys: speed up, slow down and reset, jump 5 or 10 seconds, and take a screenshot of the slide without the subtitles. The full list is under Keyboard shortcuts in the player. On a phone, Picture in picture keeps the lecture in a corner where your device offers it.' },
        ],
      },
      {
        id: 'posting',
        h: 'Tips for whoever posts the course',
        blocks: [
          { ul: [
            'Number every file the same way: Lesson 01, Lesson 02, with the leading zero, so names sort correctly.',
            'Post in order, and repost a corrected lecture with the same number.',
            'Send lectures as files to keep their quality, and keep each under 2 GB.',
            'Put the course\'s outline in a pinned message with the lecture numbers.',
          ] },
        ],
      },
    ],
    cta: { after: 'tmplayer', ...DL },
    howTo: { section: 'tmplayer' },
    faq: [
      { q: 'Can I watch lectures at 2x in Telegram?', a: 'Yes, Telegram\'s players offer speeds up to 2x. TMPlayer goes up to 3x in steps and 4x with the fine control.' },
      { q: 'How do I play lectures in the right order?', a: 'Sort the chat by Oldest, or by Name A to Z when the files are numbered. Numbered files also group into episodes.' },
      { q: 'Does my place carry over from TV to phone?', a: 'In TMPlayer, with Sync across my devices on, using one small file in your own Saved Messages.' },
      { q: 'Can I watch a course from a group I left?', a: 'No. TMPlayer plays only the chats your account can open, as Telegram does.' },
    ],
    more: [
      { href: '/guides/keep-videos-in-telegram/', title: 'Telegram as a video cloud', body: 'Keep your own courses and recordings organised.', art: 'guide-cloud' },
      { href: '/guides/watch-telegram-videos-without-downloading/', title: 'Watch without downloading', body: 'Long lectures without filling the phone.', art: 'guide-streaming' },
      { href: '/guides/telegram-videos-on-android-tv/', title: 'Lectures on the TV', body: 'Install TMPlayer on Android TV and watch on the big screen.', art: 'guide-android-tv' },
    ],
  },

  {
    path: '/guides/split-large-video-for-telegram/',
    hub: HUB,
    crumb: 'Split a large video',
    title: 'Split a large video for Telegram without re-encoding',
    description: 'A video over Telegram\'s 2 GB limit (4 GB with Premium)? Split it with WinRAR (Store) or MKVToolNix by size, with no re-encoding, then play the parts in order.',
    h1: 'Split a large video',
    em: 'for Telegram',
    lede: 'Telegram takes files up to 2 GB, or 4 GB with Premium, and it does not cut a bigger one for you. You can compress it, which costs quality, or cut it into parts of your own, which costs nothing. Two free tools do the cutting.',
    art: 'guide-split-video',
    datePublished: '2026-12-19',
    kind: 'TechArticle',
    sections: [
      {
        id: 'limit',
        h: 'Split or compress',
        blocks: [
          { p: 'A file over the limit cannot be sent. Compressing it re-encodes the picture, so it takes a while and loses some detail. Splitting only cuts the file, so every part keeps the original quality and the job takes seconds. This guide is for videos you own or have the right to share, such as your own recordings, lessons or family clips.' },
          { p: 'Aim for parts of about 1.9 GB (1900 MB) so each stays safely under the 2 GB limit. Telegram counts the size of each file, not the total, and a chat has no cap on how many files it holds.' },
        ],
      },
      {
        id: 'pick',
        h: 'Which method to pick',
        blocks: [
          { table: {
            caption: 'Two ways to cut a video, and what you get',
            head: ['Method', 'You get', 'Good for', 'In TMPlayer'],
            rows: [
              ['WinRAR, compression method Store', 'Name.part1.rar, Name.part2.rar and so on', 'Any video format, a quick job', 'Plays as one video once every part is in the chat'],
              ['MKVToolNix, split after size', 'Name-001.mkv, Name-002.mkv and so on', 'MKV files, and files MKVToolNix can read', 'Each part is a video that plays by itself, in order'],
            ],
          } },
          { note: 'Store means no compression. A RAR or ZIP that really compresses, or has a password, cannot be played from the archive: it has to be unpacked first, in any player.' },
        ],
      },
      {
        id: 'winrar',
        h: 'Split with WinRAR, no compression',
        blocks: [
          { steps: [
            { h: 'Add the video to an archive', p: 'Right-click the video in Windows and choose Add to archive. WinRAR opens its Archive name and parameters window.' },
            { h: 'Choose RAR and Store', p: 'Set Archive format to RAR and Compression method to Store. Leave the password empty and do not tick Create SFX archive.' },
            { h: 'Set the volume size', p: 'In Split to volumes, size, type 1900 MB (pick MB in the list beside it) and press OK. WinRAR writes Name.part1.rar, Name.part2.rar and the rest next to the original.' },
            { h: 'Send the parts as files', p: 'Send every .rar part to the chat in order, as files, not as videos. Keep the numbers in the names.' },
          ] },
          { p: 'On macOS and Linux the command line does the same: <code>rar a -m0 -v1900m Name.rar Name.mkv</code>. The <code>-m0</code> is Store and <code>-v1900m</code> sets the part size.' },
        ],
      },
      {
        id: 'mkvtoolnix',
        h: 'Split an MKV with MKVToolNix, by size',
        blocks: [
          { p: 'MKVToolNix is free and open source. It copies the picture and sound into new files without re-encoding them, so the quality is exactly the original. It cuts at a keyframe, so the parts come out a little different in size: another reason to leave a margin under the limit.' },
          { ol: [
            'Open MKVToolNix GUI and drag the video into the Input files list.',
            'Open the Output tab and find Splitting.',
            'Tick Enable splitting and set the mode to After output file size.',
            'Type 1900M as the size, choose where the output goes and press Start multiplexing.',
          ] },
          { p: 'It writes Name-001.mkv, Name-002.mkv and the rest. From a terminal: <code>mkvmerge -o Name.mkv --split size:1900M Source.mkv</code>. Each part is a complete video with a start and an end, so it plays on its own.' },
        ],
      },
      {
        id: 'watch',
        h: 'Watching the parts',
        blocks: [
          { ul: [
            '<strong>WinRAR parts:</strong> in Telegram\'s own apps they are archive files, so the whole set has to be downloaded and unpacked first. TMPlayer reads the stored video out of the set instead, and plays it as one video once every part is in the chat. If one is missing it says which, and a Missing parts alert tells you when it is posted.',
            '<strong>MKVToolNix parts:</strong> each is an ordinary video, so any player opens it. Play them in numbered order. In TMPlayer, numbered names also sort correctly under <strong>Name A to Z</strong>.',
            '<strong>Cut by a splitter tool</strong> into Name.mkv.001, Name.mkv.002: TMPlayer joins those too, since only the first holds the file\'s header.',
          ] },
          { p: 'On a TV, install TMPlayer from the <a href="/guides/telegram-videos-on-android-tv/">Android TV guide</a> and the parts play from the remote. Streaming means a 10 GB video does not need 10 GB free: see <a href="/guides/watch-telegram-videos-without-downloading/">watching without downloading</a>.' },
          { p: 'TMPlayer plays the videos already in your own chats and nothing else; its <a href="/legal/">legal page</a> says what it does and does not do.' },
        ],
      },
    ],
    cta: { after: 'watch', ...DL },
    howTo: { section: 'winrar', totalTime: 'PT10M' },
    faq: [
      { q: 'How big should each part be?', a: 'About 1.9 GB (1900 MB) keeps every part under the 2 GB limit for a normal account. With Telegram Premium the limit is 4 GB, so parts of about 3.9 GB work.' },
      { q: 'Does splitting lower the quality?', a: 'No. Both methods cut the file without re-encoding, so the picture and sound are the original. Compressing is what loses quality.' },
      { q: 'Why Store and not normal RAR compression?', a: 'Video is already compressed, so RAR gains almost nothing, and a compressed archive cannot be played until it is unpacked. Store keeps the video readable from the parts.' },
      { q: 'Can I split an MP4 with MKVToolNix?', a: 'It can read an MP4, but it writes MKV, so the parts are MKV files. For an MP4 that must stay MP4, use WinRAR with Store.' },
      { q: 'Do I send the parts as videos or as files?', a: 'As files. A part sent as a video may be compressed again by Telegram, and a part of a split file is not a playable video on its own anyway.' },
    ],
    more: [
      { href: '/guides/keep-videos-in-telegram/', title: 'Telegram as a video cloud', body: 'Where to keep your own videos, and the limits that matter.', art: 'guide-cloud' },
      { href: '/guides/send-videos-on-telegram-without-losing-quality/', title: 'Send without losing quality', body: 'Send a video as a file so Telegram leaves it alone.', art: 'guide-send-quality' },
      { href: '/guides/telegram-video-not-playing/', title: 'Video not playing', body: 'Pick the symptom you see and go to its fix.', art: 'guide-not-playing' },
    ],
  },

  {
    path: '/guides/send-videos-on-telegram-without-losing-quality/',
    hub: HUB,
    crumb: 'Send without losing quality',
    title: 'Send videos on Telegram without losing quality',
    description: 'Telegram can recompress a video you send from the gallery. Send it as a file to keep the original, what that changes for playback, and how to check the result.',
    h1: 'Send videos on Telegram',
    em: 'without losing quality',
    lede: 'A video sent from a phone\'s gallery can be compressed on the way, and a recording that looked sharp arrives soft. Sending the same video as a file keeps it exactly as it was. The cost is small and worth knowing.',
    art: 'guide-send-quality',
    datePublished: '2026-12-19',
    sections: [
      {
        id: 'why',
        h: 'Video or file: what Telegram does with each',
        blocks: [
          { table: {
            head: ['', 'Sent as a video', 'Sent as a file'],
            rows: [
              ['Quality', 'Telegram may compress it', 'Kept exactly as it was'],
              ['In the chat', 'A preview that plays', 'A file icon with the name and size'],
              ['Streams in Telegram\'s apps', 'Yes', 'Usually it downloads first'],
              ['Size limit', '2 GB, 4 GB with Premium', '2 GB, 4 GB with Premium'],
            ],
          } },
          { p: 'Telegram does not publish a table of what it changes, so check the result yourself (the last section). The file route is the dependable way to keep the original, which is why it is the habit to build for recordings you want to keep.' },
        ],
      },
      {
        id: 'steps',
        h: 'Send a video as a file',
        blocks: [
          { steps: [
            { h: 'Open the attach menu', p: 'In a chat or Saved Messages, tap the paperclip (on a computer, the paperclip beside the message box).' },
            { h: 'Choose File, not Gallery', p: 'Pick File and then the video from your files, or from the gallery list that File can show. The names of the menus change a little between Telegram versions, so look for the word file.' },
            { h: 'Look for the compress choice', p: 'If Telegram shows the video with an option to compress or send as a video, switch it off, and send.' },
            { h: 'Check what arrived', p: 'The message should show a file icon and a size close to the original. If it shows a preview with a duration instead, it went as a video.' },
          ] },
        ],
      },
      {
        id: 'trade',
        h: 'What the file route changes for watching',
        blocks: [
          { p: 'In Telegram\'s apps a file usually has to download before it plays, and a large one takes a while. TMPlayer plays it from the chat as it arrives, with every audio and subtitle track, so a video sent as a file costs nothing at watching time. See <a href="/guides/watch-telegram-videos-without-downloading/">watching without downloading</a>.' },
          { p: 'A video over 2 GB cannot go as one file. <a href="/guides/split-large-video-for-telegram/">Splitting it</a> keeps the quality, where compressing does not.' },
        ],
      },
      {
        id: 'check',
        h: 'Check the result',
        blocks: [
          { ul: [
            'Compare the size in the chat with the size of the original on your device.',
            'Open the sent copy and look at a fast scene or small text, where compression shows first.',
            'Keep the original until you have checked. A second copy on a drive at home is the safe habit, as the <a href="/guides/keep-videos-in-telegram/">video cloud guide</a> explains.',
          ] },
        ],
      },
    ],
    cta: { after: 'trade', ...DL },
    howTo: { section: 'steps' },
    faq: [
      { q: 'Does Telegram always compress videos?', a: 'Not always, and it depends on the app and the version. Sending as a file is the way to be sure it does not.' },
      { q: 'Will the file play in the chat?', a: 'Telegram\'s apps usually download a file first. A player such as TMPlayer starts it while it arrives.' },
      { q: 'Does a bigger file mean better quality?', a: 'Only if the original is. Sending as a file keeps what you have, it cannot add detail.' },
      { q: 'Is there a limit for files?', a: '2 GB, or 4 GB with Telegram Premium. Over that, split the video.' },
    ],
    more: [
      { href: '/guides/split-large-video-for-telegram/', title: 'Split a large video', body: 'Parts under the limit, with no re-encoding.', art: 'guide-split-video' },
      { href: '/guides/keep-videos-in-telegram/', title: 'Telegram as a video cloud', body: 'Saved Messages, a private channel, naming and a second copy.', art: 'guide-cloud' },
      { href: '/guides/save-telegram-videos/', title: 'Save Telegram videos', body: 'Keep a copy on each device too.', art: 'guide-download' },
    ],
  },

  {
    path: '/guides/app-not-installed-android-tv-apk/',
    hub: HUB,
    crumb: 'App not installed',
    title: 'App not installed or package conflict: fix an APK install',
    description: 'An APK that says App not installed, a package conflict, a signature error or a parse problem on Android, Android TV or Fire TV: the causes and the fix for each.',
    h1: 'App not installed',
    em: 'and other APK errors',
    lede: 'When you install an APK by hand, Android checks the file, the space and who signed it. A failure gives one blunt message, but the cause is nearly always one of five, and each has a short fix.',
    art: 'guide-apk-not-installed',
    datePublished: '2026-12-19',
    kind: 'TechArticle',
    sections: [
      {
        id: 'pick',
        h: 'Pick what you see',
        blocks: [
          { symptoms: [
            { see: '"App not installed as package conflicts with an existing package"', why: 'A copy of the same app, signed with a different key, is already installed.', fix: 'Remove the other copy', href: '#conflict' },
            { see: '"There was a problem parsing the package"', why: 'The file is incomplete, damaged, or built for a newer Android than the device has.', fix: 'Check the file and version', href: '#file' },
            { see: 'Nothing opens, or it says the install is blocked', why: 'The app you opened the file with may not install unknown apps, or a phone security setting stops it.', fix: 'Allow the install', href: '#allow' },
            { see: '"App not installed" with plenty of apps already', why: 'Too little free space, or a newer copy is installed.', fix: 'Free space or read the reason', href: '#reason' },
            { see: 'A Samsung or LG television', why: 'Those TVs do not run Android apps, so no APK installs.', fix: 'Read the TV guide', href: '/guides/telegram-on-samsung-or-lg-tv/' },
          ] },
        ],
      },
      {
        id: 'allow',
        h: 'Allow the install',
        blocks: [
          { p: 'Android lets only chosen apps install files. Open Settings, Apps, Special app access, Install unknown apps, and switch on the app you opened the APK with: the browser, the file manager or the Downloader app. On Fire TV the switch sits under Developer options once Downloader is installed. On some Samsung phones, Auto Blocker also stops installs from outside the store: turn it off for the install and on again after.' },
          { p: 'Get the file only from <a href="/download/">tmplayer.org</a> or the project\'s GitHub releases. A copy on an APK site is not ours and may be signed by someone else, which is the next cause.' },
        ],
      },
      {
        id: 'conflict',
        h: 'A package conflict or signature error',
        blocks: [
          { p: 'Every Android app is signed. An update has to carry the same signature as the app it replaces, so Android refuses a copy signed with another key. This happens when a TMPlayer from an APK site, a test build or a rebuilt copy is already installed.' },
          { steps: [
            { h: 'Uninstall the copy that is there', p: 'Open Settings, Apps, TMPlayer, Uninstall. On a TV the path is Settings, Apps, See all apps, TMPlayer, Uninstall.' },
            { h: 'Install the official file', p: 'Install the universal APK from tmplayer.org again. Uninstalling removes the app\'s own settings and downloads. Your Telegram account and chats are untouched: sign in again and Home fills as before.' },
            { h: 'Keep updating the same way', p: 'From then on, updates of the official file install over it without removing anything.' },
          ] },
        ],
      },
      {
        id: 'file',
        h: 'A parsing problem or a damaged file',
        blocks: [
          { ul: [
            'Download it again, on a steady connection, and wait for the download to finish before opening it.',
            'Compare the file with the published checksum: the <a href="/security/#verify">security page</a> shows how to check a SHA-256.',
            'Check the Android version. TMPlayer needs Android 6.0 or newer, and on Fire TV, Fire OS 6 or newer.',
            'Use the universal APK, which holds the builds for phones and TVs alike.',
          ] },
        ],
      },
      {
        id: 'reason',
        h: 'Read the real reason with adb',
        blocks: [
          { p: 'The screen message is vague, but adb prints the exact cause. On a computer with Android platform tools, connect the device and run <code>adb install -r TMPlayer-&lt;version&gt;-universal.apk</code>. The line it ends with names the problem:' },
          { table: {
            head: ['adb says', 'It means', 'Fix'],
            rows: [
              ['INSTALL_FAILED_UPDATE_INCOMPATIBLE', 'Another signature is installed', 'Uninstall it, then install again'],
              ['INSTALL_FAILED_VERSION_DOWNGRADE', 'A newer version is installed', 'Keep it, or uninstall to go back'],
              ['INSTALL_FAILED_INSUFFICIENT_STORAGE', 'Not enough space', 'Free space, then install'],
              ['INSTALL_FAILED_OLDER_SDK', 'Android is too old', 'Use a device with Android 6.0 or newer'],
              ['INSTALL_PARSE_FAILED_NOT_APK', 'A damaged or wrong file', 'Download it again'],
            ],
          } },
          { p: 'The full steps for setting up adb on a TV are in the <a href="/guides/telegram-videos-on-android-tv/">Android TV guide</a> and the <a href="/guides/telegram-videos-on-fire-tv/">Fire TV guide</a>. On Windows or a Mac, a warning when you open the installer is a different thing: see <a href="/install-warnings/">install warnings</a>.' },
        ],
      },
    ],
    cta: { after: 'conflict', ...DL },
    howTo: { section: 'conflict' },
    faq: [
      { q: 'Will uninstalling TMPlayer delete my Telegram videos?', a: 'No. Telegram keeps them in your chats. Uninstalling removes only what TMPlayer stored on the device, such as settings and downloads.' },
      { q: 'Why does a package conflict happen?', a: 'Android only lets an app be updated by a file signed with the same key. A copy signed with another key counts as a different app that happens to use the same name.' },
      { q: 'Is it safe to install an APK from outside the store?', a: 'Only from a source you trust. TMPlayer\'s releases are built by GitHub from the public source, and the security page shows how to check the file\'s SHA-256.' },
      { q: 'It installed but I cannot find it', a: 'Apps installed from outside the store go to the end of the app list on Fire TV, and under Settings, Apps on Android TV.' },
    ],
    more: [
      { href: '/guides/telegram-videos-on-android-tv/', title: 'Telegram on Android TV', body: 'The whole install, from the TV check to the first video.', art: 'guide-android-tv' },
      { href: '/guides/telegram-videos-on-fire-tv/', title: 'Telegram on Fire TV', body: 'Downloader with the remote, screen by screen.', art: 'fire-tv' },
      { href: '/security/', title: 'Check the file', body: 'Compare a download with its published SHA-256.', art: 'shield-session' },
    ],
  },

  {
    path: '/guides/play-large-telegram-videos-on-tv/',
    hub: HUB,
    crumb: 'Large videos on a TV',
    title: 'Play large Telegram videos on a TV stick or Android TV',
    description: 'A 10 GB video on a TV stick with little storage: stream it, keep the connection steady, move downloads to a drive and check the picture format for the TV.',
    h1: 'Play large Telegram videos',
    em: 'on a TV',
    lede: 'A TV stick often has less free space than a single long video. The video can still play: it does not have to fit on the stick. What decides it is the connection, the space TMPlayer is allowed to use and whether the TV can decode the picture.',
    art: 'guide-large-video-tv',
    datePublished: '2026-12-19',
    sections: [
      {
        id: 'stream',
        h: 'Stream it, do not store it',
        blocks: [
          { p: 'In TMPlayer, Settings, Playing videos, <strong>Stream</strong> (the default) keeps only the part you are watching, so a video bigger than the free space still plays. <strong>Download while playing</strong> fetches all of it and needs room for all of it. When a video does not fit, TMPlayer offers to switch to Stream and play it. Seeking to a part that has not arrived yet jumps straight there.' },
          { p: 'The background is in <a href="/guides/watch-telegram-videos-without-downloading/">watching without downloading</a>.' },
        ],
      },
      {
        id: 'connection',
        h: 'Keep the connection steady',
        blocks: [
          { ul: [
            'Start a video and read the speed TMPlayer shows. At 0 the network is the cause, not the player.',
            'A cable (an Ethernet adapter, if the stick or TV has a port for one) is steadier than Wi-Fi, which a wall or a microwave can disturb. If you stay on Wi-Fi, use a 5 GHz network near the router.',
            'Accounts without Telegram Premium download more slowly, and no app can lift that. The <a href="/guides/telegram-download-speed/">download speed guide</a> covers what helps.',
            'Pause other downloads on the network while you watch. TMPlayer itself pauses its downloads while a video plays.',
          ] },
        ],
      },
      {
        id: 'space',
        h: 'Give it room when you do download',
        blocks: [
          { ul: [
            'In Downloads, <strong>Free up space</strong> shows what TMPlayer holds and removes what you have watched. Nothing is removed from Telegram.',
            '<strong>Storage location</strong> in Settings moves TMPlayer\'s files to a memory card or drive the device offers.',
            'A FAT32 card or USB stick cannot hold a file over 4 GB, and TMPlayer warns before it tries. Format it as exFAT, or keep the large video on the stick\'s own storage.',
          ] },
          { p: 'More in <a href="/troubleshooting/phone-storage-full/">downloads stopped or storage full</a>.' },
        ],
      },
      {
        id: 'picture',
        h: 'Check that the TV can decode the picture',
        blocks: [
          { p: 'Large videos are often 4K or HEVC. Many sticks decode HEVC in hardware, and TMPlayer falls back to software decoding when a device cannot, which a low-end stick may do slowly. If the picture stutters, try <strong>Try the other decoder</strong> in the player menu, or see the <a href="/formats/hevc/">HEVC page</a> and the <a href="/troubleshooting/video-stutters/">stutter guide</a>.' },
        ],
      },
      {
        id: 'parts',
        h: 'A video posted in parts',
        blocks: [
          { p: 'A video over Telegram\'s file limit is often posted in parts. TMPlayer plays a set cut in raw pieces (Name.part001, Name.mkv.001) or stored RAR volumes as one video once every part is in the chat, and says which part is missing. How the parts are made is in <a href="/guides/split-large-video-for-telegram/">splitting a large video</a>.' },
        ],
      },
    ],
    cta: { after: 'stream', ...DL },
    faq: [
      { q: 'Can a TV stick play a video bigger than its free space?', a: 'Yes, with Stream, which keeps only the part you are watching. Download while playing needs room for the whole video.' },
      { q: 'Why does a large video keep buffering?', a: 'Usually the connection or the speed limit of an account without Premium. The speed TMPlayer shows tells you which: at 0, it is the network.' },
      { q: 'Can I put downloads on a USB drive?', a: 'Storage location in Settings moves TMPlayer\'s files to a memory card or drive the device offers. FAT32 drives cannot hold files over 4 GB.' },
      { q: 'Do I need to install TMPlayer on the TV?', a: 'To play on the TV itself, yes: TMPlayer runs on Android TV, Google TV and Fire TV. Casting from a phone is the other way: see the Chromecast guide.' },
    ],
    more: [
      { href: '/guides/telegram-videos-on-android-tv/', title: 'Telegram on Android TV', body: 'Install TMPlayer and sign in with a QR code.', art: 'guide-android-tv' },
      { href: '/guides/telegram-download-speed/', title: 'Download speed', body: 'Why it is slow without Premium and what helps.', art: 'guide-speed' },
      { href: '/troubleshooting/video-stutters/', title: 'Video stutters', body: 'The line, the device or the file, and the fix for each.', art: 'error' },
    ],
  },
];
