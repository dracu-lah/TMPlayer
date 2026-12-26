// The canvas engine draws the picture itself, so the browser has no playing <video> to keep the screen on:
// this holds a screen wake lock while it plays. The browser drops the lock when the page is hidden; it is
// taken again when the page is back and still playing.

interface Lock {
    release(): Promise<void>
    addEventListener(type: 'release', listener: () => void): void
}
export interface ScreenSource {
    document: Pick<Document, 'visibilityState' | 'addEventListener' | 'removeEventListener'>
    wakeLock?: { request(type: 'screen'): Promise<Lock> }
}

const here = (): ScreenSource => ({ document, wakeLock: (navigator as { wakeLock?: ScreenSource['wakeLock'] }).wakeLock })

export function screenAwake(source: ScreenSource = here()) {
    let wanted = false
    let asking = false
    let held: Lock | null = null
    const take = async () => {
        if (!wanted || held || asking || !source.wakeLock || source.document.visibilityState !== 'visible') return
        asking = true
        try {
            const lock = await source.wakeLock.request('screen')
            if (!wanted) return void lock.release().catch(() => {})
            held = lock
            lock.addEventListener('release', () => {
                if (held === lock) held = null
            })
        } catch {
            // Battery saver or a browser that says no: the screen follows the device's own setting.
        } finally {
            asking = false
        }
    }
    const onVisible = () => void take()
    source.document.addEventListener('visibilitychange', onVisible)
    const set = (on: boolean) => {
        wanted = on
        if (on) return void take()
        const lock = held
        held = null
        lock?.release().catch(() => {})
    }
    return {
        /** True while the picture plays; false on pause and at the end. */
        set,
        close() {
            set(false)
            source.document.removeEventListener('visibilitychange', onVisible)
        },
    }
}
