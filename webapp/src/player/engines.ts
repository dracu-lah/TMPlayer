import {
    ALL_FORMATS,
    canEncodeAudio,
    Conversion,
    CustomSource,
    EncodedPacketSink,
    AdtsInputFormat,
    Input,
    Mp3InputFormat,
    Mp4InputFormat,
    MpegTsInputFormat,
    Mp4OutputFormat,
    Output,
    QUALITY_HIGH,
    QuickTimeInputFormat,
    StreamTarget,
    UnsupportedInputFormatError,
    WebMInputFormat,
    type InputAudioTrack,
    type InputVideoTrack,
    type StreamTargetChunk,
} from 'mediabunny'
import type { MediaFile } from '../stream/reader'
import type { HevcTranscoder, Transcoded } from './hevc'
import { dolbyPart, dolbyWords, type DolbyVision, type RecordState } from './dolbyvision.ts'
import { addDolby, colrUnknown, dolbyNames, fixColr, RECORD_WAIT_MS, saysHlg } from './dolbybox.ts'
import { dolbyMemory, rememberDolby, watchPicture, type Watch } from './dolbywatch.ts'
import { hevcAccepted, pictureNames, tvDecodesHevc, withHevc } from './hevcnames.ts'
import { tvServiceUp } from '../stream/tvservice.ts'
import { TV_BROWSER, tvNativeAllowed, tvPlaysNatively } from './tvnative.ts'
import { mpegAudioLayer, soundDecoderFor } from './libavframes.ts'
import type { FormatFacts } from './formatline'

export interface Probe {
    input: Input
    container: string
    video: InputVideoTrack | null
    audios: InputAudioTrack[]
    /** Length in the player's seconds (from `base`). */
    duration: number
    /**
     * The file's first timestamp, which the player counts as 0. An MPEG-TS file starts where its
     * broadcast clock stood (often 1.4 s or hours in); MP4 and MKV start at 0.
     */
    base: number
    mime: string
    /** The browser plays the file as it is, through the Service Worker. */
    native: boolean
    /** The picture can be remuxed to MP4 and decoded by this browser. */
    remuxable: boolean
    /** The picture codec in plain words, for messages. */
    videoCodec: string
    /** HEVC this browser cannot decode, turned into H.264 by hevc.js on the way (player/hevc.ts). */
    transcode: boolean
    /** The HEVC or AV1 name the Media Source took (its own or a stand-in, player/hevcnames.ts); null for other codecs. */
    hevcAs: string | null
    /** The names the Source Buffer is asked for, in turn, when `hevcTrusted` (the TV's refusal is only known by trying). */
    tryNames: string[]
    /** No name was taken, but this is a TV that decodes HEVC, AV1 and VP9: the Source Buffer is tried without asking. */
    hevcTrusted: boolean
    /** The file's Dolby Vision record and the names to try for it in the Media Source; null when it is left out. */
    dolby: { record: DolbyVision; names: string[] } | null
    /** What the file's header says of its picture and sound, for the error card's one plain line (formatline.ts). */
    facts: FormatFacts
    /** The file's Dolby Vision record, or null. */
    dv: DolbyVision | null
    dvState: RecordState
    /** The plan for a record that had not arrived when the file was opened; null otherwise. */
    dvLate: Promise<Probe['dolby']> | null
}

/** Where a repack refused the picture: the type asked about, the Source Buffer, or the repack itself. */
export type RefusedAt = 'type' | 'buffer' | 'repack'

/** Why a file cannot play here: the page says "needs the app" with the reason. */
export type Why =
    | { kind: 'format'; format: string }
    /** `sound` is the sound codec named beside the picture when it was refused. */
    | { kind: 'picture'; codec: string; at?: RefusedAt; sound?: string }
    | { kind: 'no-picture' }
    | { kind: 'no-mse' }
    /** Decoded in software here, the picture would not keep up on this device. */
    | { kind: 'too-heavy'; codec: string }

export class Unplayable extends Error {
    readonly why: Why
    constructor(why: Why) {
        super(`unplayable: ${JSON.stringify(why)}`)
        this.why = why
    }
}

const debug = typeof location !== 'undefined' && (location.hostname === 'localhost' || location.hostname === '127.0.0.1')
const mark = (label: string, since: number) => debug && console.debug('[remux]', label, Math.round(performance.now() - since), 'ms')

/** A record that comes after this many seconds were watched no longer restarts the video. */
const LATE_DOLBY_MAX_S = 30

