// The measured half of Fast mode: the gaps between animation frames, only for a second after a key
// or a scroll, so a page at rest costs nothing. Left out: the first 10 s, the first day of a
// version, a screen's first visit and anything while a video is open.
import { addWindow, figuresFor, INPUT_MS, judgeWindow, screenOf, TV_WINDOW, watchDone, WINDOW } from './fast.ts'
import { fastFigures, fastLogLines, fastNow, readKey, saveFigures, writeKey } from './fastState.ts'
import { supply } from '../logs.ts'
import { onGlobal } from './globalInput.ts'

const SEEN_KEY = 'tmplayer-fast-since'
const START_MS = 10_000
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
    if (typeof requestAnimationFrame !== 'function' || !settledIn(version, Date.now())) return
    const start = Date.now()
    const gaps: Record<string, number[]> = {}
    const visited: Record<string, boolean> = {}
    let screen = ''
    let first = true
    let until = 0
    let last = 0
    let running = false

    const where = () => {
        const base = (import.meta.env && import.meta.env.BASE_URL) || '/'
        const path = location.pathname
        return path.indexOf(base) === 0 ? `/${path.slice(base.length)}` : path
    }
    const videoOpen = () => where().indexOf('/watch') === 0 || [].some.call(document.getElementsByTagName('video'), (v: HTMLVideoElement) => !v.paused)

    const frame = (now: number) => {
        if (now > until || document.hidden) {
            running = false
            return
        }
        const ms = now - last
        last = now
        if (!first && ms > 0 && ms < 1000) {
            const list = gaps[screen] || (gaps[screen] = [])
            list.push(ms)
            const tv = document.documentElement.dataset.form === 'tv'
            if (list.length >= (tv ? TV_WINDOW : WINDOW)) {
                const w = judgeWindow(list, tv)
                saveFigures(addWindow(figuresFor(fastFigures(), version, fastNow()), screen, { frames: list.length, ...w }, start))
                gaps[screen] = []
            }
        }
        requestAnimationFrame(frame)
    }

    const input = () => {
        const next = screenOf(where())
        if (next !== screen) {
            first = !visited[next]
            visited[next] = true
            screen = next
        }
        const now = performance.now()
        if (now < START_MS || videoOpen() || watchDone(figuresFor(fastFigures(), version, fastNow()))) {
            until = 0
            return
        }
        until = now + INPUT_MS
        if (running) return
        running = true
        requestAnimationFrame((t) => {
            last = t
            frame(t)
        })
    }
    // Home is on screen before the first key: that visit is the first one.
    screen = screenOf(where())
    visited[screen] = true
    for (const type of ['keydown', 'wheel', 'touchmove', 'scroll']) onGlobal(window, type, input, { capture: true, passive: true })
}
