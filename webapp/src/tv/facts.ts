// What a Samsung or LG TV allows, as plain facts for a problem report (ideas 2026-12-30, web 1 and 2).
// The package's own page (tv/shell) measures the TV and hands the result over in the address
// fragment, `#tvfacts=1.<wgt|ipk>.<x-y-z>.<apis>.<keys>`; this page adds what it can see itself.
// The fragment is anybody's to write: one strict form, a length limit, anything else is refused, and
// only numbers and fixed words ever come out of it. No model, firmware or device id.
import { tvDecodesHevc } from '../player/hevcnames.ts'
import { TIZEN_KEYS } from './remote.ts'

/** The shell's `apis` bits (tv/shell/index.html `measure`). */
const TIZEN = 1
const KEY_LIST = 2
const EXIT = 4
const WEBOS = 8

const SEGMENT = /^tvfacts=1\.(wgt|ipk)\.(\d{1,3})-(\d{1,3})-(\d{1,3})\.([0-9a-f])\.(none|[0-9a-f]{1,8})$/
/** The longest fragment looked at; ours is under 100. */
const MAX_HASH = 500
const STORE = 'tmplayer-tvfacts'
const DIGITS = 10

export interface ShellFacts {
    pkg: 'wgt' | 'ipk'
    version: string
    apis: number
    /** Which of TIZEN_KEYS the TV let the shell register, one bit each in that order; null where there is nothing to register with. */
    keys: number | null
}

/** The shell's facts in a `#...` fragment (or a stored segment), or null when there are none or they look wrong. */
export function parseTvFacts(hash: unknown): ShellFacts | null {
    if (typeof hash !== 'string' || hash.length > MAX_HASH) return null
    for (const part of hash.replace(/^#/, '').split('&')) {
        const m = SEGMENT.exec(part)
        if (!m) continue
        return {
            pkg: m[1] as ShellFacts['pkg'],
            version: `${Number(m[2])}.${Number(m[3])}.${Number(m[4])}`,
            apis: parseInt(m[5], 16),
            keys: m[6] === 'none' ? null : parseInt(m[6], 16),
        }
    }
    return null
}

let held: ShellFacts | null = null

/** Whether this page was opened by the TV package (.ipk or .wgt). */
export function inTvPackage(): boolean {
    return held !== null
}

/** Whether "get the app" is no help: inside the TV package, or in an LG or Samsung TV's browser, which has no app to get. */
export function appIsNoHelp(userAgent: string = navigator.userAgent): boolean {
    return inTvPackage() || tvDecodesHevc(userAgent)
}

/**
 * Reads the shell's facts at start and takes them out of the address. They are kept for this tab, so a
 * reload still has them. Runs before the LG service's own reading of the fragment. Never throws.
 */
export function takeTvFacts() {
    try {
        const hash = location.hash
        const parts = hash.replace(/^#/, '').split('&')
        const found = parts.find((p) => p.startsWith('tvfacts='))
        if (found === undefined) {
            held = parseTvFacts(sessionStorage.getItem(STORE))
            return
        }
        held = parseTvFacts(hash)
        const rest = parts.filter((p) => !p.startsWith('tvfacts=')).join('&')
        history.replaceState(history.state, '', location.pathname + location.search + (rest ? `#${rest}` : ''))
        if (held) sessionStorage.setItem(STORE, found)
    } catch {
        // No storage, or an address that cannot be rewritten: what was read stands.
    }
}

interface PageWindow {
    tizen?: { tvinputdevice?: { getSupportedKeys?(): { name: string }[] }; application?: unknown }
    webOS?: unknown
    PalmSystem?: unknown
    navigator: { userAgent: string; serviceWorker?: unknown; wakeLock?: unknown }
}

const count = (mask: number, from: number, to: number) => {
    let n = 0
    for (let i = from; i < to; i++) if (mask & (1 << i)) n++
    return n
}

function keysText(mask: number): string {
    const digitsFrom = TIZEN_KEYS.length - DIGITS
    return `keys ${count(mask, 0, TIZEN_KEYS.length)}/${TIZEN_KEYS.length}, digits ${count(mask, digitsFrom, TIZEN_KEYS.length)}/${DIGITS}`
}

function shellText(f: ShellFacts): string {
    const has: string[] = []
    if (f.apis & TIZEN) has.push('tizen', f.apis & KEY_LIST ? 'key list' : 'no key list', f.apis & EXIT ? 'exit' : 'no exit')
    if (f.apis & WEBOS) has.push('webos')
    if (!has.length) has.push('no TV API')
    if (f.keys !== null) has.push(keysText(f.keys))
    return `${f.pkg} ${f.version}: ${has.join(', ')}`
}

function pageText(w: PageWindow): string {
    const has: string[] = []
    try {
        const tizen = w.tizen
        has.push(tizen ? 'tizen' : w.webOS || w.PalmSystem ? 'webos' : 'no TV API')
        if (tizen) {
            const names = new Set(tizen.tvinputdevice?.getSupportedKeys?.().map((k) => k.name))
            has.push(`keys ${TIZEN_KEYS.filter((k) => names.has(k)).length}/${TIZEN_KEYS.length}`, tizen.application ? 'exit' : 'no exit')
        }
    } catch {
        has.push('keys refused')
    }
    has.push(w.navigator.serviceWorker ? 'sw' : 'no sw', w.navigator.wakeLock ? 'wake lock' : 'no wake lock')
    return has.join(', ')
}

/** The words a problem report carries on a TV, in English like the rest of its facts; null on anything else. */
export function tvLine(w: PageWindow, shell: ShellFacts | null = held): string | null {
    if (!shell && !/Tizen|Web0S|webOS/.test(w.navigator.userAgent)) return null
    return `${shell ? `${shellText(shell)}; ` : ''}page: ${pageText(w)}`
}