/** The sound codec of a Source Buffer type, or undefined. */
const soundIn = (mime: string) => /codecs="[^",]*,\s*([^",]+)/.exec(mime)?.[1]

/** How long a seek waits for the one before it to wind down, how long a drag coalesces, and how long a seek may stall. */
const PREVIOUS_RUN_WAIT_MS = 1500
const SEEK_SETTLE_MS = 120
const STALL_MS = 12_000
/** How often a fed video is checked for a playhead with no data, and how long it must stay so before the feed acts. */
const HEALTH_MS = 1000
const LOST_MS = 900
/** How long a playhead that wants to move may stand still before the feed is filled again from there, and how often for one place. */
const STUCK_MS = 10_000
const MAX_REFILLS = 2

/**
 * Leading-edge + trailing-edge throttle for player seeks: fires the first seek immediately at
 * 0 ms, coalesces rapid scrub updates within `windowMs`, and always commits the final target.
 */
export class SeekThrottle {
    private readonly onSeek: (target: number) => void
    private readonly windowMs: number
    private readonly clock: () => number
    private readonly scheduleTimer: (fn: () => void, ms: number) => ReturnType<typeof setTimeout>
    private readonly cancelTimer: (id: ReturnType<typeof setTimeout> | undefined) => void
    private lastFiredAt = -Infinity
    private pending: number | null = null
    private timer: ReturnType<typeof setTimeout> | undefined
    private gen = 0

    constructor(
        onSeek: (target: number) => void,
        windowMs = SEEK_SETTLE_MS,
        clock: () => number = () => Date.now(),
        scheduleTimer: (fn: () => void, ms: number) => ReturnType<typeof setTimeout> = (fn, ms) => setTimeout(fn, ms),
        cancelTimer: (id: ReturnType<typeof setTimeout> | undefined) => void = (id) => clearTimeout(id),
    ) {
        this.onSeek = onSeek
        this.windowMs = windowMs
        this.clock = clock
        this.scheduleTimer = scheduleTimer
        this.cancelTimer = cancelTimer
    }

    schedule(target: number) {
        const now = this.clock()
        const elapsed = now - this.lastFiredAt
        if (this.timer === undefined && elapsed >= this.windowMs) {
            const gen = this.gen
            this.lastFiredAt = now
            this.pending = null
            this.onSeek(target)
            if (this.gen === gen) this.arm(this.windowMs)
            return
        }
        this.pending = target
        if (this.timer === undefined) {
            this.arm(Math.max(0, this.windowMs - elapsed))
        }
    }

    cancel() {
        this.gen++
        this.cancelTimer(this.timer)
        this.timer = undefined
        this.pending = null
    }

    private arm(delayMs: number) {
        const gen = this.gen
        this.timer = this.scheduleTimer(() => {
            this.timer = undefined
            if (this.gen !== gen || this.pending === null) return
            const next = this.pending
            this.pending = null
            this.lastFiredAt = this.clock()
            this.onSeek(next)
            if (this.gen === gen) this.arm(this.windowMs)
        }, delayMs)
    }
}

const MS: typeof MediaSource | undefined = typeof window !== 'undefined' ? (window.ManagedMediaSource ?? window.MediaSource) : undefined
const phone = typeof matchMedia === 'function' && matchMedia('(pointer: coarse)').matches

const CODEC_NAMES: Record<string, string> = {
    avc: 'H.264',
    hevc: 'HEVC (H.265)',
    av1: 'AV1',
    vp9: 'VP9',
    vp8: 'VP8',
    prores: 'ProRes',
    aac: 'AAC',
    opus: 'Opus',
    mp3: 'MP3',
    vorbis: 'Vorbis',
    flac: 'FLAC',
    ac3: 'Dolby Digital (AC-3)',
    eac3: 'Dolby Digital Plus (E-AC-3)',
    dts: 'DTS',
}

/** Matroska's codec ids for what mediabunny does not read, so a message can name it. */
const MATROSKA_NAMES: Record<string, string> = {
    A_TRUEHD: 'Dolby TrueHD',
    A_MLP: 'MLP',
    A_ALAC: 'ALAC',
    A_REAL: 'RealAudio',
    'V_MPEG4/ISO/ASP': 'MPEG-4 Part 2 (DivX, Xvid)',
    'V_MPEG4/ISO/SP': 'MPEG-4 Part 2',
    'V_MPEG4/MS/V3': 'MS MPEG-4',
    V_MPEG2: 'MPEG-2',
    V_MPEG1: 'MPEG-1',
    V_THEORA: 'Theora',
    V_REAL: 'RealVideo',
    'V_MS/VFW/FOURCC': 'Video for Windows',
}

/** A track's codec in plain words, also when mediabunny does not know it. */
export function codecName(track: { codec: string | null; internalCodecId: unknown } | null): string {
    if (!track) return 'unknown'
    if (track.codec) return CODEC_NAMES[track.codec] ?? track.codec
    const id = track.internalCodecId
    if (typeof id === 'string') {
        for (const [prefix, name] of Object.entries(MATROSKA_NAMES)) if (id.startsWith(prefix)) return name
        return id.replace(/^[AV]_/, '')
    }
    return 'unknown'
}

/** Names the containers mediabunny does not open, from their first bytes. */
async function sniff(file: MediaFile): Promise<string> {
    const h = await file.read(0, 12).catch(() => new Uint8Array(0))
    const text = (from: number, to: number) => String.fromCharCode(...h.subarray(from, to))
    if (text(0, 4) === 'RIFF' && text(8, 11) === 'AVI') return 'AVI'
    if (h[0] === 0x30 && h[1] === 0x26 && h[2] === 0xb2 && h[3] === 0x75) return 'WMV'
    if (text(0, 3) === 'FLV') return 'FLV'
    if (text(0, 4) === '.RMF') return 'RealMedia'
    if (h[0] === 0 && h[1] === 0 && h[2] === 1 && h[3] === 0xba) return 'MPEG-PS (VOB)'
    return 'unknown'
}

/** Reads the file's header (not its name) to learn the container and codecs. */
export async function probe(file: MediaFile, durationHint: number, dolbyRecord: Promise<DolbyVision | null> = Promise.resolve(null)): Promise<Probe> {
    let timer: ReturnType<typeof setTimeout> | undefined
    const record = dolbyRecord.catch(() => null)
    const first3s = await Promise.race([record, new Promise<'late'>((resolve) => (timer = setTimeout(() => resolve('late'), RECORD_WAIT_MS)))])
    clearTimeout(timer)
    const dv = first3s === 'late' ? null : first3s
    const dvState: RecordState = first3s === 'late' ? 'late' : dv ? 'found' : 'none'
    // mediabunny gives a `dvh1` or `dvhe` entry no codec: it reads the file as the HEVC it is. The file itself is untouched.
    const swap = dv?.at != null && (dv.entry === 'dvh1' || dv.entry === 'dvhe') ? { at: dv.at, name: dv.entry === 'dvh1' ? 'hvc1' : 'hev1' } : null
    const input = new Input({
        formats: ALL_FORMATS,
        source: new CustomSource({
            getSize: () => file.size,
            read: (start, end) => (swap ? file.read(start, end).then((b) => renamed(b, start, swap)) : file.read(start, end)),
            maxCacheSize: 4 * 1024 * 1024,
            // TgFile does the network read-ahead and keeps the chunks; this only joins small reads
            // (an MPEG-TS file is read 188 bytes at a time, 50,000 calls a seek without it).
            prefetchProfile: 'fileSystem',
            // A read dropped by a seek or a close, with nothing waiting on it.
            handleUnhandledError: () => {},
        }),
    })
    let format
    try {
        format = await input.getFormat()
    } catch (e) {
        input.dispose()
        if (e instanceof UnsupportedInputFormatError) throw new Unplayable({ kind: 'format', format: await sniff(file) })
        throw e
    }
    // mediabunny 1.66 finds MPEG audio frames deep in a VOB and opens it as an MP3 (or ADTS) file
    // with no picture: a header of a video container it does not read goes to libav.js as before.
    if (format instanceof Mp3InputFormat || format instanceof AdtsInputFormat) {
        const header = await sniff(file)
        if (header !== 'unknown') {
            input.dispose()
            throw new Unplayable({ kind: 'format', format: header })
        }
    }
    file.searched = format instanceof MpegTsInputFormat
    const video = await input.getPrimaryVideoTrack()
    const audios = await input.getAudioTracks()
    const first = await input.getFirstTimestamp().catch(() => 0)
    const base = isFinite(first) && first > 0 ? first : 0
    const end = await input.getDurationFromMetadata().catch(() => null)
    const duration = end != null && end - base > 0 ? end - base : durationHint
    const mime = await input.getMimeType().catch(() => 'video/mp4')
    const isoOrWebm = format instanceof Mp4InputFormat || format instanceof QuickTimeInputFormat || format instanceof WebMInputFormat
    // QuickTime files are MP4 to every browser that plays them.
    const asMp4 = mime.replace('video/quicktime', 'video/mp4')
    const probeEl = document.createElement('video')
    const controlled = !!navigator.serviceWorker?.controller || tvServiceUp()
    // On an LG or Samsung TV the browser can say no to a codec string its TV decodes: the TV's own
    // player is tried when the container plays and every codec is on the TV's list (tvnative.ts).
    const tvNative = TV_BROWSER.test(navigator.userAgent) && tvNativeAllowed(tvServiceUp()) && tvPlaysNatively(asMp4, probeEl.canPlayType(asMp4.split(';')[0]) !== '')
    let native = isoOrWebm && controlled && (probeEl.canPlayType(asMp4) !== '' || tvNative)
    const vcodec = (await video?.getCodecParameterString().catch(() => null)) ?? null
    const isHevc = !!vcodec && /^(hev1|hvc1)\./.test(vcodec)
    const isAv1 = !!vcodec && vcodec.startsWith('av01.')
    const memory = dv ? dolbyMemory() : {}
    // A Dolby Vision file can leave the browser's own player with no error, so its repack is worked out even where `native` is on.
    const repackToo = !native || !!dv
    // HEVC and AV1: the first of their names this Media Source takes, a stand-in of the same profile
    // on a TV that turns the file's own down (hevcnames.ts). The picture is still decoded by the browser.
    const taken = MS && vcodec && (isHevc || isAv1) ? hevcAccepted(vcodec, (m) => MS.isTypeSupported(m)) : null
    // Turned down everywhere on an LG or Samsung TV: tried anyway, each name in turn, since the TV
    // decodes HEVC, AV1 and VP9 in hardware and its canPlayType can say no to what it plays.
    const tvTrusted = !!MS && !!vcodec && !taken && repackToo && tvDecodesHevc(navigator.userAgent)
    const hevcTrusted = tvTrusted && isHevc
    const isVp9 = !!vcodec && vcodec.startsWith('vp09.')
    const pictureTrusted = tvTrusted && (isAv1 || isVp9) && !MS!.isTypeSupported(`video/mp4; codecs="${vcodec}"`)
    const tryNames = hevcTrusted || (pictureTrusted && isAv1) ? pictureNames(vcodec!).map((n) => n.replace(/^hev1/, 'hvc1')) : []
    const hevcAs = taken ?? tryNames[0] ?? null
    if (MS && vcodec && (isHevc || isAv1) && !taken && !native) console.warn(`[player] no ${isAv1 ? 'AV1' : 'HEVC'} name taken by Media Source`, vcodec, pictureNames(vcodec).length, 'tried', tvTrusted ? ', trying the TV decoder anyway' : '')
    let remuxable = !!MS && !!vcodec && (isHevc || isAv1 ? !!hevcAs || pictureTrusted : pictureTrusted || MS.isTypeSupported(`video/mp4; codecs="${vcodec}"`))
    // No HEVC decoder here: hevc.js can stand it in as H.264 where the browser encodes that.
    let transcode = false
    if (!remuxable && repackToo && vcodec && /^(hev1|hvc1)/.test(vcodec) && (await (await import('./hevc')).canTranscodeHevc())) {
        transcode = remuxable = true
    }
    // A Dolby Vision file this browser once played with no picture goes to the repack.
    if (dv && native && memory.nativeOff && remuxable) native = false
    // Profile 5 tagged as plain HEVC: an LG TV's player was seen to show it purple and green, so where its
    // Media Source says it takes `dvh1`, the repack that names it goes first.
    if (native && remuxable && MS && !memory.off && dv?.profile === 5 && (dv.entry === 'hvc1' || dv.entry === 'hev1') && /Web0S|webOS/.test(navigator.userAgent) && dolbyNames(dv, (m) => MS.isTypeSupported(m), '').length) native = false
    const planFor = (found: DolbyVision | null) => {
        const names = !!MS && isHevc && !transcode && !dolbyMemory().off ? dolbyNames(found, (m) => MS.isTypeSupported(m), navigator.userAgent) : []
        return found && { record: found, names }
    }
    const plan = planFor(dv)
    const dolby = plan?.names.length ? plan : null
    const dvLate = dvState === 'late' ? record.then(planFor) : null
    if (dv) console.warn(`[player] Dolby Vision profile ${dv.profile}.${dv.compatibility}: ${dolby ? `repack will ask for ${dolby.names.join(', ')}` : `no dvh1 in a repack (${dv.profile !== 5 && dv.profile !== 8 ? 'profile plays its base layer' : memory.off ? 'gave no picture on this browser before' : transcode ? 'HEVC is converted here' : !dv.raw ? 'no record in the file' : 'browser takes no such name'})`}, ${native ? 'file first given to the browser as it is' : 'repacked'}`)
    // The error card's line, from the header alone: no read of the stream is added to the opening
    // (the colour transfer, which could cost one, is left out).
    const sound = audios[0] ?? null
    const facts: FormatFacts = {
        videoCodec: video ? (video.codec ?? codecName(video)) : null,
        videoParams: vcodec,
        width: video?.displayWidth ?? 0,
        height: video?.displayHeight ?? 0,
        transfer: null,
        audioCodec: sound ? (sound.codec ?? codecName(sound)) : null,
        audioParams: sound ? ((await sound.getCodecParameterString().catch(() => null)) ?? null) : null,
        channels: sound?.numberOfChannels ?? 0,
        container: format.name,
    }
    return { dv, dvState, dvLate, dolby, input, container: format.name, video, audios, duration, base, mime: asMp4, native, remuxable, videoCodec: codecName(video), transcode, hevcAs: transcode ? null : hevcAs, tryNames: transcode ? [] : tryNames, hevcTrusted: !transcode && (hevcTrusted || pictureTrusted), facts }
}

/** `bytes`, read from `start`, with the four at `swap.at` replaced; a copy, since the file keeps its chunks. */
export function renamed(bytes: Uint8Array, start: number, swap: { at: number; name: string }): Uint8Array {
    if (start >= swap.at + 4 || start + bytes.length <= swap.at) return bytes
    const out = bytes.slice()
    for (let i = 0; i < 4; i++) {
        const k = swap.at + i - start
        if (k >= 0 && k < out.length) out[k] = swap.name.charCodeAt(i)
    }
    return out
}

/**
 * How this browser plays a probed file: as it is, remuxed, or not at all (the page then says it
 * needs the app). Software decoding of the picture is left out on purpose (plan 2b).
 */
export function route(p: Probe): 'native' | 'remux' {
    if (!p.video) throw new Unplayable({ kind: 'no-picture' })
    if (p.native) return 'native'
    if (!MS) {
        // Old iPhones (before iOS 17.1) have no Media Source at all.
        throw new Unplayable(p.container.includes('MP4') || p.container.includes('QuickTime') ? { kind: 'picture', codec: p.videoCodec } : { kind: 'no-mse' })
    }
    if (!p.remuxable) throw new Unplayable({ kind: 'picture', codec: p.videoCodec })
    return 'remux'
}

/** The sound as the player hands it to the browser: copied, converted, or none it can play. */
type Sound = { kind: 'copy' } | { kind: 'convert'; to: 'aac' | 'opus'; channels: number } | { kind: 'none' }

let aacRegistered = false

/**
 * Whether the browser's own audio encoder gives each packet its own time. WebKit on Linux
 * (GStreamer) stamps every packet an input chunk makes with the chunk's start and length, so the
 * MP4 gets samples of zero length and the same element cannot seek (a flush ends in "Failed to push
 * buffer"). A probe of what it does, run once per codec, not a guess from the browser's name: a
 * browser that encodes right keeps its encoder.
 */
const encoderClocks = new Map<'aac' | 'opus', Promise<boolean>>()
function encoderKeepsTime(codec: 'aac' | 'opus'): Promise<boolean> {
    let known = encoderClocks.get(codec)
    if (!known) {
        known = probeEncoderTime(codec).catch(() => false)
        encoderClocks.set(codec, known)
    }
    return known
}

async function probeEncoderTime(codec: 'aac' | 'opus'): Promise<boolean> {
    const W = globalThis as unknown as { AudioEncoder?: typeof AudioEncoder; AudioData?: typeof AudioData }
    if (!W.AudioEncoder || !W.AudioData) return false
    const rate = 48000
    const frames = 4096
    const times: number[] = []
    const encoder = new W.AudioEncoder({ output: (chunk) => void times.push(chunk.timestamp), error: () => {} })
    try {
        encoder.configure({ codec: codec === 'aac' ? 'mp4a.40.2' : 'opus', sampleRate: rate, numberOfChannels: 2, bitrate: 128000 })
        for (let i = 0; i < 3; i++) {
            const data = new W.AudioData({ format: 'f32-planar', sampleRate: rate, numberOfFrames: frames, numberOfChannels: 2, timestamp: Math.round((i * frames * 1e6) / rate), data: new Float32Array(frames * 2) })
            encoder.encode(data)
            data.close()
        }
        await Promise.race([encoder.flush(), new Promise((_, reject) => setTimeout(reject, 3000))])
    } finally {
        if (encoder.state !== 'closed') encoder.close()
    }
    // Packets of one input are 1024 frames (AAC) or 20 ms (Opus) apart, so every time is a new one.
    return times.length >= 3 && times.every((t, i) => i === 0 || t > times[i - 1])
}

/** AAC that is encoded with the right times: the browser's when it keeps time, or mediabunny's once registered. */
async function aacOk(config: { numberOfChannels: number; sampleRate: number }): Promise<boolean> {
    if (!(await canEncodeAudio('aac', config))) return false
    return aacRegistered || (await encoderKeepsTime('aac'))
}

/** AC-3, E-AC-3 and DTS decoders, loaded only when a file has that sound. */
async function registerDecoders(codec: string | null) {
    if (codec === 'ac3' || codec === 'eac3') {
        const { registerAc3Decoder } = await import('@mediabunny/ac3')
        registerAc3Decoder()
    } else if (codec === 'dts') {
        const { registerDtsDecoder } = await import('@mediabunny/dts')
        registerDtsDecoder()
    }
}

/**
 * The encoder for converted sound. AAC keeps everything the native player does with the sound on
 * an iPhone (lock screen, AirPlay, background); the browser's own encoder first (Safari 26), when it
 * stamps each packet with its own time (WebKit on Linux does not, see [encoderKeepsTime]), else
 * Opus where MP4 Opus plays and the browser encodes it (Chromium on Linux has no AAC encoder),
 * else mediabunny's AAC encoder in WebAssembly.
 */
export async function encoderFor(channels: number, sampleRate = 48000): Promise<{ to: 'aac' | 'opus'; channels: number } | null> {
    const counts = channels > 2 ? [channels, 2] : [channels]
    for (const n of counts) {
        const config = { numberOfChannels: n, sampleRate }
        if (await aacOk(config)) return { to: 'aac', channels: n }
        if (MS!.isTypeSupported('audio/mp4; codecs="opus"') && (await canEncodeAudio('opus', config)) && (await encoderKeepsTime('opus'))) return { to: 'opus', channels: n }
        if (!aacRegistered) {
            const { registerAacEncoder } = await import('@mediabunny/aac-encoder')
            registerAacEncoder()
            aacRegistered = true
        }
        if (await aacOk(config)) return { to: 'aac', channels: n }
    }
    return null
}

/** Whether the track can be decoded here; loads the decoder it needs. */
async function canRead(track: InputAudioTrack, layer: number): Promise<boolean> {
    if (!track.codec) return false
    await registerDecoders(track.codec)
    // What the browser cannot decode (no WebCodecs on a TV, Vorbis in old Safari, Layer II
    // anywhere) goes to FFmpeg's decoder, loaded only now (libavsound.ts).
    if (layer !== 3 || !(await track.canDecode().catch(() => false))) {
        const { useLibavSound } = await import('./libavsound.ts')
        if (!useLibavSound(track.codec) || !(await track.canDecode().catch(() => false))) return false
    }
    return true
}

/** Sound codecs that got their Source Buffer beside the picture only as AAC: they go so for the page's life. */
export const aacOnly = new Set<string>()

/** A copied track converted to AAC instead, in stereo where the surround cannot be; null where it cannot be done. */
async function asAac(track: InputAudioTrack): Promise<Extract<Sound, { kind: 'convert' }> | null> {
    if (!(await canRead(track, 3))) return null
    const wanted = Math.min(phone ? 2 : 6, track.numberOfChannels || 2)
    const channels = (await aacEncoder(wanted)) ?? (wanted > 2 ? await aacEncoder(2) : null)
    return channels ? { kind: 'convert', to: 'aac', channels } : null
}

const sounds = new WeakMap<InputAudioTrack, Promise<Sound>>()

/**
 * The MPEG audio layer of a track mediabunny calls `mp3`, from its first packet (3 when it cannot
 * say). A broadcast recording's MPEG-TS often carries Layer II, which no browser decodes as MP3.
 */
async function mpegLayer(track: InputAudioTrack): Promise<number> {
    if (track.codec !== 'mp3') return 3
    const first = await new EncodedPacketSink(track).getFirstPacket().catch(() => null)
    return (first && mpegAudioLayer(first.data)) ?? 3
}

/** Whether this browser plays a sound track, and how. Asked once per track. */
export function soundOf(track: InputAudioTrack): Promise<Sound> {
    let known = sounds.get(track)
    if (!known) {
        known = (async (): Promise<Sound> => {
            const codec = await track.getCodecParameterString().catch(() => null)
            const layer = await mpegLayer(track)
            if (codec && layer === 3 && MS?.isTypeSupported(`audio/mp4; codecs="${codec}"`)) return { kind: 'copy' }
            if (!(await canRead(track, layer))) return { kind: 'none' }
            const enc = await encoderFor(Math.min(phone ? 2 : 6, track.numberOfChannels || 2))
            return enc ? { kind: 'convert', ...enc } : { kind: 'none' }
        })()
        sounds.set(track, known)
    }
    return known
}

/** The first track (in the file's order) this browser can play the sound of, or null. */
export async function playableSound(tracks: InputAudioTrack[]): Promise<InputAudioTrack | null> {
    for (const t of tracks) if ((await soundOf(t)).kind !== 'none') return t
    return null
}

/**
 * A file mediabunny opened whose picture it cannot name (MPEG-4 Part 2, MPEG-2, VC-1, H.263 or
 * Theora in MP4, 3GP, Matroska, MPEG-TS or Ogg), or an MPEG-TS or Ogg file in which it finds no
 * picture at all (it skips MPEG-2 and Theora streams there): libav.js decodes such pictures
 * (libav.ts). HEVC, AV1 and VP9 have their own ladder (hevc.js, movi) and never come here.
 */
export function pictureForLibav(p: Probe, why: Why): boolean {
    if (!MS) return false
    if (why.kind === 'picture') return !!p.video && !p.video.codec
    return why.kind === 'no-picture' && /Transport Stream|Ogg/.test(p.container)
}

/**
 * An H.264 file whose sound mediabunny cannot decode (TrueHD, MLP, ALAC, WMA, RealAudio, MPEG Layer
 * II in Matroska) and none of whose tracks plays: libav.js reads it, copies the picture and decodes
 * the sound. Asked after `playableSound` found nothing.
 */
export function soundForLibav(p: Probe): boolean {
    // Whether mediabunny names the codec or not: since 1.66 it names TrueHD, which it still cannot decode.
    return p.video?.codec === 'avc' && p.audios.some((a) => soundDecoderFor(a.internalCodecId) !== null)
}

/** A sound track as the menu shows it: mediabunny's, or one libav.js reads (libav.ts). */
export type SoundTrack = Pick<InputAudioTrack, 'codec' | 'internalCodecId' | 'languageCode' | 'name' | 'numberOfChannels'>

/** The sound a libav engine opens with: the one picked by hand, else the wanted language's, else its first decodable one. */
export async function openingSound<T extends SoundTrack & { decodable: boolean }>(
    engine: { sounds: readonly T[]; setAudio(track: T): Promise<boolean> },
    hand: number | null,
    wanted: (sounds: readonly T[]) => Promise<T | null>,
): Promise<T | null> {
    const first = engine.sounds.find((s) => s.decodable) ?? null
    const pick = (hand === null ? null : engine.sounds[hand]) ?? (await wanted(engine.sounds))
    return pick && pick !== first && (await engine.setAudio(pick)) ? pick : first
}

export interface EngineEvents {
    onError?: (e: unknown) => void
    /** The engine's `detail` changed (another sound track, converted or copied). */
    onDetail?: (detail: string) => void
    /** The picture is made more slowly than it plays (a software decode on a slow device): said once. */
    onSlow?: () => void
}

export interface Engine {
    readonly name: 'native' | 'remux' | 'libav' | 'movi' | 'canvas'
    readonly detail: string
    /** Plays another sound track; false when this browser cannot play that one. */
    setAudio?(track: SoundTrack): Promise<boolean>
    /** The picture goes to a Dolby Vision decoder by name. */
    readonly dolby?: boolean
    /** Frame counters for an engine that draws the picture itself (the element's own are empty then); see player/stutter.ts. */
    quality?(): { dropped: number; total: number; underruns?: number }
    destroy(): void
}

/** The browser decodes the file itself, read through /stream/ by the Service Worker. */
export function nativeEngine(video: HTMLVideoElement, url: string, start: number, detail = 'Played by the browser', noPicture?: (why: string) => void): Engine {
    video.src = url
    if (start > 0) video.currentTime = start
    // Given for a Dolby Vision file, which a browser can play as sound alone.
    const stop = noPicture && watchPicture(video, { none: noPicture }, true)
    return {
        name: 'native',
        detail,
        destroy() {
            stop?.()
            video.removeAttribute('src')
            video.load()
        },
    }
}

/**
 * Feeds fragmented MP4 to ManagedMediaSource (iPhone, Safari) or MediaSource (elsewhere), from a
 * key frame at or before the second asked for; `produce` writes the MP4 from there, through `sink`.
 * Keeps 30 s (phone) to 60 s ahead, starts again on a seek outside what is buffered.
 */
export abstract class FeedEngine implements Engine {
    abstract readonly name: 'remux' | 'libav'
    abstract readonly detail: string
    private ms!: MediaSource
    private managed = false
    private sb: SourceBuffer | null = null
    private mime = ''
    private url = ''
    protected gen = 0
    private running: Promise<void> = Promise.resolve()
    /** The record and names still to be tried or in use; null once Dolby Vision is left out. */
    protected dolbyPlan: Probe['dolby'] = null
    /** The `dvh1` or `dvhe` name the Source Buffer took, or null. */
    private dolbyAs: string | null = null
    /** The plan a refused Source Buffer gave up, for a second try with other sound. */
    private dolbyRefused: Probe['dolby'] = null
    /** What the details line says of Dolby Vision. */
    protected dolbyLine = ''
    private watching: Watch | undefined
    /** The HLG SEI, asked once and only for a `colr` that needs it. */
    private hlg: Promise<boolean> | null = null
    protected destroyed = false
    protected t0 = 0
    private wake: (() => void) | null = null
    private startAt = 0
    private readonly seekThrottle = new SeekThrottle((t) => this.seekTo(t), SEEK_SETTLE_MS)
    private watchdog: ReturnType<typeof setTimeout> | undefined
    private retries = 0
    /** A restart has not emptied the buffer yet: what is in it now is about to go, so a seek cannot rely on it. */
    private clearing = false
    /** Safari still holds sound queued from before `again()`: a seek to the same second is owed. */
    private staleSound = false
    /** The second `reopen` seeks to itself: its own run already reads from there. */
    private reopenedAt: number | null = null
    private health: ReturnType<typeof setInterval> | undefined
    private lostSince = 0
    protected stuckMs = STUCK_MS
    /** Where the playhead was last seen to move, when, when data last went in, and the refills spent on this place. */
    private stillAt = 0
    private stillSince = 0
    private appendedAt = 0
    private refills = 0
    private refilledAt = 0
    /** Where the feed was last started again for a playhead with no data; still none there means the file has none. */
    private recoveredAt: number | null = null
    /** The browser said it dropped data ahead of the playhead (Managed Media Source), for the log line. */
    private evicted = false
    /** Set by a repack of HEVC this browser cannot decode: each fragment goes through it first. */
    protected transcoder: HevcTranscoder | null = null
    /** The HEVC name this browser's Media Source took for the file (player/hevcnames.ts), or null. */
    protected hevcAs: string | null = null
    /** `hevcAs` is the file's own name, unasked: the TV's Source Buffer answers for it. */
    protected hevcTrusted = false
    /** The names the Source Buffer is asked for in turn while `hevcTrusted`. */
    protected tryNames: string[] = []
    /** Whether the transcoded fragments carry the (AAC) sound too. */
    protected transcodedSound = false
    // The first seek fires at 0 ms; rapid scrub updates coalesce and commit the final target.
    private readonly onSeeking = () => {
        this.seekThrottle.schedule(this.video.currentTime)
    }
    private readonly onTick = () => this.wake?.()
    private readonly onBufferedChange = (e: Event) => {
        const gone = (e as Event & { removedRanges?: TimeRanges }).removedRanges
        if (!this.clearing && gone?.length && gone.end(gone.length - 1) > this.video.currentTime) this.evicted = true
        this.checkPlayhead()
    }

    protected video: HTMLVideoElement
    private length: number
    protected ev: EngineEvents

    constructor(video: HTMLVideoElement, length: number, ev: EngineEvents) {
        if (!MS) throw new Unplayable({ kind: 'no-mse' })
        this.video = video
        this.length = length
        this.ev = ev
    }

    get dolby(): boolean {
        return this.dolbyAs !== null
    }

    /** Whether the stream itself asks for HLG (the repack's `colr` is fixed by it). */
    protected streamSaysHlg(): Promise<boolean> {
        return Promise.resolve(false)
    }

    /** The video element failed with a `dvh1` stream in it. */
    private readonly onElementError = () => {
        if (this.dolbyAs) this.leaveDolby('the video element failed')
    }

    /**
     * Today's way at the same second: the plain repack on a fresh Media Source. Once, since the plan
     * is dropped here. The browser is remembered only if the plain repack then shows a picture, so a
     * broken file does not cost this browser its Dolby Vision.
     */
    private leaveDolby(why: string) {
        if (this.destroyed || !this.dolbyAs) return
        const at = this.video.currentTime || this.startAt
        console.warn(`[player] Dolby Vision as ${this.dolbyAs} left at ${at.toFixed(1)}s: ${why}. Repacking as plain HEVC`)
        this.dolbyLine = dolbyWords(this.dolbyPlan!.record, `left out (${why})`)
        this.dolbyPlan = null
        this.dolbyAs = null
        this.watching?.()
        this.watching = watchPicture(this.video, {
            picture: () => rememberDolby({ off: true }),
            // A size and no frames from the plain picture too: this browser does not count them.
            none: (_, width) => width && rememberDolby({ blind: true }),
        })
        this.video.defaultPlaybackRate = this.video.playbackRate
        this.reopen(at)
        this.said()
    }

    /**
     * A record that arrived while the plain repack runs: the feed starts again once at the same second
     * with it. Not when the viewer is well into the video.
     */
    protected lateDolby(plan: NonNullable<Probe['dolby']>) {
        if (this.destroyed || this.dolbyAs || this.dolbyPlan) return
        const played = this.video.played
        let watched = 0
        for (let i = 0; i < (played?.length ?? 0); i++) watched += played.end(i) - played.start(i)
        if (!plan.names.length || watched >= LATE_DOLBY_MAX_S) {
            this.dolbyLine = dolbyWords(plan.record, plan.names.length ? 'left out (record came late)' : 'left out')
        } else {
            this.dolbyPlan = plan
            if (this.sb) this.reopen(this.video.currentTime || this.startAt)
        }
        this.said()
    }

    /** Tells the player the details line changed. */
    protected said() {
        this.ev.onDetail?.(this.detail)
    }

    /** Starts feeding at `start` seconds; called once by the subclass when it is ready. */
    protected begin(start: number) {
        this.startAt = start
        // Or the first look at the buffer finds a playhead at 0 that has stood since the page loaded.
        this.stillSince = performance.now()
        this.video.addEventListener('error', this.onElementError)
        this.video.addEventListener('seeking', this.onSeeking)
        this.video.addEventListener('timeupdate', this.onTick)
        this.video.addEventListener('play', this.onTick)
        this.health = setInterval(() => this.checkPlayhead(), HEALTH_MS)
        ;[this.ms, this.url] = this.open(start)
        this.managed = !!window.ManagedMediaSource && this.ms instanceof window.ManagedMediaSource
        // Safari offers ManagedMediaSource only with AirPlay off, or with an AirPlay source beside it.
        if (this.managed) this.video.disableRemotePlayback = true
    }

    /** Writes the MP4 for run `gen` from `t` seconds (the element's), until the end or a newer run. */
    protected abstract produce(gen: number, t: number): Promise<void>
    /** Stops what `produce` is doing; the next run waits for it. */
    protected abstract stop(): Promise<void>

    /** A new Media Source on the element, filled from `start` once it opens. */
    private open(start: number): [MediaSource, string] {
        const ms = new MS!()
        const url = URL.createObjectURL(ms)
        this.video.src = url
        // ManagedMediaSource says when it wants data (it may hold off on battery or a slow link).
        ms.addEventListener('startstreaming', this.onTick)
        ms.addEventListener(
            'sourceopen',
            () => {
                if (this.destroyed || ms !== this.ms) return
                if (this.length > 0) ms.duration = this.length
                this.restart(start)
            },
            { once: true },
        )
        return [ms, url]
    }

    /**
     * Starts over on a fresh Media Source at `t`: for another sound codec where SourceBuffer has no
     * `changeType` (WebKitGTK; Safari has it from 14.1).
     */
    private reopen(t: number) {
        const playing = !this.video.paused
        this.gen++
        this.wake?.()
        this.stop().catch(() => {})
        this.ms.removeEventListener('startstreaming', this.onTick)
        this.sb?.removeEventListener('bufferedchange', this.onBufferedChange)
        URL.revokeObjectURL(this.url)
        this.sb = null
        this.mime = ''
        ;[this.ms, this.url] = this.open(t)
        this.ms.addEventListener(
            'sourceopen',
            () => {
                if (t > 0) {
                    this.reopenedAt = t
                    this.video.currentTime = t
                }
                if (playing) this.video.play().catch(() => {})
            },
            { once: true },
        )
    }

    /** Plays on from where the element is, with whatever changed (another sound track). */
    protected again() {
        const afresh = !!this.sb && !('changeType' in this.sb)
        // A fresh Media Source holds nothing old.
        this.staleSound = this.managed && !!this.sb && !afresh
        if (afresh) this.reopen(this.video.currentTime)
        else this.restart(this.video.currentTime)
    }

    destroy() {
        this.destroyed = true
        this.watching?.()
        this.video.removeEventListener('error', this.onElementError)
        this.transcoder?.destroy()
        this.gen++
        this.wake?.()
        this.stop().catch(() => {})
        this.seekThrottle.cancel()
        clearTimeout(this.watchdog)
        clearInterval(this.health)
        this.sb?.removeEventListener('bufferedchange', this.onBufferedChange)
        this.video.removeEventListener('seeking', this.onSeeking)
        this.video.removeEventListener('timeupdate', this.onTick)
        this.video.removeEventListener('play', this.onTick)
        this.ms?.removeEventListener('startstreaming', this.onTick)
        this.video.removeAttribute('src')
        this.video.load()
        URL.revokeObjectURL(this.url)
    }

    private seekTo(t: number) {
        const own = this.reopenedAt
        this.reopenedAt = null
        if (own !== null && Math.abs(t - own) < 0.1) return
        if (!this.clearing && this.isBuffered(t)) return
        // A real seek empties what Safari queued.
        this.staleSound = false
        this.restart(t)
    }

    /**
     * Safari plays on what it has queued although the buffer under it was replaced, until a seek. So,
     * once the new data covers the playhead, the element is asked for the second it is at: the picture
     * stays, the queue is emptied, and `seekTo` finds that second buffered and reads nothing again.
     */
    private dropStaleSound() {
        const t = this.video.currentTime
        // A seek under way empties the queue itself; a second one on top can leave WebKit seeking for good.
        if (this.video.seeking) this.staleSound = false
        if (!this.staleSound || !this.isBuffered(t, 0.5)) return
        this.staleSound = false
        this.video.currentTime = t
    }

    private isBuffered(t: number, margin = 0.3): boolean {
        const b = this.sb?.buffered
        if (!b) return false
        for (let i = 0; i < b.length; i++) if (t >= b.start(i) - 0.1 && t < b.end(i) - margin) return true
        return false
    }

    private restart(t: number) {
        const gen = ++this.gen
        this.clearing = true
        this.wake?.()
        this.watch(gen)
        const stopped = this.stop()
        const before = this.running
        const t0 = performance.now()
        this.running = (async () => {
            await stopped.catch(() => {})
            mark(`seek ${t.toFixed(1)}: cancelled`, t0)
            // The run before is told to stop, but its conversion may sit in a read or a write for a
            // while (a seek storm piled up behind one that never came back, and the video stayed
            // "seeking" for good). Its output is dropped by the generation check, so waiting for it
            // is only a courtesy, and a short one.
            await Promise.race([before.catch(() => {}), new Promise((resolve) => setTimeout(resolve, PREVIOUS_RUN_WAIT_MS))])
            if (gen !== this.gen || this.destroyed) return
            await this.clearBuffer()
            if (gen !== this.gen) return
            this.clearing = false
            this.t0 = t0
            await this.produce(gen, t)
            if (gen === this.gen && this.ms.readyState === 'open' && this.sb) {
                await this.idle(this.sb)
                if (gen === this.gen && this.ms.readyState === 'open') this.ms.endOfStream()
            }
        })().catch(async (e) => {
            if (gen !== this.gen || this.destroyed) return
            // The browser turning a `dvh1` part down is not the file's end; a failed read of Telegram's still is.
            if (this.dolbyAs && ((e instanceof DOMException && e.name !== 'QuotaExceededError') || /could not take this part/.test(String(e?.message)))) return this.leaveDolby('the browser turned a part down')
            // No Source Buffer for the two together: once more with the sound as AAC, Dolby Vision first again.
            const refused = !this.sb && (e instanceof Unplayable ? e.why.kind === 'picture' && (e.why.at === 'type' || e.why.at === 'buffer') : e?.name === 'NotSupportedError')
            if (refused && (await this.dropCopiedSound().catch(() => false))) {
                if (gen !== this.gen || this.destroyed) return
                this.dolbyPlan ??= this.dolbyRefused
                return this.restart(this.video.currentTime || this.startAt)
            }
            this.ev.onError?.(e)
        })
    }

    /** The codec of sound being copied that is not AAC, else null. */
    protected copied: string | null = null
    /** The codec whose copy was refused beside this file's picture, and the one this run is trying as AAC. */
    private refusedCopy: string | null = null
    protected proving: string | null = null

    /** Whether the copied sound can be converted to AAC instead. */
    protected canConvertCopied(): Promise<boolean> {
        return Promise.resolve(false)
    }

    /** Gives up copying the sound, when it was copied and can be converted; false leaves the failure as it is. */
    protected async dropCopiedSound(): Promise<boolean> {
        const codec = this.copied
        if (!codec || codec === this.refusedCopy || aacOnly.has(codec) || !(await this.canConvertCopied())) return false
        this.refusedCopy = codec
        return true
    }

    /** Whether `codec`'s sound goes as AAC in this run. */
    protected goesAsAac(codec: string): boolean {
        this.proving = codec === this.refusedCopy ? codec : null
        return this.proving !== null || aacOnly.has(codec)
    }

    /**
     * A run that has put nothing in the buffer for a while while the element waits for it is
     * started again from where the element is, twice at most, rather than left spinning.
     */
    private watch(gen: number) {
        clearTimeout(this.watchdog)
        this.watchdog = setTimeout(() => {
            if (gen !== this.gen || this.destroyed) return
            const v = this.video
            if (v.readyState >= 3 || (!v.seeking && !v.paused)) {
                this.retries = 0
                return
            }
            if (this.retries >= 2) return
            this.retries++
            mark(`stalled, run again ${this.retries}`, this.t0 || performance.now())
            this.restart(v.currentTime)
        }, this.transcoder ? STALL_MS * 2.5 : STALL_MS)
    }

    /**
     * A playhead that wants to move, has no data and has some further on will wait for good: the feed
     * only ever writes onwards (a browser that dropped part of the buffer, or a run that was emptied
     * under it). A browser stops a few tenths short of an edge, so data ending within a second of the
     * playhead counts as none. The feed starts again from the playhead; if that brings nothing there either, the
     * file has a gap, and the playhead steps over it.
     */
    private checkPlayhead() {
        const v = this.video
        const t = v.currentTime
        if (this.recoveredAt !== null && Math.abs(t - this.recoveredAt) > 1) this.recoveredAt = null
        const b = !this.destroyed && !this.clearing && this.ms.readyState !== 'closed' ? this.sb?.buffered : undefined
        let next = -1
        if (b && v.readyState < 3 && (!v.paused || v.seeking) && !this.isBuffered(t, 1))
            for (let i = b.length - 1; i >= 0; i--) if (b.start(i) > t) next = i
        if (!b || next < 0) {
            this.lostSince = 0
            this.checkStill()
            return
        }
        const now = performance.now()
        this.lostSince ||= now
        if (now - this.lostSince < LOST_MS) return
        const step = this.recoveredAt !== null
        const to = b.start(next) + 0.1
        // Too little past the gap yet for the seek to count as buffered: the next check.
        if (step && b.end(next) < to + 0.35) return
        const ranges = Array.from({ length: b.length }, (_, i) => `${b.start(i).toFixed(1)}s..${b.end(i).toFixed(1)}s`).join(', ')
        console.warn(`[player] no data at ${t.toFixed(1)}s (${this.name}, ${this.evicted ? 'evicted' : 'not evicted'}; buffered ${ranges}): ${step ? 'stepping over the gap' : 'reading again'}`)
        this.lostSince = 0
        this.evicted = false
        if (step) {
            this.recoveredAt = null
            v.currentTime = to
        } else {
            this.recoveredAt = t
            this.restart(t)
        }
    }

    /**
     * The net under every other cause (a browser that shows the frame at a seek's target and goes no
     * further, a run that went quiet): wants to play, has not moved for a while, and either holds
     * seconds of data it will not play or is getting none. A slow line, with little in hand and more
     * still coming in, is left to fill.
     */
    private checkStill() {
        const v = this.video
        const t = v.currentTime
        const now = performance.now()
        const wants = !this.clearing && (!v.paused || v.seeking) && !v.ended && this.ms.readyState !== 'closed' && !!this.sb
        if (Math.abs(t - this.refilledAt) > 1) this.refills = 0
        if (!wants || Math.abs(t - this.stillAt) > 0.25) {
            this.stillAt = t
            this.stillSince = now
            return
        }
        const wait = this.transcoder ? this.stuckMs * 2.5 : this.stuckMs
        if (now - this.stillSince < wait || this.refills >= MAX_REFILLS || (this.length > 0 && t > this.length - 1)) return
        const b = this.sb!.buffered
        let inHand = 0
        for (let i = 0; i < b.length; i++) if (t >= b.start(i) - 0.1 && t < b.end(i)) inHand = b.end(i) - t
        if (inHand < 3 && now - this.appendedAt < wait) return
        this.refills++
        this.refilledAt = t
        this.stillSince = now
        console.warn(`[player] still at ${t.toFixed(1)}s (${this.name}, readyState ${v.readyState}, ${inHand.toFixed(1)}s in hand): reading again ${this.refills}`)
        this.restart(t)
    }

    private async clearBuffer() {
        const sb = this.sb
        if (!sb) return
        await this.idle(sb)
        if (this.ms.readyState === 'open') sb.abort()
        if (sb.buffered.length) {
            sb.remove(0, Infinity)
            await this.idle(sb)
        }
    }

    /**
     * Where run `gen` writes its MP4: into the SourceBuffer, its times placed `offset()` seconds on
     * (the output starts at 0 from a key frame). A superseded run's chunks are dropped, not refused:
     * an errored stream makes mediabunny's own cancel throw.
     */
    protected sink(gen: number, output: () => Output, offset: () => number, codec: string): StreamTarget {
        let written = 0
        const tx = this.transcoder
        const boxes = tx ? new Boxes() : null
        /** Converted fragments in the order they went in, while the workers work on several at once. */
        const inflight: { result: Promise<Transcoded | null>; times: number[] }[] = []
        /** The run's first fragment's times, in and out, which the others are placed from (see [placeTimes]). */
        let first: { in: number[]; out: number[] } | null = null
        const put = async (data: Uint8Array, mime?: string) => {
            const sb = await this.sourceBuffer(output(), offset(), codec, mime)
            await this.roomAhead(gen)
            if (gen !== this.gen) return false
            if (!tx) data = await this.patched(data)
            if (gen !== this.gen) return false
            if (!(await this.append(sb, data, gen))) return false
            this.retries = 0
            this.appendedAt = performance.now()
            this.dropStaleSound()
            if (this.t0) {
                mark(`first append ${data.length} B`, this.t0)
                this.t0 = 0
            }
            return true
        }
        const putConverted = async () => {
            const next = inflight.shift()!
            const r = await next.result
            if (debug && !r) console.debug('[hevc] skipped', gen, 'current', this.gen)
            if (!r || gen !== this.gen) return false
            if (tx?.slow()) this.ev.onSlow?.()
            if (r.bytes) first = placeTimes(r.bytes, next.times, first)
            if (debug && r.init) console.debug('[hevc] first fragment', r.codec)
            // hevc.js names both tracks itself when the sound is in (avc1...,mp4a.40.2).
            const mime = `video/mp4; codecs="${r.codec.includes(',') || !this.transcodedSound ? r.codec : `${r.codec},mp4a.40.2`}"`
            for (const data of [r.init, r.bytes]) if (data && !(await put(data, mime))) return false
            return true
        }
        return new StreamTarget(
            new WritableStream<StreamTargetChunk>({
                write: async (chunk) => {
                    if (gen !== this.gen) return
                    // Fragmented output is written in order; anything that rewrites earlier bytes is skipped.
                    if (chunk.position < written) return
                    written = chunk.position + chunk.data.length
                    if (chunk.position === 0) relabelHevc(chunk.data)
                    if (!tx || !boxes) return void (await put(chunk.data))
                    // HEVC in, H.264 out: the init segment starts the run in the workers, each fragment comes back converted.
                    for (const piece of boxes.push(chunk.data)) {
                        if (Boxes.isInit(piece)) {
                            const ok = await tx.init(gen, piece)
                            if (debug) console.debug('[hevc] init', gen, ok, 'current', this.gen)
                            if (!ok) return
                            continue
                        }
                        const times = tfdts(piece)
                        inflight.push({ result: tx.media(gen, piece), times })
                        while (inflight.length >= tx.parallel) if (!(await putConverted())) return
                    }
                },
                close: async () => {
                    while (inflight.length && gen === this.gen) if (!(await putConverted())) return
                },
            }),
        )
    }

    /** A piece of the repack with what mediabunny leaves out or gets wrong (dolbybox.ts); media fragments pass as they are. */
    private async patched(data: Uint8Array): Promise<Uint8Array> {
        if (colrUnknown(data)) data = fixColr(data, await (this.hlg ??= this.streamSaysHlg().catch(() => false)))
        return this.dolbyAs && this.dolbyPlan ? addDolby(data, this.dolbyAs, this.dolbyPlan.record) : data
    }

    /** The log says which part of a refused name the browser turns down: the card can only blame the picture. */
    private refused(mime: string) {
        const list = /codecs="([^"]*)"/.exec(mime)?.[1]?.split(',') ?? []
        const each = list.map((c, i) => `${c.trim()} ${MS!.isTypeSupported(`${i ? 'audio' : 'video'}/mp4; codecs="${c.trim()}"`) ? 'yes' : 'no'}`)
        console.warn(`[player] Source Buffer refused ${mime}; alone: ${each.join(', ')}`)
    }

    /** The Source Buffer under the first Dolby Vision name the browser takes; false when it takes none. */
    private addDolbyBuffer(own: string): boolean {
        for (const name of this.dolbyPlan?.names ?? []) {
            const mime = withHevc(own, name)
            try {
                this.sb = this.ms.addSourceBuffer(mime)
            } catch {
                continue
            }
            this.mime = mime
            this.dolbyAs = name
            this.dolbyLine = dolbyWords(this.dolbyPlan!.record, `as ${name}`)
            console.warn(`[player] Dolby Vision as ${name}: the Source Buffer took the name`)
            this.watching?.()
            this.watching = watchPicture(this.video, { none: (why) => this.leaveDolby(why) }, dolbyMemory().blind)
            this.said()
            return true
        }
        if (this.dolbyPlan) {
            console.warn(`[player] Dolby Vision left out: the Source Buffer refused ${this.dolbyPlan.names.join(', ')}`)
            this.dolbyLine = dolbyWords(this.dolbyPlan.record, 'left out (name refused)')
            this.dolbyRefused = this.dolbyPlan
            this.dolbyPlan = null
            this.said()
        }
        return false
    }

    private async sourceBuffer(output: Output, offset: number, codec: string, as?: string): Promise<SourceBuffer> {
        const own = (await output.getMimeType()).replace(/hev1\./g, 'hvc1.')
        const named = this.dolbyAs ?? this.hevcAs
        let mime = as ?? (named ? withHevc(own, named) : own)
        if (!this.sb && !as && this.addDolbyBuffer(own)) {
            mime = this.mime
            this.sb!.mode = 'segments'
            this.sb!.addEventListener('bufferedchange', this.onBufferedChange)
        }
        if (!this.sb) {
            const unasked = !as && this.hevcTrusted
            if (!unasked && !MS!.isTypeSupported(mime)) {
                this.refused(mime)
                throw new Unplayable({ kind: 'picture', codec, at: 'type', sound: soundIn(mime) })
            }
            // Unasked (a TV): the file's own name first, then each stand-in, until the TV's Source Buffer takes one;
            // the one taken is kept, so every later append (and a sound change) names the picture the same way.
            const names = unasked && this.tryNames.length ? [...new Set([this.hevcAs, ...this.tryNames])] : [this.hevcAs]
            let lastError: unknown = null
            for (const name of names) {
                const m = name && !as ? withHevc(own, name) : mime
                try {
                    this.sb = this.ms.addSourceBuffer(m)
                    this.mime = m
                    this.hevcAs = name
                    break
                } catch (e) {
                    lastError = e
                }
            }
            if (!this.sb) {
                // The TV turned the picture down after all: the next engine, then the reason.
                this.refused(mime)
                if (unasked) throw new Unplayable({ kind: 'picture', codec, at: 'buffer', sound: soundIn(mime) })
                throw lastError
            }
            mime = this.mime
            this.sb.mode = 'segments'
            this.sb.addEventListener('bufferedchange', this.onBufferedChange)
        }
        // Only now is it the sound that was refused, and not the picture alone: remembered for the page.
        if (this.proving && this.copied !== this.proving) aacOnly.add(this.proving)
        await this.idle(this.sb)
        // Another sound track can mean another codec (AC-3 converted to Opus, then AAC copied).
        if (mime !== this.mime) {
            this.sb.changeType(mime)
            this.mime = mime
        }
        // Output timestamps start at zero from the key frame; place them where they belong.
        if (this.sb.timestampOffset !== offset) this.sb.timestampOffset = offset
        return this.sb
    }

    /**
     * Keeps 30 s (phone) to 60 s ahead of the playhead, and lets the buffer behind go. A
     * ManagedMediaSource that stopped streaming gets nothing more until it asks again, once 10 s
     * are in hand (so the first frames always go in).
     */
    private async roomAhead(gen: number) {
        const limit = this.aheadLimit
        for (;;) {
            if (gen !== this.gen) return
            const sb = this.sb!
            const t = this.video.currentTime
            // Everything ahead counts, past a hole too: with the playhead in no range the feed would read on without end.
            let ahead = 0
            for (let i = 0; i < sb.buffered.length; i++) {
                const start = sb.buffered.start(i)
                const end = sb.buffered.end(i)
                if (end > t) ahead += end - (t >= start - 1 ? t : start)
            }
            const held = this.managed && (this.ms as MediaSource & { streaming?: boolean }).streaming === false && ahead >= 10
            if (ahead < limit && !held) return
            await new Promise<void>((resolve) => {
                this.wake = resolve
                setTimeout(resolve, 1000)
            })
            this.wake = null
        }
    }

    /** How many seconds ahead of the playhead are read: 30 on a phone, 60 elsewhere, less where the Source Buffer is small (a TV's, for 4K). */
    private aheadLimit = phone ? 30 : 60

    /** False when run `gen` was superseded while it waited for room: its data has no place after a seek. */
    private async append(sb: SourceBuffer, data: Uint8Array, gen: number) {
        for (let attempt = 0; ; attempt++) {
            try {
                await this.idle(sb)
                if (gen !== this.gen) return false
                sb.appendBuffer(data as BufferSource)
                await this.idle(sb)
                return true
            } catch (e) {
                if ((e as DOMException)?.name !== 'QuotaExceededError') throw e
                if (gen !== this.gen) return false
                const t = this.video.currentTime
                let ahead = 0
                for (let i = 0; i < sb.buffered.length; i++) if (t >= sb.buffered.start(i) - 1 && t <= sb.buffered.end(i)) ahead = sb.buffered.end(i) - t
                // A TV's Source Buffer holds a few seconds of 4K, not a minute: with playable seconds in it,
                // read less far ahead from now on and wait for the picture to use some up, instead of failing.
                // Nothing playable and still full (or no room after 40 waits) is a real failure.
                const waiting = ahead >= 3 && attempt < 40
                if (!waiting && attempt > 2) throw e
                if (ahead >= 3) this.aheadLimit = Math.max(6, Math.min(this.aheadLimit, Math.floor(ahead) - 1))
                const behind = t - (attempt > 2 ? 2 : 10)
                if (behind > 0) {
                    sb.remove(0, behind)
                    await this.idle(sb)
                }
                await new Promise((r) => setTimeout(r, 1000))
            }
        }
    }

    private idle(sb: SourceBuffer): Promise<void> {
        if (!sb.updating) return Promise.resolve()
        return new Promise((resolve, reject) => {
            const done = () => {
                sb.removeEventListener('updateend', done)
                sb.removeEventListener('error', fail)
                resolve()
            }
            const fail = () => {
                sb.removeEventListener('updateend', done)
                sb.removeEventListener('error', fail)
                reject(new Error('The browser could not take this part of the video.'))
            }
            sb.addEventListener('updateend', done)
            sb.addEventListener('error', fail)
        })
    }
}

