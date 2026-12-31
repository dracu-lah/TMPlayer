// The feed over a fake Media Source: what a seek, or a browser that drops buffered data, must not
// leave frozen. `node --test "src/player/*.test.ts"` (pnpm test:player).
import assert from 'node:assert/strict'
import { test } from 'node:test'

type Range = [number, number]
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))

class FakeSourceBuffer extends EventTarget {
    updating = false
    mode = ''
    timestampOffset = 0
    ranges: Range[] = []
    get buffered() {
        const r = this.ranges
        return { length: r.length, start: (i: number) => r[i][0], end: (i: number) => r[i][1] }
    }
    /** Out of room, as a browser's quota is after some minutes. */
    full = false
    appendBuffer(data: Uint8Array) {
        if (this.full) throw new DOMException('full', 'QuotaExceededError')
        const at = this.timestampOffset + data[0] + data[1] * 256
        const all = [...this.ranges, [at, at + 1] as Range].sort((a, b) => a[0] - b[0])
        this.ranges = []
        for (const r of all) {
            const last = this.ranges[this.ranges.length - 1]
            if (last && r[0] <= last[1] + 0.01) last[1] = Math.max(last[1], r[1])
            else this.ranges.push([r[0], r[1]])
        }
        this.done()
    }
    remove(a: number, b: number) {
        this.drop(a, b)
        this.done()
    }
    drop(a: number, b: number) {
        this.ranges = this.ranges
            .flatMap(([s, e]) => [[s, Math.min(e, a)], [Math.max(s, b), e]] as Range[])
            .filter(([s, e]) => e > s)
    }
    private done() {
        this.updating = true
        setTimeout(() => {
            this.updating = false
            this.dispatchEvent(new Event('updateend'))
        }, 1)
    }
    abort() {}
    changeType() {}
}

let source: FakeSource
class FakeSource extends EventTarget {
    static isTypeSupported = () => true
    readyState = 'closed'
    duration = 0
    streaming = true
    sb: FakeSourceBuffer | null = null
    constructor() {
        super()
        source = this
        setTimeout(() => {
            this.readyState = 'open'
            this.dispatchEvent(new Event('sourceopen'))
        }, 1)
    }
    /** Every name a Source Buffer was asked for. */
    static asked: string[] = []
    static refuses: RegExp | null = null
    addSourceBuffer(mime = '') {
        FakeSource.asked.push(mime)
        if (FakeSource.refuses?.test(mime)) throw new DOMException('no', 'NotSupportedError')
        return (this.sb = new FakeSourceBuffer())
    }
    endOfStream() {
        this.readyState = 'ended'
    }
}

/** A `<video>` that plays in real time while the buffer holds its playhead. */
class FakeVideo extends EventTarget {
    src = ''
    paused = false
    seeking = false
    disableRemotePlayback = false
    at = 0
    /** Holds the data and plays none of it, as a browser stuck after a seek does. */
    jammed = false
    /** Says `seeking` only once it holds data for the second, as WebKit does on a source it has just been given. */
    saysLate = false
    /** Every second the element was asked for. */
    asked: number[] = []
    private unsaid = false
    timer = setInterval(() => {
        if (!this.has()) return
        if (this.unsaid) {
            this.unsaid = false
            this.dispatchEvent(new Event('seeking'))
            return
        }
        if (this.seeking) this.seeking = false
        if (this.paused || this.jammed) return
        this.at += 0.02
        this.dispatchEvent(new Event('timeupdate'))
    }, 20)
    has() {
        return source.sb?.ranges.some(([a, b]) => this.at >= a && this.at < b - 0.05) ?? false
    }
    get readyState() {
        return this.has() ? 4 : 1
    }
    get currentTime() {
        return this.at
    }
    set currentTime(v: number) {
        this.at = v
        this.asked.push(v)
        this.seeking = true
        if (this.saysLate) this.unsaid = true
        else this.dispatchEvent(new Event('seeking'))
    }
    removeAttribute() {}
    load() {}
    async play() {}
}

