// The page's settings (the apps' SettingsStore, on the web): the signal every screen reads, the
// theme and look put on the page, and the write that keeps a change.
import { effectsOf, motionMark } from '../ui/effects'
import { applyFast } from '../ui/fastState'
import { createSignal } from 'solid-js'
import type { Sort } from '../tg/types'
import { DEFAULT_THEME, resolveInitialTheme, type StoredTheme } from '../ui/stored'
import { write } from './kv'

export type Theme = StoredTheme
export { resolveInitialTheme }

export interface Settings {
    theme: Theme
    /**
     * The app's size limits (SizeFilter), in bytes: 50 MB by default, the clip floor that skips basic
     * clips and GIFs (the chat's "Hide small clips" switch is on from there up); 0 is "Any size";
     * anything else is a floor chosen on purpose, kept. Larger videos are left out unless the top is at
     * its ceiling, which means no limit.
     */
    sizeMin: number
    sizeMax: number
    /**
     * Whether `sizeMin` was chosen on purpose. The settings are saved whole, so a 0 in the file is "Any
     * size" only when this says so; without it a 0 is the default of before 2026-12 and reads 50 MB.
     */
    sizeChosen: boolean
    sort: Sort
    /** Posters from TMDB on the cards (the apps' MetadataStore `enabled`, on by default); off, nothing is looked up online. */
    posters: boolean
    /** A detail page's trailer in YouTube's embedded player on the page (the apps' MetadataStore `trailers_in_app`), on by default; off, it opens on YouTube. */
    trailersInApp: boolean
    /** Search lists only the videos of the viewer's chats (the apps' MetaSettings `search_only_mine`), on by default. The page's search names no online titles yet, so today it only keeps the choice. */
    searchOnlyMine: boolean
    /** Saved with every write, so a later false is told from the false every write held before (stored.ts). */
    searchOnlyMineChosen: boolean
    /** Taken off a saved position when a video resumes, in milliseconds; null for the app's default. */
    rewindMs: number | null
    /** The carousel at the top of Home (the apps' "Carousel on Home"), on by default. */
    carousel: boolean
    /** Settings > Home's other rows (the apps' HomeLayout), each on by default. */
    homeContinue: boolean
    homeRecent: boolean
    homeStarred: boolean
    /** New releases (the apps' `home_releases`): 'on', 'off', or '' when never said (ui/homeOrder.ts releasesOn). */
    homeReleases: '' | 'on' | 'off'
    /** The one line under the new row was shown (or hidden by its button). */
    releasesNoted: boolean
    /** The order of Recently added's See all (the apps' `recent_sort`). */
    recentSort: 'Newest' | 'Released'
    homeHideWatched: boolean
    /** The apps' card_shape_landscape: films and shows as 16:9 cards. Off (Portrait) by default. */
    cardsLandscape: boolean
    /** Recent searches are kept to pick again (the apps' `remember_searches`), on by default. */
    rememberSearches: boolean
    effects: '' | 'full' | 'subtle' | 'off'
    reduceMotion: 'auto' | 'on' | 'off'
    contrast: 'auto' | 'on' | 'off'
    /** The 1080p and 720p files of one episode are one row with a versions chip (the apps' `group_episode_versions`, issue #43), on by default; off, every file is a row of its own. */
    groupVersions: boolean
    /** Videos as posters (the default) or as rows with their facts and story (the apps' `video_layout`: Posters or Details). */
    videoLayout: 'posters' | 'details'
    /** The order of Home's rows (the apps' HomeOrder): row keys, comma separated; empty is Home's own order. */
    homeOrder: string
    /** Home's rows switched off by key, comma separated, for those without a switch above: a chat's row, a list's, My channels, Folders, the tips' cards. */
    homeOff: string
    /** The rows that start off and were switched on (ui/homeOrder.ts OPTIONAL), comma separated (the apps' `home_added`). */
    homeAdded: string
    /** My channels in the viewer's order, the channels left out of it (both as "chat-<id>" keys) and the viewer's own name for the row. */
    homeChannelOrder: string
    folderMarks: string
    /** Folders with a video row on Home and folders hidden here (ids, comma separated), and the folder TMPlayer opens on (0 is Home). */
    homeFolders: string
    /** The viewer's own names for folder rows (ui/homeOrder.ts, parseRowNames). */
    homeRowNames: string
    hiddenFolders: string
    openOn: number
    homeChannelsOff: string
    homeChannelsName: string
    /** Preview pictures (the apps' Trickplay switch, owner 2026-12-08), on by default: frames over the seek bar and a tile's storyboard on hover or focus. Off, the bar shows the time alone and no storyboard is read. */
    previewPictures: boolean
    /** Show 18+ videos as they are (the apps' `show_sensitive`, LG6/LG8): off by default, so their pictures are blurred until tapped. */
    showSensitive: boolean
    /** Preferred audio and subtitle languages and when subtitles show, stored as the apps store them (core TrackPreferences): codes joined with a comma, "off", or '' for Automatic; the mode's key. */
    audioLanguage: string
    subtitleLanguage: string
    subtitleMode: string
}

