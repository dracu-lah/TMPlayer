// The player's own frames for the seek bar's card (TP2, owner 2026-12-08): the playing element drawn
// small, about once every OWN_STEP_MS of the video, into an in-memory FrameRing. Only what is on the
// screen anyway is drawn, so nothing is downloaded for a picture (decision 8); no second element on
// the stream, which is what the old FrameGrabber was. Not made on the TV layout (storyboard only there).
import { FrameRing } from './previewFrames'

/** The width a frame is drawn at: the phone's card is 160 wide, the desktop's 240. */
const FRAME_WIDTH = 240
const QUALITY = 0.7
/** How often the element is looked at; a frame is drawn only when its slot has none yet. */
const LOOK_MS = 1000
/** Draws that fail in a row (a tainted canvas, a lost context) before it stops trying for this video. */
const MAX_FAILURES = 3

export class OwnFrames {
    readonly ring = new FrameRing((url) => URL.revokeObjectURL(url))
    private canvas: HTMLCanvasElement | null = null
    private busy = false
    private closed = false
    private failures = 0
    private readonly timer: number
    private readonly video: HTMLVideoElement
    private readonly onChange: () => void
    private readonly look = () => this.sample()

    /** `onChange` is called after each frame kept, so the card looks again. */
    constructor(video: HTMLVideoElement, onChange: () => void) {
        this.video = video
        this.onChange = onChange
        this.timer = window.setInterval(this.look, LOOK_MS)
        for (const e of EVENTS) video.addEventListener(e, this.look)
    }

    /** Draws the moment on screen when its slot has no frame yet; skips a hidden page, a seek under way and an element with no picture (the canvas engine draws its own). */
    sample() {
        const v = this.video
        if (this.closed || this.busy || document.hidden || v.seeking || v.readyState < 2 || !v.videoWidth || !v.videoHeight) return
        const ms = v.currentTime * 1000
        if (!Number.isFinite(ms) || ms < 0 || this.ring.has(ms)) return
        this.busy = true
        void this.draw(ms).finally(() => (this.busy = false))
    }

    private async draw(ms: number) {
        const v = this.video
        try {
            const width = Math.min(FRAME_WIDTH, v.videoWidth)
            const height = Math.max(1, Math.round((width * v.videoHeight) / v.videoWidth))
            const c = (this.canvas ??= document.createElement('canvas'))
            c.width = width
            c.height = height
            const g = c.getContext('2d')
            if (!g) throw new Error('No 2D context')
            g.drawImage(v, 0, 0, width, height)
            const blob = await new Promise<Blob | null>((done) => c.toBlob(done, 'image/jpeg', QUALITY))
            if (!blob) throw new Error('No JPEG')
            this.failures = 0
            if (this.closed) return
            if (this.ring.put(ms, URL.createObjectURL(blob), blob.size)) this.onChange()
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
        this.canvas = null
        this.ring.clear()
    }
}

/** A frame is drawn at once when the picture changes without playing on: a seek lands, a pause, the first frame. */
const EVENTS = ['seeked', 'pause', 'loadeddata'] as const
