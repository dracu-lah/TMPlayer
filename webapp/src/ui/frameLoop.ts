// The frame watch's loop, apart from the browser so it runs under `node --test`: gaps between
// animation frames for a second after an input, each checked against the screen it started on.
import { INPUT_MS } from './fast.ts'

const START_MS = 10_000

export interface LoopHost {
    now: () => number
    request: (frame: (time: number) => void) => void
    hidden: () => boolean
    screen: () => string
    video: () => boolean
    /** Nothing left to learn. */
    done: () => boolean
    gap: (screen: string, ms: number) => void
    /** Calls `input` on every key or scroll; returns the way to stop. */
    listen: (input: () => void) => () => void
}

export function frameLoop(host: LoopHost) {
    const visited: Record<string, boolean> = {}
    // Home is on screen before the first key: that visit is the first one.
    let screen = host.screen()
    visited[screen] = true
    let first = true
    let until = 0
    let last = 0
    let running = false

    const frame = (time: number) => {
        // A navigation or a player started since the input: these frames belong to neither screen.
        if (time > until || host.hidden() || host.video() || host.screen() !== screen) {
            running = false
            return
        }
        const ms = time - last
        last = time
        if (!first && ms > 0 && ms < 1000) {
            host.gap(screen, ms)
            if (host.done()) {
                running = false
                return stop()
            }
        }
        host.request(frame)
    }

    const stop = host.listen(() => {
        if (host.done()) return stop()
        const next = host.screen()
        if (next !== screen) {
            first = !visited[next]
            visited[next] = true
            screen = next
        }
        const now = host.now()
        if (now < START_MS || host.video()) {
            until = 0
            return
        }
        until = now + INPUT_MS
        if (running) return
        running = true
        host.request((time) => {
            last = time
            frame(time)
        })
    })
}
