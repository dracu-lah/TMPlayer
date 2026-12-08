// The player's own frames for the seek bar's card (TP2, owner 2026-12-08): the playing element drawn
// small, the first one right after the first decoded frame (so a card has a nearest frame from the first
// second on, never the time alone while a picture is on the screen), then about once every OWN_STEP_MS of
// the video and on seeked and pause, into an in-memory FrameRing. Only what is on the
// screen anyway is drawn, so nothing is downloaded for a picture (decision 8); no second element on
// the stream, which is what the old FrameGrabber was. Not made on the TV layout (storyboard only there).
import { FrameRing } from './previewFrames.ts'

/** The width a frame is drawn at: the phone's card is 160 wide, the desktop's 240. */
const FRAME_WIDTH = 240
const QUALITY = 0.7
/** How often the element is looked at; a frame is drawn only when its slot has none yet. */
export const LOOK_MS = 1000
/** Draws that fail in a row (a tainted canvas, a lost context) before it stops trying for this video. */
const MAX_FAILURES = 3

/** The part of a video element the sampler reads and listens to (a fake stands in for it in the tests). */
export type SampledVideo = Pick<HTMLVideoElement, 'currentTime' | 'seeking' | 'readyState' | 'videoWidth' | 'videoHeight' | 'addEventListener' | 'removeEventListener'> & {
    requestVideoFrameCallback?: (callback: () => void) => number
}

/** Turns what the element shows now into a kept picture (`url`, `bytes`), null for none. Canvas and JPEG in the page. */
export type Grab = (video: SampledVideo) => Promise<{ url: string; bytes: number } | null>

const canvasGrab = (): Grab => {
    let canvas: HTMLCanvasElement | null = null
    return async (v) => {
        const width = Math.min(FRAME_WIDTH, v.videoWidth)
        const height = Math.max(1, Math.round((width * v.videoHeight) / v.videoWidth))
        const c = (canvas ??= document.createElement('canvas'))
        c.width = width
        c.height = height
        const g = c.getContext('2d')
        if (!g) throw new Error('No 2D context')
        g.drawImage(v as HTMLVideoElement, 0, 0, width, height)
        const blob = await new Promise<Blob | null>((done) => c.toBlob(done, 'image/jpeg', QUALITY))
        if (!blob) throw new Error('No JPEG')
        return { url: URL.createObjectURL(blob), bytes: blob.size }
    }
}

export class OwnFrames {
    readonly ring = new FrameRing((url) => URL.revokeObjectURL?.(url))
    private busy = false
    private closed = false
    private failures = 0
    private readonly timer: ReturnType<typeof setInterval>
    private readonly video: SampledVideo
    private readonly onChange: () => void
    private readonly grab: Grab
    private readonly look = () => void this.sample()

    /** `onChange` is called after each frame kept, so the card looks again. `grab` is for the tests. */
    constructor(video: SampledVideo, onChange: () => void, grab: Grab = canvasGrab()) {
        this.video = video
        this.onChange = onChange
        this.grab = grab
        this.timer = setInterval(this.look, LOOK_MS)
        for (const e of EVENTS) video.addEventListener(e, this.look)
        this.firstFrame()
    }

    /**
     * Where the browser says when a frame is on the screen (`requestVideoFrameCallback`), the first
     * picture is drawn at that moment, not up to a second later; asked again until one is kept.
     */
    private firstFrame() {
        const ask = this.video.requestVideoFrameCallback
        if (typeof ask !== 'function') return
        ask.call(this.video, () => {
            if (this.closed) return
            void this.sample().then(() => {
                if (!this.closed && this.ring.size === 0) this.firstFrame()
            })
        })
    }

    /** Draws the moment on screen when its slot has no frame yet; skips a hidden page, a seek under way and an element with no picture (the canvas engine draws its own). */
    sample(): Promise<void> {
        const v = this.video
        if (this.closed || this.busy || (typeof document !== 'undefined' && document.hidden) || v.seeking || v.readyState < 2 || !v.videoWidth || !v.videoHeight) return Promise.resolve()
        const ms = v.currentTime * 1000
        if (!Number.isFinite(ms) || ms < 0 || this.ring.has(ms)) return Promise.resolve()
        this.busy = true
        return this.draw(ms).finally(() => (this.busy = false))
    }

    private async draw(ms: number) {
        try {
            const made = await this.grab(this.video)
            if (!made) throw new Error('No picture')
            this.failures = 0
            if (this.closed) {
                URL.revokeObjectURL?.(made.url)
                return
            }
            if (this.ring.put(ms, made.url, made.bytes)) this.onChange()
        } catch (e) {
            if (++this.failures >= MAX_FAILURES) {
                console.warn('[player] own preview frames stopped', e)
                this.stop()
            }
        }
    }

    private stop() {
        clearInterval(this.timer)
        for (const e of EVENTS) this.video.removeEventListener(e, this.look)
    }

    /** Leaving the player: no more draws, every frame given back. */
    destroy() {
        if (this.closed) return
        this.closed = true
        this.stop()
        this.ring.clear()
    }
}

/** A frame is drawn at once when the picture changes without playing on: a seek lands, a pause, the first frame. */
const EVENTS = ['seeked', 'pause', 'loadeddata', 'canplay', 'playing'] as const