Object.assign(globalThis, {
    window: { ManagedMediaSource: FakeSource },
    ManagedMediaSource: FakeSource,
    // No SourceBuffer: an iPhone has ManagedSourceBuffer alone, and naming the other one threw there.
    matchMedia: () => ({ matches: true }),
})
URL.createObjectURL = () => 'blob:x'
URL.revokeObjectURL = () => {}
let stream: WritableStream
const Writable = globalThis.WritableStream
globalThis.WritableStream = class extends Writable {
    constructor(sink?: UnderlyingSink, strategy?: QueuingStrategy) {
        super(sink, strategy)
        stream = this
    }
} as typeof WritableStream
const { FeedEngine, RemuxEngine, playableSound, aacOnly } = await import('./engines.ts')

/**
 * Key frames every 10 s, a second of video per append; a run that is stopped takes `windDown` ms,
 * as a Telegram read in flight does. `hole` is a stretch the file itself has nothing for.
 */
function feed(windDown: number, hole?: Range) {
    const video = new FakeVideo()
    const runs: number[] = []
    class Engine extends FeedEngine {
        readonly name = 'remux'
        detail = ''
        protected stuckMs = 1500
        go() {
            this.begin(0)
        }
        /** Another sound track, as `setAudio` asks for it. */
        swap() {
            this.again()
        }
        protected async stop() {
            await sleep(windDown)
        }
        protected async produce(gen: number, t: number) {
            runs.push(t)
            const key = Math.floor(t / 10) * 10
            this.sink(gen, () => ({ getMimeType: async () => 'video/mp4' }) as never, () => key, 'H.264')
            const writer = (stream as WritableStream<{ type: 'write'; position: number; data: Uint8Array }>).getWriter()
            for (let s = 0, position = 1; key + s < 600 && gen === this.gen; s++) {
                await sleep(2)
                if (hole && key + s >= hole[0] && key + s < hole[1]) continue
                await writer.write({ type: 'write', position, data: new Uint8Array([s % 256, s >> 8, 0, 0]) })
                position += 4
            }
        }
    }
    const engine = new Engine(video as unknown as HTMLVideoElement, 600, { onError: (e) => assert.fail(String(e)) })
    engine.go()
    return {
        video,
        runs,
        engine,
        end() {
            engine.destroy()
            clearInterval(video.timer)
        },
    }
}

/** Waits until the video is past `t`, `ms` at most. */
async function reaches(video: FakeVideo, t: number, ms: number): Promise<boolean> {
    for (const until = Date.now() + ms; Date.now() < until; await sleep(50)) if (video.at > t) return true
    return false
}

test('a skip past the buffer, then back into it while the old run winds down, plays on', async () => {
    const f = feed(400)
    assert.ok(await reaches(f.video, 0.2, 3000))
    f.video.currentTime = 45
    await sleep(150)
    f.video.currentTime = 25
    assert.ok(await reaches(f.video, 26, 6000), 'the video never plays on')
    f.end()
})

test('a piece of the buffer the browser drops ahead is read again, and the feed keeps its limit', async () => {
    const f = feed(5)
    assert.ok(await reaches(f.video, 0.5, 3000))
    source.sb!.drop(2, 9)
    source.sb!.dispatchEvent(new Event('bufferedchange'))
    assert.ok(await reaches(f.video, 10, 16_000), 'the video never plays on')
    assert.equal(f.runs.length, 2)
    const end = source.sb!.ranges.at(-1)![1]
    assert.ok(end < f.video.at + 32, `read ${end - f.video.at} s ahead`)
    f.end()
})

test('a gap in the file itself is stepped over, once', async () => {
    const f = feed(5, [3, 6])
    assert.ok(await reaches(f.video, 7, 12_000), 'the video never plays on')
    assert.equal(f.runs.length, 2)
    f.end()
})

test('a paused video with no data is left alone, and nothing runs after destroy', async () => {
    const f = feed(5)
    assert.ok(await reaches(f.video, 0.3, 3000))
    f.video.paused = true
    source.sb!.drop(0, 9)
    await sleep(2500)
    assert.equal(f.runs.length, 1)
    f.video.paused = false
    f.end()
    await sleep(2500)
    assert.equal(f.runs.length, 1)
})