/**
 * Remux to fragmented MP4 in the browser: the picture is copied untouched and decoded by the
 * device's hardware, sound the browser cannot play (AC-3, E-AC-3, DTS) is converted to AAC.
 *
 * Times: the `<video>` element counts from 0 at the file's first timestamp (`Probe.base`); the
 * conversion is cut at a key frame (`trim.start`, its output starts at 0) and placed with
 * `timestampOffset`.
 */
export class RemuxEngine extends FeedEngine {
    readonly name = 'remux'
    /** How the sound goes, in the details line; [detail] adds what became of Dolby Vision. */
    private line = 'Remuxed to MP4'
    get detail() {
        return this.dolbyLine ? `${this.line}. ${this.dolbyLine}` : this.line
    }
    private conversion: Conversion | null = null
    /** Counts `setAudio` calls: the answer to an older one is dropped. */
    private picks = 0
    private keySink: EncodedPacketSink

    private p: Probe
    private audio: InputAudioTrack | null

    /** `audio` is a track `soundOf` said plays, or null to play without sound. */
    constructor(video: HTMLVideoElement, p: Probe, audio: InputAudioTrack | null, start: number, ev: EngineEvents) {
        super(video, p.duration, ev)
        this.p = p
        this.audio = audio
        this.hevcAs = p.hevcAs
        this.dolbyPlan = p.dolby
        const part = (dv: DolbyVision | null, state: RecordState) => dolbyPart(dv, state, p.facts.videoParams, p.container, 'left out')
        if (!p.dolby) this.dolbyLine = part(p.dv, p.dvState)
        void p.dvLate?.then((late) => {
            if (this.destroyed) return
            if (late) return this.lateDolby(late)
            this.dolbyLine = part(null, 'none')
            this.said()
        })
        this.hevcTrusted = p.hevcTrusted
        this.tryNames = p.tryNames
        if (!p.video) throw new Unplayable({ kind: 'no-picture' })
        this.keySink = new EncodedPacketSink(p.video)
        this.begin(start)
    }

