// Fast mode's rules on the web, the mirror of core's FastMode, FrameVerdict and FastModeLines (change
// both sides together). The web knows fewer facts (memory and cores, no Android), and a frame is late
// against its window's own median, since a browser does not say a frame's deadline: an iPhone saving
// power draws 30 a second and is not slow. Pure, so it runs under `node --test`.

export type FastChoice = 'automatic' | 'on' | 'off'
export type FastReason = 'hand' | 'full-by-hand' | 'memory' | 'slow-frames' | 'none'
export interface Fast {
    on: boolean
    reason: FastReason
}

/** What the browser says about the device; either may be missing (Safari, an old TV). */
export interface Facts {
    memoryGb?: unknown
    cores?: unknown
}

/** The stored word; anything else reads as Automatic. */
export const choiceOf = (stored: unknown): FastChoice => (stored === 'on' || stored === 'off' ? stored : 'automatic')

const atMost = (value: unknown, most: number) => typeof value === 'number' && value > 0 && value <= most

/**
 * The facts in [nav]. Some versions of Apple's WebKit say two cores whatever the device has, so there
 * the count is left out and the measured frames decide. An iPad may call itself a Mac.
 */
export function factsOf(nav: { userAgent?: string; deviceMemory?: unknown; hardwareConcurrency?: unknown }): Facts {
    const ua = nav.userAgent ?? ''
    const apple = /iPhone|iPad|iPod/.test(ua) || (/Macintosh.*AppleWebKit/.test(ua) && !/Chrome|Chromium/.test(ua))
    return { memoryGb: nav.deviceMemory, cores: apple ? undefined : nav.hardwareConcurrency }
}

/** Weak before anything is drawn: 2 GB or less, or two cores or less. */
export const weakFacts = (f: Facts): boolean => atMost(f.memoryGb, 2) || atMost(f.cores, 2)

/** [effects] is the stored word of "Animations and effects": a stored "full" was pressed by hand. */
export function resolveFast(choice: FastChoice, weak: boolean, slow: boolean, effects: string | undefined): Fast {
    if (choice !== 'automatic') return { on: choice === 'on', reason: 'hand' }
    if (effects === 'full') return { on: false, reason: 'full-by-hand' }
    if (weak) return { on: true, reason: 'memory' }
    return slow ? { on: true, reason: 'slow-frames' } : { on: false, reason: 'none' }
}

/** Frames count only this long after a key or a scroll. */
export const INPUT_MS = 1_000
export const WINDOW = 300
export const TV_WINDOW = 60
const LATE_PERCENT = 12
const TV_P90_MS = 50
const LAST_WINDOWS = 4
const SLOW_WINDOWS = 3
const SLOW_STARTS = 2
const SCREENS = 8

/** One window of frame gaps (ms): how many were late, the 90th percentile, and whether it was slow. */
export function judgeWindow(gaps: readonly number[], tv: boolean): { late: number; p90: number; slow: boolean } {
    const sorted = gaps.slice().sort((a, b) => a - b)
    const median = sorted[Math.floor(sorted.length / 2)] ?? 0
    // Never against less than 60 a second: a 120 Hz screen that drops to 60 is not slow.
    const late = sorted.filter((ms) => ms > Math.max(median, 16.7) * 2).length
    const p90 = sorted[Math.ceil((sorted.length * 9) / 10) - 1] ?? 0
    return { late, p90: Math.round(p90), slow: tv ? p90 > TV_P90_MS : late * 100 >= sorted.length * LATE_PERCENT }
}

export type Verdict = 'measuring' | 'fine' | 'slow'
export interface Screen {
    name: string
    frames: number
    late: number
    p90: number
    windows: number
}
export interface Figures {
    version: string
    fast: boolean
    verdict: Verdict
    windows: { slow: boolean; start: number }[]
    screens: Screen[]
}

export const emptyFigures = (): Figures => ({ version: '', fast: false, verdict: 'measuring', windows: [], screens: [] })

/** [f] for [version] measured with Fast mode [fast]: the same when nothing changed, else an empty sheet. A slow verdict stays. */
export function figuresFor(f: Figures, version: string, fast: boolean): Figures {
    if (f.version === version && f.fast === fast) return f
    return { ...emptyFigures(), version, fast, verdict: f.verdict === 'slow' ? 'slow' : 'measuring' }
}

