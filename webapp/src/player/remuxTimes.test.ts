// The times the remux engine writes into its MP4: a Matroska file keeps whole milliseconds, so AAC and
// Opus frames arrive a varying step apart, and mediabunny 1.66.4 to 1.66.6 wrote every later sound frame
// with the longest step, which ran the sound ahead of the picture on an iPhone.
// `node --test "src/player/*.test.ts"` (pnpm test:player).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
    ALL_FORMATS,
    BufferSource,
    BufferTarget,
    EncodedAudioPacketSource,
    EncodedPacket,
    EncodedVideoPacketSource,
    Input,
    MkvOutputFormat,
    Output,
} from 'mediabunny'
import type { Probe } from './engines.ts'

const SECONDS = 30
/** Far above one Matroska tick and one frame, far below what the stretched times reach in 30 s. */
const TOLERANCE = 0.05

/** What the engine put into its Source Buffer, and a promise for the end of the run. */
let written: Uint8Array[] = []
let finish: () => void

class FakeSourceBuffer extends EventTarget {
    updating = false
    mode = ''
    timestampOffset = 0
    buffered = { length: 0, start: () => 0, end: () => 0 }
    appendBuffer(data: Uint8Array) {
        written.push(data.slice())
    }
    remove() {}
    abort() {}
}

class FakeSource extends EventTarget {
    static isTypeSupported = () => true
    readyState = 'closed'
    duration = 0
    streaming = true
    constructor() {
        super()
        setTimeout(() => {
            this.readyState = 'open'
            this.dispatchEvent(new Event('sourceopen'))
        }, 1)
    }
    addSourceBuffer() {
        return new FakeSourceBuffer()
    }
    endOfStream() {
        this.readyState = 'ended'
        finish()
    }
}

class FakeVideo extends EventTarget {
    src = ''
    paused = true
    seeking = false
    disableRemotePlayback = false
    currentTime = 0
    readyState = 0
    removeAttribute() {}
    load() {}
}

Object.assign(globalThis, {
    window: { ManagedMediaSource: FakeSource },
    ManagedMediaSource: FakeSource,
    matchMedia: () => ({ matches: true }),
})
URL.createObjectURL = () => 'blob:x'
URL.revokeObjectURL = () => {}
const { RemuxEngine } = await import('./engines.ts')

interface Sound {
    codec: 'aac' | 'opus'
    sampleRate: number
    config: AudioDecoderConfig
    packet: Uint8Array
    /** The time of frame `i` in the file, in whole milliseconds as Matroska keeps it. */
    at: (i: number) => number
}

const aac = (sampleRate: number, description: number[]): Sound => ({
    codec: 'aac',
    sampleRate,
    config: { codec: 'mp4a.40.2', numberOfChannels: 2, sampleRate, description: new Uint8Array(description) },
    packet: new Uint8Array(40),
    at: (i) => Math.round((i * 1024 * 1000) / sampleRate),
})

const opus: Sound = {
    codec: 'opus',
    sampleRate: 48000,
    // OpusHead: version 1, stereo, no pre-skip, 48 kHz, no gain.
    config: { codec: 'opus', numberOfChannels: 2, sampleRate: 48000, description: new Uint8Array([79, 112, 117, 115, 72, 101, 97, 100, 1, 2, 0, 0, 128, 187, 0, 0, 0, 0, 0]) },
    // A 20 ms stereo frame by its first byte.
    packet: new Uint8Array([0xfc, 0, 0, 0]),
    // One 21 ms step at the start, 20 ms after it.
    at: (i) => (i ? i * 20 + 1 : 0),
}

/** A Matroska file made here: a key picture every second (no real picture data) and the sound. */
async function matroska(sound: Sound) {
    const target = new BufferTarget()
    const output = new Output({ format: new MkvOutputFormat(), target })
    const video = new EncodedVideoPacketSource('avc')
    const audio = new EncodedAudioPacketSource(sound.codec)
    output.addVideoTrack(video)
    output.addAudioTrack(audio)
    await output.start()
    const avcC = new Uint8Array([1, 0x42, 0xc0, 0x1e, 0xff, 0xe1, 0, 10, 0x67, 0x42, 0xc0, 0x1e, 0xd9, 0x00, 0xa0, 0x47, 0xfe, 0xc8, 1, 0, 4, 0x68, 0xce, 0x3c, 0x80])
    const videoMeta = { decoderConfig: { codec: 'avc1.42c01e', codedWidth: 320, codedHeight: 240, description: avcC } }
    let next = 0
    let end = 0
    for (let s = 0; s < SECONDS; s++) {
        await video.add(new EncodedPacket(new Uint8Array([0, 0, 0, 2, 0x65, 0x88]), 'key', s, 1), videoMeta)
        for (; sound.at(next) < (s + 1) * 1000; next++) {
            end = sound.at(next + 1) / 1000
            await audio.add(new EncodedPacket(sound.packet, 'key', sound.at(next) / 1000, end - sound.at(next) / 1000), { decoderConfig: sound.config })
        }
    }
    await output.finalize()
    return { bytes: target.buffer!, end }
}