    async setAudio(track: InputAudioTrack): Promise<boolean> {
        const pick = ++this.picks
        if (track === this.audio) return true
        if ((await soundOf(track)).kind === 'none') return false
        if (this.destroyed || pick !== this.picks) return false
        this.audio = track
        this.again()
        return true
    }

    protected async canConvertCopied(): Promise<boolean> {
        return !!this.audio && !!(await asAac(this.audio))
    }

    protected async streamSaysHlg(): Promise<boolean> {
        const first = await this.keySink.getFirstPacket()
        return !!first && saysHlg(first.data)
    }

    protected async stop() {
        // What the workers still convert for the old place is not waited for.
        this.transcoder?.abandon()
        const previous = this.conversion
        this.conversion = null
        await previous?.cancel()
    }

    protected async produce(gen: number, t: number) {
        if (this.p.transcode && !this.transcoder) {
            const { HevcTranscoder } = await import('./hevc')
            if (this.destroyed) return
            this.transcoder = new HevcTranscoder()
        }
        const key = await this.keySink.getKeyPacket(t + this.p.base, { metadataOnly: true }).catch(() => null)
        // Before the first key frame (or none found): from the start.
        const from = Math.max(key?.timestamp ?? this.p.base, this.p.base)
        mark(`key frame ${(from - this.p.base).toFixed(2)}`, this.t0)
        if (gen !== this.gen) return
        const audioOptions = await this.audioPlan()
        const output: Output = new Output({
            format: new Mp4OutputFormat({ fastStart: 'fragmented', minimumFragmentDuration: 1 }),
            target: this.sink(gen, () => output, () => from - this.p.base, this.p.videoCodec),
        })
        const conversion = await Conversion.init({
            input: this.p.input,
            output,
            video: (track) => (track === this.p.video ? {} : { discard: true }),
            audio: (track) => (track === this.audio && audioOptions ? audioOptions : { discard: true }),
            trim: { start: from },
            copy: { shiftTolerance: 0.25 },
            tags: {},
            showWarnings: false,
        })
        mark('conversion ready', this.t0)
        if (gen !== this.gen) return
        if (!conversion.isValid || !conversion.utilizedTracks.some((t) => t === this.p.video)) {
            console.warn('[player] the repack left the picture out', conversion.discardedTracks.map((d) => `${d.track.type} ${d.reason}`).join(', '))
            throw new Unplayable({ kind: 'picture', codec: this.p.videoCodec, at: 'repack' })
        }
        this.conversion = conversion
        await conversion.execute()
    }

