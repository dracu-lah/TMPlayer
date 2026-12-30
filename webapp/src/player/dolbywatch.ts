// A browser can say yes to `dvh1` and then show no picture and no error (Chromium plays the sound
// alone). This watches for the picture while the video plays, and remembers, for this browser, that
// Dolby Vision did not work so the next video does not try it.

/** Seconds of playing without a picture that count as none. */
const BLIND_S = 3
/** How long a video that wants to play, with data in hand and nothing decoded, may stand still. */
const STALL_MS = 8000
const TICK_MS = 500

export interface Watch {
    /** Stops watching. */
    (): void
}

type Video = HTMLVideoElement & { webkitDecodedFrameCount?: number }

/** Frames decoded so far, or null where the browser does not count them. */
function frames(v: Video): number | null {
    const n = v.getVideoPlaybackQuality?.().totalVideoFrames ?? v.webkitDecodedFrameCount
    return typeof n === 'number' ? n : null
}

function inHand(v: Video): number {
    const b = v.buffered
    for (let i = 0; i < (b?.length ?? 0); i++) if (v.currentTime >= b.start(i) - 0.1 && v.currentTime < b.end(i)) return b.end(i) - v.currentTime
    return 0
}

/**
 * Calls `onNone` once when the video plays with no picture, or `onPicture` once when it shows one.
 * With `sizeOnly` the picture's size alone is judged: a TV's own player, or a browser seen to count
 * no frames for a picture it shows. `onNone` is told the width, which says which of the two failed.
 */
export function watchPicture(video: HTMLVideoElement, on: { none: (why: string, width: number) => void; picture?: () => void }, sizeOnly = false, every = TICK_MS): Watch {
    const v = video as Video
    let played = 0
    let last = v.currentTime
    let stillSince = 0
    const stop = () => clearInterval(timer)
    const timer = setInterval(() => {
        const moved = v.currentTime - last
        last = v.currentTime
        if (v.paused || v.seeking || v.ended || (typeof document !== 'undefined' && document.hidden)) {
            stillSince = 0
            return
        }
        const width = v.videoWidth
        const count = sizeOnly ? null : frames(v)
        const seen = width > 0 && count !== 0
        if (moved > 0.05 && moved < 2) {
            stillSince = 0
            played += moved
            if (seen && played >= 0.5) {
                stop()
                on.picture?.()
            } else if (!seen && played >= BLIND_S) {
                stop()
                on.none(width ? 'no decoded frames' : 'no video size', width)
            }
        } else if (!sizeOnly && !(width > 0 && count) && inHand(v) >= 2) {
            stillSince ||= Date.now()
            if (Date.now() - stillSince >= STALL_MS) {
                stop()
                on.none('stuck with nothing decoded', width)
            }
        } else stillSince = 0
    }, every)
    return stop
}

/**
 * A file the browser played without a picture is being repacked: the browser is remembered for it
 * only once the repack shows one, so a broken file does not change how later ones play.
 */
export function keepNativeOff(video: HTMLVideoElement, s: Store | null = store(), ua = agent(), every?: number): Watch {
    return watchPicture(
        video,
        {
            picture: () => rememberDolby({ nativeOff: true }, s, ua),
            // A size and no frames from the repack too: this browser does not count them.
            none: (_, width) => void (width && rememberDolby({ blind: true }, s, ua)),
        },
        dolbyMemory(s, ua).blind,
        every,
    )
}

const KEY = 'tmplayer-dolby'

export interface Memory {
    /** `dvh1` in the Media Source showed nothing here, and the plain repack did. */
    off?: boolean
    /** A Dolby Vision file played by the browser itself showed nothing. */
    nativeOff?: boolean
    /** This browser counts no frames for a picture it shows: the size alone is judged. */
    blind?: boolean
}

type Store = Pick<Storage, 'getItem' | 'setItem'>

function store(): Store | null {
    try {
        return localStorage
    } catch {
        return null
    }
}

const agent = () => (typeof navigator !== 'undefined' ? navigator.userAgent : '')

/** What was learnt on this browser; a browser update starts over. */
export function dolbyMemory(s: Store | null = store(), ua = agent()): Memory {
    try {
        const m = JSON.parse(s?.getItem(KEY) ?? 'null')
        return m && m.ua === ua ? { off: m.off === true, nativeOff: m.nativeOff === true, blind: m.blind === true } : {}
    } catch {
        return {}
    }
}

export function rememberDolby(what: Memory, s: Store | null = store(), ua = agent()) {
    try {
        s?.setItem(KEY, JSON.stringify({ ...dolbyMemory(s, ua), ...what, ua }))
    } catch {
        // Storage refused (a private window): the next video tries again and falls back again.
    }
}
