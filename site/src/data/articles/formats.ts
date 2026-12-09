// The /formats/<topic>/ pages: English only, literal English (article/types.ts). Every claim names a
// menu or setting the apps have (core i18n en.json) or a limit the web beta's code shows
// (webapp/src/player/engines.ts). Demo file names only, and the word is "video".
import type { Article, Card, Hub } from '../../components/article/types';

const hub: Hub = { name: 'Formats', path: '/formats/' };
const published = '2026-12-10';

const siblings: Record<string, Card> = {
  mkv: { href: '/formats/mkv/', title: 'MKV videos', body: 'Why Telegram Web offers a download and how the app plays the same file.', art: 'format-mkv' },
  hevc: { href: '/formats/hevc/', title: 'HEVC (H.265) videos', body: 'Hardware first, software when the device has no chip for it.', art: 'format-hevc' },
  sound: { href: '/formats/dolby-dts-sound/', title: 'Dolby and DTS sound', body: 'Sent to your receiver as it is, or decoded in the app when that stays silent.', art: 'format-sound' },
  tracks: { href: '/formats/audio-tracks/', title: 'Audio tracks', body: 'Pick a soundtrack once and a show keeps it.', art: 'format-audio-tracks' },
  subs: { href: '/formats/subtitles/', title: 'Subtitles', body: 'Tracks inside the file, files of your own and online search.', art: 'format-subtitles' },
};
const guides: Record<string, Card> = {
  notPlaying: { href: '/guides/telegram-video-not-playing/', title: 'A Telegram video that will not play', body: 'Black screen, sound only, endless loading: what each one means.', art: 'guide-not-playing' },
  webError: { href: '/guides/telegram-web-video-cannot-be-played/', title: 'The Telegram Web "cannot be played" error', body: 'Why the browser says no and what plays the same file.', art: 'guide-web-error' },
  silent: { href: '/troubleshooting/sound-without-picture/', title: 'Sound without a picture', body: 'What to try when the sound plays and the picture does not.', art: 'error' },
};