    /** The chosen track copied when the browser plays it in MP4, else converted; null for no sound. */
    private async audioPlan() {
        const plan = await this.soundPlan()
        this.said()
        return plan
    }

    private async soundPlan() {
        const track = this.audio
        this.transcodedSound = false
        this.proving = null
        if (!track) {
            this.line = 'Remuxed to MP4, no sound'
            return null
        }
        const known = await soundOf(track)
        if (known.kind === 'none') return null
        let sound: Exclude<Sound, { kind: 'none' }> = known
        if (sound.kind === 'copy' && !this.p.transcode && track.codec && this.goesAsAac(track.codec)) sound = (await asAac(track)) ?? sound
        this.copied = sound.kind === 'copy' && !this.p.transcode && track.codec !== 'aac' ? track.codec : null
        this.transcodedSound = true
        if (this.p.transcode) {
            // hevc.js passes AAC through and nothing else: anything but AAC becomes AAC.
            if (sound.kind === 'copy' && track.codec === 'aac') {
                this.line = `HEVC converted to H.264 here, sound copied (AAC)`
                return {}
            }
            const channels = await aacEncoder(Math.min(2, track.numberOfChannels || 2))
            if (!channels) {
                this.transcodedSound = false
                return null
            }
            this.line = `HEVC converted to H.264 here, sound converted from ${codecName(track)} to AAC`
            return { codec: 'aac', numberOfChannels: channels, sampleRate: 48000, quality: QUALITY_HIGH, forceTranscode: true } as const
        }
        if (sound.kind === 'copy') {
            this.line = `Remuxed to MP4, sound copied (${codecName(track)})`
            return {}
        }
        this.line = `Remuxed to MP4, sound converted from ${codecName(track)} to ${sound.to.toUpperCase()}`
        return {
            codec: sound.to,
            numberOfChannels: sound.channels,
            sampleRate: 48000,
            quality: QUALITY_HIGH,
            forceTranscode: true,
        } as const
    }
}