test('a playhead that stands still with data in hand is filled again, twice at most', async () => {
    const f = feed(5)
    assert.ok(await reaches(f.video, 0.3, 3000))
    f.video.jammed = true
    await sleep(8000)
    assert.equal(f.runs.length, 3)
    f.video.jammed = false
    assert.ok(await reaches(f.video, f.video.at + 2, 4000), 'the video never plays on')
    f.end()
})

test('a run waiting for room when a seek comes puts nothing in afterwards', async () => {
    const f = feed(5)
    assert.ok(await reaches(f.video, 0.3, 3000))
    f.video.paused = true
    source.sb!.drop(29, 600)
    source.sb!.full = true
    f.video.paused = false
    await sleep(300)
    f.video.currentTime = 200
    await sleep(2100)
    source.sb!.full = false
    await sleep(2500)
    assert.deepEqual(
        source.sb!.ranges.filter(([start]) => start < 199),
        [],
    )
    f.end()
})

// Safari keeps playing sound it has already queued after the buffer under it is replaced: the element
// is asked for its own second again, which empties that queue (player/engines.ts).
test('another sound track is asked for at the same second once it is in the buffer', async () => {
    const f = feed(5)
    assert.ok(await reaches(f.video, 0.5, 3000))
    const seeks: number[] = []
    f.video.addEventListener('seeking', () => seeks.push(f.video.at))
    const at = f.video.at
    f.engine.swap()
    assert.ok(await reaches(f.video, at + 0.5, 3000), 'the video never plays on')
    assert.equal(seeks.length, 1, 'the queued sound is never let go')
    assert.ok(Math.abs(seeks[0] - at) < 0.1, `the picture jumped from ${at} to ${seeks[0]}`)
    // The seek it asked for itself is not taken for the viewer's: nothing is read again.
    await sleep(600)
    assert.equal(f.runs.length, 2)
    f.end()
})

// No `changeType` (WebKit on Linux, old TVs): the other track goes into a fresh Media Source, which holds nothing old.
test('a fresh Media Source for another sound track is read once and asked for its second once', async () => {
    const proto = FakeSourceBuffer.prototype as { changeType?: () => void }
    const { changeType } = proto
    delete proto.changeType
    const f = feed(5)
    try {
        assert.ok(await reaches(f.video, 0.5, 3000))
        f.video.saysLate = true
        const at = f.video.at
        f.engine.swap()
        assert.ok(await reaches(f.video, at + 0.5, 3000), 'the video never plays on')
        await sleep(600)
        assert.equal(f.video.asked.length, 1)
        assert.equal(f.runs.length, 2)
    } finally {
        proto.changeType = changeType
        f.end()
    }
})

// A page open for a while, a video that opens within a second: the clock for "stands still" starts with the video.
test('the first data in the buffer is not taken for a playhead long stuck', async () => {
    await sleep(1600)
    const f = feed(5)
    f.video.jammed = true
    await sleep(200)
    source.sb!.dispatchEvent(new Event('bufferedchange'))
    await sleep(200)
    assert.equal(f.runs.length, 1)
    f.end()
})

test('of two sound picks in a row the second wins, whichever is answered first', async () => {
    const track = (ms: number) => ({ codec: null, getCodecParameterString: async () => (await sleep(ms), 'mp4a.40.2') })
    const [first, slow, quick] = [track(0), track(80), track(5)]
    let restarts = 0
    const engine = Object.assign(Object.create(RemuxEngine.prototype), { audio: first, picks: 0, destroyed: false, again: () => restarts++ })
    await Promise.all([engine.setAudio(slow), engine.setAudio(quick)])
    assert.equal(engine.audio, quick)
    // Back to the playing track while another is still being asked about: it stays.
    const late = track(40)
    await Promise.all([engine.setAudio(late), engine.setAudio(quick)])
    assert.equal(engine.audio, quick)
    assert.equal(restarts, 1)
})

const P5 = { record: { codec: 'dvh1.05.06', profile: 5, level: 6, compatibility: 0, enhancement: false, raw: new Uint8Array(24), box: 'dvcC' as const, entry: null, at: null }, names: ['dvh1.05.06'] }

