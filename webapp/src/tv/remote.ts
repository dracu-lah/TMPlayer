// What a remote's key means to the player (plan 8.5, session 21): the arrows, OK, Back and the
// media keys, by `key` and by the codes the TV makers send (webOS, Tizen, Android TV's browser,
// HbbTV). Anything else is a key the page may use itself (a digit, a letter on a USB keyboard).
export type RemoteKey = 'up' | 'down' | 'left' | 'right' | 'ok' | 'back' | 'play' | 'pause' | 'playpause' | 'stop' | 'forward' | 'rewind' | 'next' | 'previous' | 'info' | 'captions'

const BY_KEY: Record<string, RemoteKey> = {
    ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right', Up: 'up', Down: 'down', Left: 'left', Right: 'right',
    Enter: 'ok', Select: 'ok', Accept: 'ok',
    Escape: 'back', Backspace: 'back', GoBack: 'back', BrowserBack: 'back', XF86Back: 'back', Back: 'back',
    MediaPlay: 'play', MediaPause: 'pause', Pause: 'pause', MediaPlayPause: 'playpause', MediaStop: 'stop',
    MediaFastForward: 'forward', MediaRewind: 'rewind', MediaTrackNext: 'next', MediaTrackPrevious: 'previous',
    Info: 'info', Caption: 'captions', ChannelUp: 'next', ChannelDown: 'previous',
}

/** Play 415, Pause 19, Stop 413, Rewind 412, Fast forward 417, Info 457, CC 460 and Back 461 (webOS); 10252 play/pause and 10009 Back (Tizen). */
const BY_CODE: Record<number, RemoteKey> = {
    38: 'up', 40: 'down', 37: 'left', 39: 'right', 13: 'ok',
    27: 'back', 8: 'back', 461: 'back', 10009: 'back', 166: 'back',
    415: 'play', 19: 'pause', 413: 'stop', 412: 'rewind', 417: 'forward', 10252: 'playpause', 179: 'playpause', 178: 'stop',
    // webOS: Info 457 and the CC key 460 (Tizen's Info is 457 too).
    457: 'info', 460: 'captions',
    // Tizen: CC 10221, previous and next track 10232 and 10233, Channel up and down 427 and 428.
    10221: 'captions', 10232: 'previous', 10233: 'next', 427: 'next', 428: 'previous',
}

/** The key's meaning, or null for one the remote does not use (a digit, a letter). */
export function remoteKey(e: KeyboardEvent): RemoteKey | null {
    const named = BY_KEY[e.key]
    if (named) return named
    // A TV that sends no name (or "Unidentified") is known by its code alone.
    if (!e.key || e.key === 'Unidentified') return BY_CODE[e.keyCode || e.which] ?? null
    return null
}

/** The keys that act once per press, their repeats taken and dropped: Stop, Info, CC, Next and Previous (Android's repeatCount == 0, PB2-10). */
export function oncePerPress(key: RemoteKey): boolean {
    return key === 'stop' || key === 'info' || key === 'captions' || key === 'next' || key === 'previous'
}

/** The keys a Samsung TV hands a page only once asked for each. The wrapper's page (tv/shell) asks for the same list, in the same order
 * (its report of what it got is one bit a key, tv/facts.ts): the ten digits stay last. */
export const TIZEN_KEYS = [
    'MediaPlayPause', 'MediaPlay', 'MediaPause', 'MediaStop', 'MediaFastForward', 'MediaRewind', 'MediaTrackPrevious', 'MediaTrackNext',
    'ChannelUp', 'ChannelDown', 'Info', 'Caption', 'ColorF0Red', 'ColorF1Green', 'ColorF2Yellow', 'ColorF3Blue',
    '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
]

interface TvWindow {
    tizen?: { application?: { getCurrentApplication(): { exit(): void } } }
    webOS?: { platformBack?: () => void }
    PalmSystem?: { platformBack?: () => void }
    navigator: { userAgent: string }
    close(): void
}

/** How to leave the app on a Samsung or LG TV; null anywhere else, where Back on Home stays as it is. */
export function leaveApp(w: TvWindow): (() => void) | null {
    if (!w.tizen?.application && !w.webOS && !w.PalmSystem && !/Tizen|Web0S|webOS/.test(w.navigator.userAgent)) return null
    return () => {
        if (w.tizen?.application) w.tizen.application.getCurrentApplication().exit()
        else if (w.webOS?.platformBack) w.webOS.platformBack()
        else if (w.PalmSystem?.platformBack) w.PalmSystem.platformBack()
        else w.close()
    }
}
