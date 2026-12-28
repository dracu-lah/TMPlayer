// Fast mode as it is in this browser: the choice (this device only, never synced or backed up, kept
// on sign out), what it comes to, and `html[data-fast]`, which the stylesheet and index.html read.
// Every read and write of storage is guarded: a TV with storage blocked still starts, on Automatic.
import { createSignal, untrack } from 'solid-js'
import { choiceOf, decodeFigures, encodeFigures, emptyFigures, fastModeLines, resolveFast, weakFacts, type Facts, type Fast, type FastChoice, type Figures } from './fast.ts'
import { effectsOf } from './effects.ts'

const CHOICE_KEY = 'tmplayer-fast'
/** The last answer, for index.html to mark the page before the first paint. */
const ON_KEY = 'tmplayer-fast-on'
const FRAMES_KEY = 'tmplayer-fast-frames'
const CARD_KEY = 'tmplayer-fast-card'

export const readKey = (key: string): string | null => {
    try {
        return globalThis.localStorage.getItem(key)
    } catch {
        return null
    }
}

export const writeKey = (key: string, value: string) => {
    try {
        globalThis.localStorage.setItem(key, value)
    } catch {}
}

export function deviceFacts(): Facts {
    const n = (typeof navigator === 'undefined' ? {} : navigator) as { deviceMemory?: number; hardwareConcurrency?: number }
    return { memoryGb: n.deviceMemory, cores: n.hardwareConcurrency }
}

let figures = decodeFigures(readKey(FRAMES_KEY))
// Read once: a verdict reached while the page is open applies at the next start, never under a scroll.
let slow = figures.verdict === 'slow'
let effects: { effects?: string; reduceMotion?: string } = {}

const [choice, setChoice] = createSignal<FastChoice>(choiceOf(readKey(CHOICE_KEY)))
const [fast, setFast] = createSignal<Fast>(resolveFast(untrack(choice), weakFacts(deviceFacts()), slow, undefined))
const [closed, setClosed] = createSignal(readKey(CARD_KEY) === '1')

export const fastChoice = choice
export const fastMode = fast
export const fastOn = () => fast().on
/** The same, without following it: a picture asked for keeps its size until it is asked for again. */
export const fastNow = () => untrack(fastOn)

/** Settings are loaded or changed: works the answer out again and marks the page. */
export function applyFast(s: { effects?: string; reduceMotion?: string } = effects) {
    effects = { effects: s.effects, reduceMotion: s.reduceMotion }
    const next = resolveFast(untrack(choice), weakFacts(deviceFacts()), slow, effects.effects)
    setFast(next)
    writeKey(ON_KEY, next.on ? '1' : '0')
    if (typeof document === 'undefined') return
    if (next.on) document.documentElement.setAttribute('data-fast', '')
    else document.documentElement.removeAttribute('data-fast')
}

export function chooseFast(next: FastChoice) {
    // Picking Automatic again forgets what was measured and measures afresh.
    if (next === 'automatic') {
        slow = false
        saveFigures(emptyFigures())
    }
    setChoice(next)
    writeKey(CHOICE_KEY, next)
    applyFast()
}

export const fastFigures = () => figures
export function saveFigures(next: Figures) {
    figures = next
    writeKey(FRAMES_KEY, encodeFigures(next))
}

/** Home's notice: Automatic turned Fast mode on and nobody has answered. */
export const fastCardDue = () => !closed() && choice() === 'automatic' && fast().on
export function closeFastCard() {
    setClosed(true)
    writeKey(CARD_KEY, '1')
}

export const fastLogLines = (): string[] => untrack(() => fastModeLines(fast(), choice(), deviceFacts(), effectsOf(effects), figures))
