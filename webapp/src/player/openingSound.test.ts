// node --test: the libav engines' opening sound and their stream languages, and the wake lock on a failure.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import type { MediaFile } from '../stream/reader.ts'
import { openingSound, type SoundTrack } from './engines.ts'
import { readHeader } from './libav.ts'
import { CanvasEngine } from './libavcanvas.ts'
import type { LibAV } from './libavload.ts'

type Sound = SoundTrack & { decodable: boolean }
const sound = (languageCode: string, decodable = true) => ({ languageCode, decodable }) as Sound

const open = (sounds: Sound[]) => {
    const set: Sound[] = []
    return { sounds, set, setAudio: async (s: Sound) => s.decodable && !!set.push(s) }
}
const wants = (language: string) => async (list: readonly Sound[]) => list.find((s) => s.languageCode === language) ?? null

test('the wanted language is switched to, and one that cannot be decoded leaves the first that can', async () => {
    const e = open([sound('eng'), sound('hin')])
    assert.equal(await openingSound(e, null, wants('hin')), e.sounds[1])
    assert.deepEqual(e.set, [e.sounds[1]])
    const mute = open([sound('eng', false), sound('fre'), sound('hin', false)])
    assert.equal(await openingSound(mute, null, wants('hin')), mute.sounds[1])
    assert.deepEqual(mute.set, [])
})

test('a sound picked by hand wins over the wanted language', async () => {
    const e = open([sound('eng'), sound('hin')])
    assert.equal(await openingSound(e, 0, wants('hin')), e.sounds[0])
    assert.deepEqual(e.set, [])
    assert.equal(await openingSound(e, 1, wants('eng')), e.sounds[1])
})

test('readHeader gives each sound its stream language', async () => {
    const stream = (index: number, codec_type: number, metadata?: Record<string, string>) => ({ index, codec_type, codec_id: index, codecpar: index, time_base_num: 1, time_base_den: 1000, duration: 1, metadata })
    const none = async () => 0
    const L = new Proxy(
        {
            AVMEDIA_TYPE_VIDEO: 0,
            AVMEDIA_TYPE_AUDIO: 1,
            ff_init_demuxer_file: async () => [1, [stream(0, 0), stream(1, 1, { language: 'hin' }), stream(2, 1, { title: 'English' })]],
            avcodec_get_name: async (id: number) => (id ? 'ac3' : 'mpeg4'),
            ff_copyout_codecpar: async () => ({ width: 64, height: 48, channels: 2 }),
        } as Record<string, unknown>,
        { get: (own, name: string) => (name in own ? own[name] : name === 'then' ? undefined : none) },
    ) as unknown as LibAV
    const file = { key: 'two.mkv', size: 1, read: async () => new Uint8Array(1) } as unknown as MediaFile
    const h = await readHeader(L, file, 'Matroska', 1, { error: null })
    assert.deepEqual(h.sounds.map((s) => s.languageCode), ['hin', 'und'])
})

test('a canvas that fails lets the screen sleep before the page hears of it', async () => {
    const proto = CanvasEngine.prototype as unknown as Record<'step' | 'restart', (this: unknown, t?: number) => void>
    const heard: string[] = []
    const screen = { set: (on: boolean) => void heard.push(`screen:${on}`) }
    const ev = { onError: () => void heard.push('error') }
    proto.step.call({ ring: { length: 0 }, eof: true, shownOnce: false, seekingTo: null, startAt: 0, screen, ev })
    assert.deepEqual(heard.splice(0), ['screen:false', 'error'])
    const engine = {
        gen: 0,
        paused: false,
        destroyed: false,
        running: Promise.resolve(),
        clock: { set() {}, setRate() {} },
        timeline: { reset() {} },
        ring: { clear() {} },
        canvas: { style: {} },
        wake() {},
        stopSources() {},
        holdClock() {},
        run: async () => {
            throw new Error('broken stream')
        },
        screen,
        ev,
    }
    proto.restart.call(engine, 0)
    await engine.running
    assert.deepEqual(heard, ['screen:false', 'error'])
})