const MB = 1024 * 1024
/** SizeFilter.DEFAULT_MIN and DEFAULT_MAX: 50 MB (the clip floor), no top (the user's decision, 2026-12-06). */
export const SIZE_DEFAULTS = { sizeMin: 50 * MB, sizeMax: 8 * 1024 * MB, sizeChosen: false }
/** SizeFilter.OLD_DEFAULT_MIN: the default until 2026-11. It was never a choice, so a saved 400 MB reads as "not set". */
export const OLD_DEFAULT_MIN = 400 * MB
export const DEFAULTS: Settings = {
    theme: DEFAULT_THEME,
    ...SIZE_DEFAULTS,
    sort: 'Newest',
    posters: true,
    trailersInApp: true,
    searchOnlyMine: true,
    searchOnlyMineChosen: true,
    rewindMs: null,
    carousel: true,
    homeContinue: true,
    homeRecent: true,
    homeStarred: true,
    homeReleases: '',
    releasesNoted: false,
    recentSort: 'Newest',
    homeHideWatched: false,
    cardsLandscape: false,
    rememberSearches: true,
    effects: '',
    reduceMotion: 'auto',
    contrast: 'auto',
    groupVersions: true,
    videoLayout: 'posters',
    homeOrder: '',
    homeOff: '',
    homeAdded: '',
    homeChannelOrder: '',
    homeChannelsOff: '',
    homeChannelsName: '',
    folderMarks: '',
    homeFolders: '',
    homeRowNames: '',
    hiddenFolders: '',
    openOn: 0,
    previewPictures: true,
    showSensitive: false,
    audioLanguage: '',
    subtitleLanguage: '',
    subtitleMode: 'file',
}

const THEME_KEY = 'tmplayer-theme'

// Settings

const [settings, setSettings] = createSignal<Settings>({ ...DEFAULTS, theme: savedTheme() })
export { settings, setSettings }

/** The theme is also kept in localStorage, so index.html paints the first frame in it. */
function savedTheme(): Theme {
    try {
        const t = globalThis.localStorage?.getItem(THEME_KEY)
        if (t === 'dark' || t === 'light' || t === 'black' || t === 'system') return t
    } catch {}
    if (typeof document !== 'undefined' && !document.documentElement.dataset.theme) {
        document.documentElement.dataset.theme = 'dark'
    }
    return DEFAULTS.theme
}

/** Animations and High contrast on the page: `html[data-motion]` is reduce at Off and subtle at Subtle (else absent, and the system's own query decides), `html[data-contrast]` high or off (styles.css). */
export function applyLook(s: { effects?: Settings['effects']; reduceMotion?: Settings['reduceMotion']; contrast: Settings['contrast']; cardsLandscape?: boolean }) {
    if (typeof document === 'undefined') return
    const root = document.documentElement
    // Card shape: the stylesheet and the grid's row height read it (`html[data-cards="landscape"]`).
    if (s.cardsLandscape) root.dataset.cards = 'landscape'
    else delete root.dataset.cards
    applyFast(s)
    const mark = motionMark(effectsOf(s))
    if (mark) root.dataset.motion = mark
    else delete root.dataset.motion
    if (s.contrast === 'on') root.dataset.contrast = 'high'
    else if (s.contrast === 'off') root.dataset.contrast = 'off'
    else delete root.dataset.contrast
}

export function applyTheme(theme: Theme) {
    if (typeof document !== 'undefined') {
        document.documentElement.dataset.theme = theme
        // The browser's own bars take the page's ground: index.html's pair follow the device, a chosen theme pins both.
        const ground = { dark: '#0c0e10', light: '#f6fafd', black: '#000000' }
        document.querySelectorAll<HTMLMetaElement>('meta[name=theme-color]').forEach((m) => {
            m.content = theme === 'system' ? (m.getAttribute('media')?.includes('light') ? ground.light : ground.dark) : ground[theme]
        })
    }
    try {
        globalThis.localStorage?.setItem(THEME_KEY, theme)
    } catch {}
}

/**
 * The smallest size to filter lists by. The shared rules take exactly the default floor as not picked
 * (small episodes and long videos show), so a picked 50 MB goes one byte higher.
 */
export function filterMin(): number {
    const { sizeMin, sizeChosen } = settings()
    return sizeChosen && sizeMin === SIZE_DEFAULTS.sizeMin ? sizeMin + 1 : sizeMin
}

/**
 * Writes the size limits the viewer chose (the rows, the switch): `sizeChosen` goes with them, so a saved 0
 * is told from the default of before. [fresh] puts the defaults back (Reset size limits).
 */
export function setSizeLimits(patch: Partial<Pick<Settings, 'sizeMin' | 'sizeMax'>>, fresh = false) {
    const next = { ...settings(), ...(fresh ? SIZE_DEFAULTS : { ...patch, sizeChosen: true }) }
    setSettings(next)
    write('settings', next)
}

export function setSetting<K extends keyof Settings>(key: K, value: Settings[K]) {
    const next = { ...settings(), [key]: value }
    setSettings(next)
    write('settings', next)
    if (key === 'theme') applyTheme(value as Theme)
    if (key === 'effects' || key === 'contrast' || key === 'cardsLandscape') applyLook(next)
}