/** Runs the remux engine over the whole file and returns the MP4 it appended. */
async function remux(bytes: ArrayBuffer, silent = false): Promise<Uint8Array> {
    const input = new Input({ source: new BufferSource(bytes), formats: ALL_FORMATS })
    const video = await input.getPrimaryVideoTrack()
    const audios = await input.getAudioTracks()
    const p = { input, video, audios, duration: SECONDS, base: 0, videoCodec: 'H.264', transcode: false, hevcAs: null, hevcTrusted: false, tryNames: [], facts: { videoParams: null }, container: 'Matroska' } as unknown as Probe
    written = []
    let engine: InstanceType<typeof RemuxEngine> | undefined
    let limit: ReturnType<typeof setTimeout> | undefined
    try {
        await new Promise<void>((resolve, reject) => {
            finish = resolve
            limit = setTimeout(() => reject(new Error('the run did not end')), 10_000)
            engine = new RemuxEngine(new FakeVideo() as unknown as HTMLVideoElement, p, silent ? null : audios[0], 0, { onError: (e) => reject(e) })
        })
    } finally {
        clearTimeout(limit)
        engine?.destroy()
    }
    const all = new Uint8Array(written.reduce((n, w) => n + w.length, 0))
    written.reduce((at, w) => (all.set(w, at), at + w.length), 0)
    return all
}

/** The boxes directly inside `data`. */
function boxes(data: Uint8Array): { type: string; body: Uint8Array }[] {
    const v = new DataView(data.buffer, data.byteOffset, data.byteLength)
    const out = []
    for (let at = 0; at + 8 <= data.length; ) {
        const size = v.getUint32(at)
        if (size < 8) break
        out.push({ type: String.fromCharCode(...data.subarray(at + 4, at + 8)), body: data.subarray(at + 8, at + size) })
        at += size
    }
    return out
}

const all = (data: Uint8Array, type: string) => boxes(data).filter((b) => b.type === type).map((b) => b.body)
const one = (data: Uint8Array, type: string) => all(data, type)[0]
const view = (data: Uint8Array) => new DataView(data.buffer, data.byteOffset, data.byteLength)

/**
 * The sound track's fragments: each one's decode time (tfdt), the time its first frame is shown at,
 * and the sum of its frames' durations, in seconds.
 */
function soundFragments(mp4: Uint8Array) {
    const trak = all(one(mp4, 'moov'), 'trak').find((t) => String.fromCharCode(...one(one(t, 'mdia'), 'hdlr').subarray(8, 12)) === 'soun')!
    const tkhd = one(trak, 'tkhd')
    const id = view(tkhd).getUint32(tkhd[0] === 1 ? 20 : 12)
    const mdhd = one(one(trak, 'mdia'), 'mdhd')
    const scale = view(mdhd).getUint32(mdhd[0] === 1 ? 20 : 12)
    const out: { decode: number; shown: number; length: number }[] = []
    for (const traf of all(mp4, 'moof').flatMap((m) => all(m, 'traf'))) {
        const tfhd = view(one(traf, 'tfhd'))
        if (tfhd.getUint32(4) !== id) continue
        const tfhdFlags = tfhd.getUint32(0) & 0xffffff
        let p = 8 + (tfhdFlags & 0x01 ? 8 : 0) + (tfhdFlags & 0x02 ? 4 : 0)
        const usual = tfhdFlags & 0x08 ? tfhd.getUint32(p) : 0
        const tfdt = view(one(traf, 'tfdt'))
        const decode = tfdt.getUint8(0) === 1 ? Number(tfdt.getBigUint64(4)) : tfdt.getUint32(4)
        let length = 0
        let offset: number | null = null
        for (const body of all(traf, 'trun')) {
            const trun = view(body)
            const flags = trun.getUint32(0) & 0xffffff
            p = 8 + (flags & 0x01 ? 4 : 0) + (flags & 0x04 ? 4 : 0)
            for (let i = trun.getUint32(4); i > 0; i--) {
                length += flags & 0x100 ? trun.getUint32(p) : usual
                p += (flags & 0x100 ? 4 : 0) + (flags & 0x200 ? 4 : 0) + (flags & 0x400 ? 4 : 0)
                offset ??= flags & 0x800 ? trun.getInt32(p) : 0
                p += flags & 0x800 ? 4 : 0
            }
        }
        out.push({ decode: decode / scale, shown: (decode + (offset ?? 0)) / scale, length: length / scale })
    }
    return out
}

for (const [name, sound] of [
    ['AAC 48 kHz', aac(48000, [0x11, 0x90])],
    ['AAC 44.1 kHz', aac(44100, [0x12, 0x10])],
    ['Opus', opus],
] as const) {
    test(`${name} from Matroska keeps its own time in the remuxed MP4`, async () => {
        const file = await matroska(sound)
        const fragments = soundFragments(await remux(file.bytes))
        assert.ok(fragments.length > 10, `${fragments.length} fragments`)
        for (const f of fragments) assert.ok(Math.abs(f.decode - f.shown) < TOLERANCE, `decode time ${f.decode} s for sound at ${f.shown} s`)
        const total = fragments.reduce((n, f) => n + f.length, 0)
        assert.ok(Math.abs(total - file.end) < TOLERANCE, `${total} s of frame durations for ${file.end} s of sound`)
    })
}

// No sound this browser can play (TrueHD alone, say): the engine is given no track.
test('a file whose sound cannot be played is repacked without it, not refused', async () => {
    const out = await remux((await matroska(opus)).bytes, true)
    assert.equal(all(one(out, 'moov'), 'trak').length, 1)
})