const HEV1 = [0x68, 0x65, 0x76, 0x31]

/**
 * Names HEVC `hvc1` instead of `hev1` in the init segment: Safari refuses `hev1`. The two differ only
 * in whether parameter sets may also travel in the stream; a Matroska file always carries them in
 * its header (CodecPrivate), which is what `hvc1` promises.
 */
function relabelHevc(data: Uint8Array) {
    for (let i = 0; i + 4 <= data.length; i++) {
        if (data[i] === HEV1[0] && data[i + 1] === HEV1[1] && data[i + 2] === HEV1[2] && data[i + 3] === HEV1[3]) data[i + 2] = 0x63
    }
}

if (debug) (window as unknown as { probe: typeof probe }).probe = probe

/**
 * The key frame at or before `t` (the player's seconds), read from the file's index or clusters
 * by mediabunny; null when it cannot say within `budgetMs`. movi lands a software-decoded seek
 * there instead of decoding its way to the exact second.
 */
export function keyFrames(p: Probe, budgetMs = 2000): ((t: number) => Promise<number | null>) | null {
    if (!p.video) return null
    const sink = new EncodedPacketSink(p.video)
    return async (t) => {
        const key = sink.getKeyPacket(t + p.base, { metadataOnly: true }).then((k) => (k ? Math.max(0, k.timestamp - p.base) : null), () => null)
        return Promise.race([key, new Promise<null>((r) => setTimeout(() => r(null), budgetMs))])
    }
}