export function addWindow(f: Figures, name: string, w: { frames: number; late: number; p90: number; slow: boolean }, start: number): Figures {
    const windows = [...f.windows, { slow: w.slow, start }].slice(-LAST_WINDOWS)
    const was = f.screens.find((s) => s.name === name)
    const now: Screen = was
        ? { name, frames: was.frames + w.frames, late: was.late + w.late, p90: Math.floor((was.p90 * was.windows + w.p90) / (was.windows + 1)), windows: was.windows + 1 }
        : { name, frames: w.frames, late: w.late, p90: w.p90, windows: 1 }
    const slow = windows.filter((x) => x.slow)
    let verdict = f.verdict
    // Measured with Fast mode on, frames cannot say what the device does without it.
    if (verdict === 'measuring' && !f.fast) {
        if (slow.length >= SLOW_WINDOWS && new Set(slow.map((x) => x.start)).size >= SLOW_STARTS) verdict = 'slow'
        // Slow enough but from one start only: the next start decides.
        else if (windows.length >= LAST_WINDOWS && slow.length < SLOW_WINDOWS) verdict = 'fine'
    }
    return { ...f, verdict, windows, screens: [now, ...f.screens.filter((s) => s.name !== name)].slice(0, SCREENS) }
}

/** Whether the watch has nothing left to learn. */
export const watchDone = (f: Figures): boolean => f.screens.length > 0 && (f.fast || f.verdict !== 'measuring') && f.windows.length >= LAST_WINDOWS

const NAMES = ['home', 'chats', 'chat', 'search', 'settings', 'title', 'library', 'folder', 'recent', 'downloads', 'lists', 'added-chats', 'setup', 'history']

/** A screen's name for the logs: one of our own words, never anything else from the address. */
export function screenOf(path: string): string {
    const first = path.split('/')[1] ?? ''
    return !first ? 'home' : NAMES.indexOf(first) >= 0 ? first : 'other'
}

export const encodeFigures = (f: Figures): string => JSON.stringify(f)

const count = (v: unknown): v is number => typeof v === 'number' && Number.isInteger(v) && v >= 0 && v <= 1e15

/** What [text] holds. Anything unreadable is left out; nothing readable is an empty sheet. */
export function decodeFigures(text: string | null): Figures {
    const out = emptyFigures()
    if (!text || text.length > 4096) return out
    let raw: Record<string, unknown>
    try {
        raw = JSON.parse(text)
    } catch {
        return out
    }
    if (typeof raw !== 'object' || raw === null) return out
    if (typeof raw.version === 'string') out.version = raw.version.replace(/[^A-Za-z0-9._-]/g, '').slice(0, 32)
    out.fast = raw.fast === true
    if (raw.verdict === 'fine' || raw.verdict === 'slow') out.verdict = raw.verdict
    for (const w of Array.isArray(raw.windows) ? raw.windows.slice(-LAST_WINDOWS) : []) {
        if (w && typeof w.slow === 'boolean' && count(w.start)) out.windows.push({ slow: w.slow, start: w.start })
    }
    for (const s of Array.isArray(raw.screens) ? raw.screens.slice(0, SCREENS) : []) {
        if (!s || (NAMES.indexOf(s.name) < 0 && s.name !== 'other')) continue
        if (!count(s.frames) || !count(s.late) || !count(s.p90) || !count(s.windows) || !s.frames || !s.windows || s.late > s.frames) continue
        out.screens.push({ name: s.name, frames: s.frames, late: s.late, p90: s.p90, windows: s.windows })
    }
    return out
}

/** The two lines Send logs says about Fast mode, as core's FastModeLines writes them. */
export function fastModeLines(fast: Fast, choice: FastChoice, facts: Facts, animations: string, f: Figures): string[] {
    const known = [typeof facts.memoryGb === 'number' ? `${facts.memoryGb}GB` : '', typeof facts.cores === 'number' ? `${facts.cores}cores` : ''].filter(Boolean)
    const percent = (s: Screen) => Math.round((s.late * 100) / s.frames)
    const listed = f.screens
        .slice()
        .sort((a, b) => percent(b) - percent(a) || b.p90 - a.p90)
        .map((s, i) => `${s.name} ${percent(s)}% p90 ${s.p90}ms (${s.windows}${i === 0 ? ' windows' : ''})`)
    return [
        `Fast mode: ${fast.on ? 'on' : 'off'}, chosen=${choice}, reason=${fast.reason}, facts=${known.join('/') || 'unknown'}, animations=${animations}`,
        listed.length
            ? `Late frames while moving: ${listed.join(', ')}; version ${f.version || 'unknown'}, fast=${f.fast ? 'on' : 'off'}`
            : 'Late frames while moving: not measured (first day, no scrolling)',
    ]
}