/** A repack with a Dolby Vision plan; `picture` is what the element shows for it. */
function dolbyFeed(picture: boolean, refuses: RegExp | null = null, planned = true) {
    FakeSource.asked = []
    FakeSource.refuses = refuses
    const video = new FakeVideo() as FakeVideo & { videoWidth: number; playbackRate: number; buffered: unknown }
    video.videoWidth = picture ? 1920 : 0
    Object.assign(video, { play: async () => {} })
    const runs: number[] = []
    const said: string[] = []
    class Engine extends FeedEngine {
        readonly name = 'remux'
        get detail() {
            return this.dolbyLine
        }
        go() {
            if (planned) this.dolbyPlan = P5
            this.begin(0)
        }
        late() {
            this.lateDolby(P5)
        }
        protected async stop() {}
        protected async produce(gen: number, t: number) {
            runs.push(t)
            this.sink(gen, () => ({ getMimeType: async () => 'video/mp4; codecs="hvc1.2.4.L153"' }) as never, () => Math.floor(t), 'HEVC')
            const writer = (stream as WritableStream<{ type: 'write'; position: number; data: Uint8Array }>).getWriter()
            for (let s = 0, position = 1; s < 600 && gen === this.gen; s++) {
                await sleep(2)
                await writer.write({ type: 'write', position, data: new Uint8Array([s % 256, s >> 8, 0, 0]) })
                position += 4
            }
        }
    }
    const engine = new Engine(video as unknown as HTMLVideoElement, 600, { onDetail: (d) => said.push(d), onError: (e) => assert.fail(String(e)) })
    engine.go()
    return {
        video,
        runs,
        engine,
        said,
        end() {
            engine.destroy()
            clearInterval(video.timer)
            FakeSource.refuses = null
        },
    }
}

test('a dvh1 name that gives no picture falls back once, at the same second', async () => {
    const f = dolbyFeed(false)
    assert.ok(await reaches(f.video, 3, 8000))
    for (const until = Date.now() + 8000; f.runs.length < 2 && Date.now() < until; ) await sleep(50)
    await sleep(1500)
    assert.equal(f.runs.length, 2, 'reopened once')
    assert.ok(f.runs[1] >= 3, `reopened at ${f.runs[1]}`)
    assert.deepEqual(FakeSource.asked.map((m) => /dvh1/.test(m)), [true, false])
    assert.equal(f.engine.dolby, false)
    assert.match(f.said.at(-1)!, /left out/)
    f.end()
})

test('a refused dvh1 name plays as plain HEVC, with no reopen', async () => {
    const f = dolbyFeed(true, /dvh1/)
    assert.ok(await reaches(f.video, 1, 5000))
    assert.equal(f.runs.length, 1)
    assert.match(FakeSource.asked.at(-1)!, /hvc1/)
    assert.match(f.said.at(-1)!, /name refused/)
    f.end()
})

test('a dvh1 name that shows a picture is kept', async () => {
    const f = dolbyFeed(true)
    assert.ok(await reaches(f.video, 5, 10_000))
    assert.equal(f.engine.dolby, true)
    assert.equal(f.runs.length, 1)
    f.end()
})

test('the dvh1 name is swapped in any read that touches it, in a copy', async () => {
    const { renamed } = await import('./engines.ts')
    const file = new TextEncoder().encode('....dvh1....')
    for (let from = 0; from < file.length; from++)
        for (let to = from + 1; to <= file.length; to++)
            assert.equal(new TextDecoder().decode(renamed(file.subarray(from, to), from, { at: 4, name: 'hvc1' })), '....hvc1....'.slice(from, to))
    assert.equal(new TextDecoder().decode(file), '....dvh1....')
})

test('a record that comes late starts the plain repack again with it, once', async () => {
    const f = dolbyFeed(true, null, false)
    assert.ok(await reaches(f.video, 1, 5000))
    f.engine.late()
    assert.ok(await reaches(f.video, f.video.at + 1, 5000), 'the video never plays on')
    f.engine.late()
    await sleep(500)
    assert.equal(f.runs.length, 2)
    assert.ok(f.runs[1] >= 1, `reopened at ${f.runs[1]}`)
    assert.deepEqual(FakeSource.asked.map((m) => /dvh1/.test(m)), [false, true])
    assert.equal(f.said.at(-1), 'Dolby Vision 5.0 as dvh1.05.06')
    f.end()
})