/** An AAC encoder for `channels`: the browser's, else mediabunny's in WebAssembly; the channels it takes, or null. */
async function aacEncoder(channels: number): Promise<number | null> {
    const config = { numberOfChannels: channels, sampleRate: 48000 }
    if (await aacOk(config)) return channels
    if (!aacRegistered) {
        const { registerAacEncoder } = await import('@mediabunny/aac-encoder')
        registerAacEncoder()
        aacRegistered = true
    }
    return (await aacOk(config)) ? channels : null
}

/**
 * Joins the MP4 writer's pieces into whole top-level boxes, as hevc.js takes them: ftyp with moov
 * as one, then each moof with its mdat.
 */
class Boxes {
    private pending = new Uint8Array(0)

    static isInit(data: Uint8Array): boolean {
        if (data.length < 8) return false
        const type = String.fromCharCode(data[4], data[5], data[6], data[7])
        return type === 'ftyp' || type === 'moov'
    }

    push(data: Uint8Array): Uint8Array[] {
        const joined = new Uint8Array(this.pending.length + data.length)
        joined.set(this.pending)
        joined.set(data, this.pending.length)
        const view = new DataView(joined.buffer)
        const out: Uint8Array[] = []
        let start = 0
        let at = 0
        while (at + 8 <= joined.length) {
            let size = view.getUint32(at)
            if (size === 1) {
                if (at + 16 > joined.length) break
                size = Number(view.getBigUint64(at + 8))
            }
            if (size < 8 || at + size > joined.length) break
            const type = String.fromCharCode(joined[at + 4], joined[at + 5], joined[at + 6], joined[at + 7])
            at += size
            if (type === 'moov' || type === 'mdat') {
                out.push(joined.slice(start, at))
                start = at
            }
        }
        this.pending = joined.slice(start)
        return out
    }
}