export const FORMATS: Article[] = [
  {
    path: '/formats/mkv/',
    hub,
    crumb: 'MKV',
    title: 'Play MKV Videos From Telegram Chats',
    description: 'Telegram Web offers MKV files as a download. TMPlayer opens them in the chat and plays them with the device or the app decoding, no converting first.',
    h1: 'Playing MKV videos from',
    em: 'a Telegram chat',
    lede: 'MKV is a container, a box that holds a picture, one or more soundtracks and subtitles. Telegram sends it as a file, and a browser often cannot open that box. TMPlayer can, in the app on your phone, TV or computer.',
    art: 'format-mkv',
    datePublished: published,
    kind: 'TechArticle',
    sections: [
      {
        id: 'what',
        h: 'What an MKV is, and why Telegram Web downloads it',
        blocks: [
          { p: 'An MKV file is a wrapper. What matters for playing it is what sits inside: a picture in one codec (H.264, HEVC, AV1), sound in another (AAC, Dolby Digital, DTS) and often several subtitle tracks. The wrapper is the same whatever is inside.' },
          { p: 'Browsers do not list MKV among the containers they play. So when a chat holds an MKV, Telegram Web has nothing to hand the browser and offers the file as a download. The video is fine. The player that was asked to open it is not built for the box.' },
          { note: 'The TMPlayer web beta is a different case: it repackages MKV and TS into MP4 inside the page, then plays that with the browser. It still depends on the browser decoding what is inside, see below.' },
        ],
      },
      {
        id: 'how',
        h: 'How TMPlayer plays it',
        blocks: [
          { p: 'In the apps the container is never the problem. On Android, Android TV and Fire TV, the player reads the MKV directly and gives the picture to the device\'s own decoder where it has one. For what the device has no chip for, TMPlayer\'s own FFmpeg decoders take over in software. On Windows, macOS and Linux the bundled mpv engine opens it.' },
          { table: { caption: 'Where an MKV plays', head: ['Where', 'What happens'], rows: [
            ['Android, Android TV, Fire TV', 'Read as it is. Device decoder first, the app\'s software decoder where the device has none.'],
            ['Windows, macOS, Linux', 'Read as it is by mpv, bundled in the app. Nothing else to install.'],
            ['iPhone and iPad', 'Played by mpv, built into the app.'],
            ['Web beta (web.tmplayer.org)', 'Repackaged to MP4 in the page, then played by the browser, so the browser\'s own codec list applies.'],
          ] } },
          { p: 'You can start watching before the whole file has arrived. The default under Settings, Playing videos is Stream, which fetches the part you are watching and the part just ahead.' },
        ],
      },
      {
        id: 'still-fails',
        h: 'When an MKV still does not play',
        blocks: [
          { p: 'Almost every failure is about the content of the box, not the box. These are the usual ones, and where each is covered.' },
          { symptoms: [
            { see: 'Sound but a black or frozen picture', why: 'The picture codec is one the device or browser cannot decode, often HEVC or AV1 on an older stick or in a browser without that decoder.', fix: 'HEVC page', href: '/formats/hevc/' },
            { see: 'Picture but no sound', why: 'The soundtrack is Dolby Digital, DTS or TrueHD and the output cannot take it.', fix: 'Dolby and DTS page', href: '/formats/dolby-dts-sound/' },
            { see: 'No subtitles, or the wrong language', why: 'Subtitles are inside the file as a track you have to turn on, or they are pictures.', fix: 'Subtitles page', href: '/formats/subtitles/' },
            { see: 'The Telegram Web error', why: 'Telegram Web\'s own player does not read this file.', fix: 'The error explained', href: '/guides/telegram-web-video-cannot-be-played/' },
          ] },
        ],
      },
      {
        id: 'sending',
        h: 'MKV or MP4 when you send a video',
        blocks: [
          { p: 'If the people you share with watch in a browser or an old phone app, MP4 with an H.264 picture and AAC sound plays almost everywhere. MKV keeps several soundtracks and subtitles in one file, which MP4 handles less comfortably. If your viewers use TMPlayer or another full player, MKV is fine and often the better choice for a video with more than one language.' },
        ],
      },
    ],
    cta: { after: 'how', title: 'Open MKV videos in the app', body: 'TMPlayer is free, open source and plays the videos already in your own Telegram chats.', href: '/download/', label: 'Download TMPlayer' },
    faq: [
      { q: 'Why does Telegram Web only offer a download for my MKV?', a: 'Browsers do not play the MKV container, so there is nothing for the web player to hand the file to. The file is not damaged. The TMPlayer apps read MKV directly.' },
      { q: 'Do I need to convert my MKV to MP4?', a: 'Not for TMPlayer. Converting costs time and can lose a soundtrack or subtitle track. Convert only if you must share with someone who watches in a browser.' },
      { q: 'Does the web beta play MKV?', a: 'Yes where the browser can decode what is inside. TMPlayer repackages MKV to MP4 in the page. If the picture codec is one the browser lacks, the page says the video needs the app.' },
      { q: 'Are the subtitles inside an MKV shown?', a: 'Yes. Text subtitle tracks inside the file show in the app, and you turn them on from the subtitles button in the player.' },
      { q: 'Does it work with a file Telegram sent as a document?', a: 'Yes. A file whose name ends in MKV shows up in the chat\'s video list even when Telegram sent it as a document.' },
    ],
    more: [siblings.hevc, siblings.tracks, guides.webError],
  },
  {
    path: '/formats/hevc/',
    hub,
    crumb: 'HEVC',
    title: 'HEVC (H.265) Videos in Telegram: Playing Them',
    description: 'A video with sound but no picture is often HEVC the device cannot decode. How TMPlayer decodes it in hardware or software, and what the web beta does.',
    h1: 'HEVC (H.265) videos and',
    em: 'what plays them',
    lede: 'HEVC, also called H.265, makes a video file much smaller at the same quality. That is why it shows up so often in Telegram. The catch is that not every device or browser can decode it.',
    art: 'format-hevc',
    datePublished: published,
    kind: 'TechArticle',
    sections: [
      {
        id: 'what',
        h: 'What HEVC is and where it goes wrong',
        blocks: [
          { p: 'HEVC is a picture codec. A device decodes it either in a dedicated chip (hardware, fast and light on the battery) or on the processor (software, slower). Most phones and TVs of the last several years have the chip. Some older sticks, some computers and some browsers do not, or have it switched off.' },
          { p: 'When the chip is missing, a plain player has two choices: fail, or play the sound with a black picture. That is the "sound but no picture" symptom.' },
        ],
      },
      {
        id: 'app',
        h: 'What TMPlayer does about it',
        blocks: [
          { p: 'The Android apps ask the device\'s own decoder first. If the device has no HEVC chip, the app\'s FFmpeg decoder plays it in software. Software decoding is slower, so a 4K HEVC video wants a device that decodes it in hardware. If one decoder fails at the start, the other takes over by itself.' },
          { table: { caption: 'HEVC by platform', head: ['Platform', 'How it decodes', 'Your control'], rows: [
            ['Android, Android TV, Fire TV', 'Device decoder, app software decoder where there is no chip', 'Player menu: Hardware decoder or Software decoder, and Try the other decoder. Settings, Playback, Decoder'],
            ['Windows, macOS, Linux', 'mpv, graphics card where it is safe', 'Options: Force software decoding (on by default on Linux)'],
            ['Web beta', 'The browser\'s decoder. With none, the picture is converted to H.264 in the page', 'None. If neither works the page says so'],
          ] } },
          { p: 'On a screen without Dolby Vision, a Dolby Vision video plays as its HDR10 picture. Dolby Vision profile 5 needs both device and screen to support it, and the app says so when it is the reason. An HDR10 or SDR copy plays.' },
        ],
      },
      {
        id: 'web',
        h: 'In the browser',
        blocks: [
          { p: 'The web beta asks whether the browser can decode HEVC and plays it if so. Whether it can depends on the browser, the operating system and the graphics hardware together, so the same browser can say yes on one computer and no on another.' },
          { p: 'With no HEVC decoder, the beta tries to turn the picture into H.264 on the fly, and shows "Converting this video\'s picture" while it does. If that is not possible either, it shows a card saying the video needs the TMPlayer app, with the reason.' },
          { note: 'Browser support for HEVC is the thing outside our control. If the web page cannot play it, the app on the same account will.' },
        ],
      },
      {
        id: 'check',
        h: 'Checking what a video is',
        blocks: [
          { p: 'In the app, the video\'s details show a short tag such as HEVC, and the player\'s details list the video decoder in use. Turn on the Playback stats overlay in Settings to see the engine, decoder and dropped frames in a corner while it plays. If frames drop on a heavy video, the app offers "Choppy? Try software decoder".' },
        ],
      },
    ],
    cta: { after: 'app', title: 'Play HEVC where the browser gives up', body: 'The apps decode in software when the device has no chip.', href: '/download/', label: 'Download TMPlayer' },
    faq: [
      { q: 'Is HEVC the same as H.265?', a: 'Yes. HEVC is the standard\'s name and H.265 its number.' },
      { q: 'Why do I hear sound but see no picture?', a: 'The sound codec is fine and the picture codec is not. The decoder for it is missing or off on that device or browser.' },
      { q: 'Does a 4K HEVC video play on any device?', a: 'Only smoothly where the device decodes it in hardware. Software decoding of 4K may stutter.' },
      { q: 'Will the web beta convert my video?', a: 'Not the file. It converts the picture on the fly in the page when the browser has no decoder, and nothing is saved.' },
      { q: 'Is AV1 handled the same way?', a: 'Similar. The device or browser decoder first, the app\'s own where there is none. Newer TVs and phones handle AV1 well, older sticks may not.' },
    ],
    more: [siblings.mkv, siblings.sound, guides.notPlaying],
  },
  {
    path: '/formats/dolby-dts-sound/',
    hub,
    crumb: 'Dolby and DTS sound',
    title: 'Dolby Digital, DTS and TrueHD Sound in Telegram Videos',
    description: 'Silent video or no 5.1? How TMPlayer sends Dolby and DTS to a receiver as it is, decodes it when that stays silent, and what the web beta can do.',
    h1: 'Dolby and DTS sound,',
    em: 'when it will not play',
    lede: 'A video that plays with no sound often carries Dolby Digital, DTS or TrueHD, formats made for home theatre. Whether you hear them depends on the device, the output and the app.',
    art: 'format-sound',
    datePublished: published,
    kind: 'TechArticle',
    sections: [
      {
        id: 'what',
        h: 'What these soundtracks are',
        blocks: [
          { p: 'Dolby Digital (AC-3) and Dolby Digital Plus (E-AC-3, which can carry Atmos), DTS and DTS-HD, and TrueHD are surround formats. A TV, soundbar or receiver can decode them. A phone speaker or a browser often cannot.' },
        ],
      },
      {
        id: 'passthrough',
        h: 'Passthrough or decoded in the app',
        blocks: [
          { p: 'In the native apps there are two ways to get this sound out, set by Audio passthrough under Settings, Subtitles and audio.' },
          { table: { caption: 'Audio passthrough', head: ['Setting', 'What happens', 'Good when'], rows: [
            ['On', 'Dolby and DTS go to the TV or receiver as they are, where it takes them', 'You have a soundbar or receiver that decodes surround'],
            ['Off', 'Dolby and DTS are decoded in the app and sent as plain sound. Atmos is lost', 'A receiver stays silent on passthrough'],
          ] } },
          { p: 'Where the device has no decoder for a soundtrack, the app decodes it with its own FFmpeg decoders. That is the usual case for DTS and TrueHD on a phone or stick.' },
          { note: 'With passthrough on, the volume boost does not apply to Dolby and DTS sound, because it goes out untouched. The player says so, and offers "Turn off passthrough for this video" if a video stays silent.' },
          { p: 'Surround folded into two speakers or headphones is a separate switch, Downmix to stereo, on the same settings page.' },
        ],
      },
      {
        id: 'desktop',
        h: 'Windows, macOS and Linux',
        blocks: [
          { p: 'The desktop app plays AAC, MP3, Opus, Vorbis, FLAC, Dolby Digital and Digital Plus, DTS, DTS-HD and TrueHD through mpv. If no sound output can be opened it says so, and the sound device of the computer is the first thing to check.' },
        ],
      },
      {
        id: 'web',
        h: 'In the browser',
        blocks: [
          { p: 'The web beta cannot send sound to a receiver. For AC-3, E-AC-3 and DTS it decodes the sound in the page and converts it to a format the browser plays, with fewer channels where the browser cannot encode them all.' },
          { p: 'For a codec it cannot play, the page plays the picture without sound and tells you which codec the browser could not play. The app on the same account plays it.' },
        ],
      },
    ],
    cta: { after: 'passthrough', title: 'Surround sound, as it was made', body: 'The apps pass Dolby and DTS to a receiver that takes it, and decode it where it does not.', href: '/download/', label: 'Download TMPlayer' },
    faq: [
      { q: 'Why does my video play with no sound?', a: 'The soundtrack is probably Dolby or DTS and the output cannot take it. Switching Audio passthrough in Settings, Subtitles and audio often fixes it, or pick another audio track if the video has one.' },
      { q: 'Does TMPlayer pass Atmos to my receiver?', a: 'With passthrough on, Dolby sound is sent as it is and a receiver that supports Atmos gets the stream. With passthrough off the app decodes it and Atmos is lost.' },
      { q: 'Does the web beta play 5.1?', a: 'It decodes AC-3, E-AC-3 and DTS in the page and converts them, possibly to fewer channels. It cannot send them untouched to a receiver.' },
      { q: 'Should I convert the audio to AAC first?', a: 'Not for TMPlayer. Converting loses the original and takes time. Try another audio track or the passthrough switch first.' },
      { q: 'What does Downmix to stereo do?', a: 'It folds surround into two channels for headphones or two speakers.' },
    ],
    more: [siblings.tracks, siblings.mkv, guides.silent],
  },
  {
    path: '/formats/audio-tracks/',
    hub,
    crumb: 'Audio tracks',
    title: 'Switching Audio Tracks in Telegram Videos',
    description: 'Many videos carry more than one soundtrack. How to pick one in TMPlayer, set the languages you prefer and have a show remember your last choice.',
    h1: 'Choosing an',
    em: 'audio track',
    lede: 'A video can hold several soundtracks: another language, a commentary, a stereo copy beside a surround one. The player decides which starts. You decide which stays.',
    art: 'format-audio-tracks',
    datePublished: published,
    kind: 'TechArticle',
    sections: [
      {
        id: 'switch',
        h: 'Switch the track while it plays',
        blocks: [
          { steps: [
            { h: 'Open the audio list', p: 'On a phone or in the browser, tap the Audio button in the player. On a computer, press A for the next track, Shift+A for the previous, or right click the picture for the menu. On a TV remote, press Down for the button row, then choose Audio.' },
            { h: 'Pick a track', p: 'Tracks show by language, with channels such as Stereo or 6ch, and the one playing now is marked. The picture does not restart.' },
            { h: 'If there is only one', p: 'The list says there is no other audio, which means the file holds a single soundtrack.' },
          ] },
        ],
      },
      {
        id: 'language',
        h: 'Set a language once',
        blocks: [
          { p: 'Under Settings, Subtitles and audio, add the audio languages you want in order. TMPlayer uses the first one the video has. Automatic follows the video\'s own default soundtrack.' },
          { p: 'A video you resume keeps its own tracks, and a series remembers the sound and subtitles you last chose in it, so the next episode starts the way you left the last. The Remembered languages list on the same page shows what it has kept, and Forget clears one.' },
        ],
      },
      {
        id: 'sound-and-subs',
        h: 'Sound in one language, subtitles in another',
        blocks: [
          { p: 'The two are chosen separately. Set Preferred audio language to the original and Show subtitles to "When the audio is not in your language", and subtitles appear only when the soundtrack is not yours. The same setting also offers Always, As the video sets it and Off unless you choose them.' },
        ],
      },
      {
        id: 'sync',
        h: 'When sound and picture drift apart',
        blocks: [
          { p: 'The Timing section of the audio sheet plays the sound earlier or later in tenths of a second. On a computer, Ctrl+- and Ctrl+= do the same. The web player has no sound delay yet, and says so.' },
          { note: 'A track marked "Not supported on this device" has a codec that device cannot play. Another track, or Audio passthrough off, may work. See the Dolby and DTS page.' },
        ],
      },
    ],
    cta: { after: 'language', title: 'Keep the language you chose', body: 'Pick the soundtrack once and TMPlayer remembers it for the series.', href: '/download/', label: 'Download TMPlayer' },
    faq: [
      { q: 'Why does my video have only one audio track?', a: 'The file itself holds one. TMPlayer shows what is inside and cannot add a track.' },
      { q: 'Does it remember my choice for the next episode?', a: 'Yes. A series keeps the sound and subtitles you last chose in it.' },
      { q: 'Can I change the track while casting?', a: 'No. The TV plays the video\'s own soundtrack. To hear another one, play it on the phone or computer.' },
      { q: 'Can I pick more than one language?', a: 'Yes, in order. The first one a video has is used.' },
      { q: 'Does it work in the browser?', a: 'Yes, the Audio button lists the file\'s tracks, though a track whose codec the browser cannot play plays without sound.' },
    ],
    more: [siblings.subs, siblings.sound, guides.notPlaying],
  },
  {
    path: '/formats/subtitles/',
    hub,
    crumb: 'Subtitles',
    title: 'Subtitles in Telegram Videos: Tracks and Files',
    description: 'Turn on subtitles inside a video, load an SRT, ASS or VTT file of your own, shift the timing and change how they look in TMPlayer. Picture subtitles explained.',
    h1: 'Subtitles in',
    em: 'Telegram videos',
    lede: 'Subtitles come three ways: a track inside the video, a file next to it, or a search online. TMPlayer handles all three and lets you set how they look.',
    art: 'format-subtitles',
    datePublished: published,
    kind: 'TechArticle',
    sections: [
      {
        id: 'inside',
        h: 'Tracks inside the video',
        blocks: [
          { p: 'Open the Subtitles button in the player and choose a track. Text tracks, SRT, ASS and SSA with simplified styling, and WebVTT, show in the apps. Image subtitles such as PGS and VobSub also show on Android, and the desktop app draws text and image subtitles alike.' },
          { p: 'Which ones come on by themselves is Show subtitles in Settings, Subtitles and audio: Always, As the video sets it, When the audio is not in your language, or Off unless you choose them.' },
          { note: 'The web beta cannot draw picture subtitles. When a video has them it says the browser cannot draw them, and the app can.' },
        ],
      },
      {
        id: 'file',
        h: 'A subtitle file of your own',
        blocks: [
          { steps: [
            { h: 'Open the menu', p: 'In the subtitles list choose Load a subtitle file. On a computer you can also drop the file on the picture while the video plays.' },
            { h: 'Pick the file', p: 'SRT, ASS, SSA, VTT and text SUB (MicroDVD) load. A file too big to be subtitles is refused. Picture-based VobSub .sub files, with their .idx, cannot be loaded this way.' },
            { h: 'Check the timing', p: 'If the lines come early or late, use the Timing section: a tenth of a second per step, with Reset timing to go back. On a computer Z and X do the same.' },
          ] },
          { p: 'Subtitle files posted in the same chat as the video show under In this chat. A file in a Windows code page keeps its accents.' },
        ],
      },
      {
        id: 'online',
        h: 'Subtitles online',
        blocks: [
          { p: 'In the apps, Online subtitles can search OpenSubtitles.com for the video you are playing. A search happens only when you ask, unless you turn on Find subtitles for me. An account is optional and gives you your own daily quota. When the quota runs out, subtitles already downloaded still work.' },
        ],
      },
      {
        id: 'look',
        h: 'How they look',
        blocks: [
          { table: { caption: 'Settings, Subtitles and audio, Subtitle style', head: ['Setting', 'Choices'], rows: [
            ['Size', 'Small, Medium, Large, Extra large, with a finer slider'],
            ['Colour', 'White, Yellow, Green, Cyan, Pink and more'],
            ['Edge', 'None, Outline or Shadow, with opacity'],
            ['Background box', 'A dark box behind the text, for a bright picture'],
            ['Position', 'Bottom, Raised or High, or drag the sample line'],
            ['Typeface and weight', 'Default, Serif or Typewriter; Regular or Bold'],
          ] } },
          { p: 'This video only keeps a look for the video you are playing. A file with its own styled subtitles keeps its styling.' },
        ],
      },
      {
        id: 'tv',
        h: 'On a TV remote and casting',
        blocks: [
          { p: 'On Android TV the CC key turns subtitles on and off, and Browse files looks for a subtitle file on the device or a USB drive. When you cast, subtitles inside the file are not sent to the TV yet.' },
        ],
      },
    ],
    cta: { after: 'file', title: 'Subtitles that fit your video', body: 'Tracks, files of your own and online search, with the look you choose.', href: '/download/', label: 'Download TMPlayer' },
    faq: [
      { q: 'Which subtitle formats can I load?', a: 'SRT, ASS, SSA, VTT and text SUB. Picture subtitles in a separate file do not load.' },
      { q: 'Why are my subtitles out of sync?', a: 'Shift them in the Timing section in steps of a tenth of a second, or use Z and X on a computer.' },
      { q: 'Do subtitles show when I cast?', a: 'Not yet for subtitles inside the file. Load a subtitle file or play on the device.' },
      { q: 'Does TMPlayer download subtitles for me?', a: 'It can search OpenSubtitles.com, only when you ask or have turned on automatic search.' },
      { q: 'Does it work in the browser?', a: 'Text subtitles and loaded files, yes. Picture subtitles need the app.' },
    ],
    more: [siblings.tracks, siblings.mkv, guides.notPlaying],
  },
];