test('a record that comes after half a minute of watching restarts nothing', async () => {
    const f = dolbyFeed(true, null, false)
    assert.ok(await reaches(f.video, 0.5, 5000))
    Object.assign(f.video, { played: { length: 1, start: () => 0, end: () => 31 } })
    f.engine.late()
    await sleep(300)
    assert.equal(f.runs.length, 1)
    assert.equal(f.said.at(-1), 'Dolby Vision 5.0 left out (record came late)')
    f.end()
})

/** A repack whose sound is E-AC-3, converted to AAC when the engine gives up copying it. */
function soundFeed(refuses: RegExp) {
    FakeSource.asked = []
    FakeSource.refuses = refuses
    aacOnly.clear()
    const video = new FakeVideo()
    const errors: unknown[] = []
    let dropped = 0
    class Engine extends FeedEngine {
        readonly name = 'remux'
        get detail() {
            return this.dolbyLine
        }
        go() {
            this.dolbyPlan = P5
            this.begin(0)
        }
        protected async stop() {}
        protected async canConvertCopied() {
            return true
        }
        protected async dropCopiedSound() {
            const done = await super.dropCopiedSound()
            if (done) dropped++
            return done
        }
        protected async produce(gen: number) {
            const aac = this.goesAsAac('eac3')
            this.copied = aac ? null : 'eac3'
            const sound = aac ? 'mp4a.40.2' : 'ec-3'
            this.sink(gen, () => ({ getMimeType: async () => `video/mp4; codecs="hvc1.2.4.L153, ${sound}"` }) as never, () => 0, 'HEVC')
            const writer = (stream as WritableStream<{ type: 'write'; position: number; data: Uint8Array }>).getWriter()
            for (let s = 0, position = 1; s < 600 && gen === this.gen; s++) {
                await sleep(2)
                await writer.write({ type: 'write', position, data: new Uint8Array([s % 256, s >> 8, 0, 0]) })
                position += 4
            }
        }
    }
    const engine = new Engine(video as unknown as HTMLVideoElement, 600, { onError: (e) => errors.push(e) })
    engine.go()
    return {
        engine,
        video,
        errors,
        drops: () => dropped,
        end() {
            engine.destroy()
            clearInterval(video.timer)
            FakeSource.refuses = null
        },
    }
}

test('a Source Buffer that refuses the picture beside E-AC-3 gets it with AAC, Dolby Vision first again, and the page remembers', async () => {
    const f = soundFeed(/ec-3/)
    assert.ok(await reaches(f.video, 1, 5000), 'the video never plays')
    assert.match(FakeSource.asked.at(-1)!, /dvh1.*mp4a/)
    assert.equal(f.engine.dolby, true)
    assert.equal(f.errors.length, 0)
    assert.deepEqual([...aacOnly], ['eac3'])
    f.end()
    aacOnly.clear()
})

test('a picture refused with either sound says so after one more try, and the page remembers nothing', async () => {
    const f = soundFeed(/hvc1|dvh1/)
    await sleep(1000)
    assert.equal(f.errors.length, 1)
    assert.equal(f.drops(), 1)
    assert.ok(FakeSource.asked.some((m) => /mp4a/.test(m)), 'tried with AAC')
    assert.deepEqual([...aacOnly], [])
    f.end()
})

// TrueHD, which many disc copies in Matroska carry: nothing here decodes it, so the picture plays alone.
test('TrueHD is not a playable sound, and the track beside it that plays is picked', async () => {
    const truehd = { codec: 'truehd', internalCodecId: 'A_TRUEHD', getCodecParameterString: async () => null, canDecode: async () => false, numberOfChannels: 8 }
    const aac = { codec: 'aac', internalCodecId: 'A_AAC', getCodecParameterString: async () => 'mp4a.40.2', numberOfChannels: 2 }
    assert.equal(await playableSound([truehd as never]), null)
    assert.equal(await playableSound([truehd as never, aac as never]), aac)
})