/** Where each track fragment's decode time (tfdt) sits in a moof, in track order. */
function tfdtAt(data: Uint8Array): number[] {
    const at: number[] = []
    const v = new DataView(data.buffer, data.byteOffset, data.byteLength)
    const walk = (from: number, to: number) => {
        for (let i = from; i + 8 <= to; ) {
            const size = v.getUint32(i)
            if (size < 8 || i + size > to) return
            const type = String.fromCharCode(data[i + 4], data[i + 5], data[i + 6], data[i + 7])
            if (type === 'moof' || type === 'traf') walk(i + 8, i + size)
            else if (type === 'tfdt') at.push(i)
            i += size
        }
    }
    walk(0, data.length)
    return at
}

function tfdts(data: Uint8Array): number[] {
    const v = new DataView(data.buffer, data.byteOffset, data.byteLength)
    return tfdtAt(data).map((i) => (data[i + 8] === 1 ? Number(v.getBigUint64(i + 12)) : v.getUint32(i + 12)))
}

/**
 * hevc.js numbers a worker's fragments by counting them, not from their own decode times, so with
 * several workers each would start where the run did. The run's first fragment is taken as it
 * comes; every later one is placed as far after it as its input was after the first input.
 */
function placeTimes(out: Uint8Array, input: number[], first: { in: number[]; out: number[] } | null) {
    const at = tfdtAt(out)
    const v = new DataView(out.buffer, out.byteOffset, out.byteLength)
    const read = (i: number) => (out[i + 8] === 1 ? Number(v.getBigUint64(i + 12)) : v.getUint32(i + 12))
    if (!first) return at.length === input.length ? { in: input, out: at.map(read) } : null
    if (at.length !== input.length || first.in.length !== input.length) return first
    at.forEach((i, k) => {
        const t = Math.max(0, first.out[k] + (input[k] - first.in[k]))
        if (out[i + 8] === 1) v.setBigUint64(i + 12, BigInt(t))
        else v.setUint32(i + 12, t)
    })
    return first
}

