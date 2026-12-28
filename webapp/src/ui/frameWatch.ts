// The measured half of Fast mode: the gaps between animation frames, only for a second after a key
// or a scroll, so a page at rest costs nothing. Left out: the first 10 s, the first day of a
// version, a screen's first visit and anything while a video is open.
import { addWindow, figuresFor, judgeWindow, screenOf, TV_WINDOW, watchDone, WINDOW } from './fast.ts'
import { fastFigures, fastLogLines, fastNow, readKey, saveFigures, writeKey } from './fastState.ts'
import { frameLoop } from './frameLoop.ts'
import { supply } from '../logs.ts'
import { onGlobal } from './globalInput.ts'

const SEEN_KEY = 'tmplayer-fast-since'
const DAY_MS = 24 * 3600_000

/** Whether this version has been here a day; the first look at a version notes the time. */
export function settledIn(version: string, now: number): boolean {
    const [was, since] = (readKey(SEEN_KEY) ?? '').split('|')
    const at = Number(since)
    if (was === version && at > 0 && at <= now) return now - at >= DAY_MS
    writeKey(SEEN_KEY, `${version}|${now}`)
    return false
}

export function startFrameWatch(version: string) {
    supply('fast', fastLogLines)
    const done = () => watchDone(figuresFor(fastFigures(), version, fastNow()))
    if (typeof requestAnimationFrame !== 'function' || !settledIn(version, Date.now()) || done()) return
    const start = Date.now()
    const gaps: Record<string, number[]> = {}
    const where = () => {
        const base = (import.meta.env && import.meta.env.BASE_URL) || '/'
        const path = location.pathname
        return path.indexOf(base) === 0 ? `/${path.slice(base.length)}` : path
    }
    frameLoop({
        now: () => performance.now(),
        request: (frame) => requestAnimationFrame(frame),
        hidden: () => document.hidden,
        screen: () => screenOf(where()),
        video: () => where().indexOf('/watch') === 0 || [].some.call(document.getElementsByTagName('video'), (v: HTMLVideoElement) => !v.paused),
        done,
        gap: (screen, ms) => {
            const list = gaps[screen] || (gaps[screen] = [])
            list.push(ms)
            const tv = document.documentElement.dataset.form === 'tv'
            if (list.length < (tv ? TV_WINDOW : WINDOW)) return
            const w = judgeWindow(list, tv)
            saveFigures(addWindow(figuresFor(fastFigures(), version, fastNow()), screen, { frames: list.length, ...w }, start))
            gaps[screen] = []
        },
        listen: (input) => {
            const off = ['keydown', 'wheel', 'touchmove', 'scroll'].map((type) => onGlobal(window, type, input, { capture: true, passive: true }))
            return () => off.forEach((remove) => remove())
        },
    })
}
