import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { dolbyMemory, keepNativeOff, rememberDolby, watchPicture } from './dolbywatch.ts'

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))

/** A video whose clock runs 1 s on every tick of the watch (5 ms here). */
function video(width: number, decoded: number | null, runs = true) {
    const v = {
        paused: false,
        seeking: false,
        ended: false,
        videoWidth: width,
        at: 0,
        get currentTime() {
            return runs ? (this.at += 1) : this.at
        },
        buffered: { length: 1, start: () => 0, end: () => 1e9 },
        getVideoPlaybackQuality: decoded === null ? undefined : () => ({ totalVideoFrames: decoded }),
    }
    return v as typeof v & HTMLVideoElement
}

async function verdict(v: HTMLVideoElement, sizeOnly = false) {
    const seen: string[] = []
    const stop = watchPicture(v, { none: (why) => seen.push(why), picture: () => seen.push('picture') }, sizeOnly, 5)
    await sleep(80)
    stop()
    return seen
}

test('one verdict: the picture, or none while the clock runs', async () => {
    assert.deepEqual(await verdict(video(1920, 30)), ['picture'])
    assert.deepEqual(await verdict(video(1920, null)), ['picture'])
    assert.deepEqual(await verdict(video(0, 0)), ['no video size'])
    assert.deepEqual(await verdict(video(1920, 0)), ['no decoded frames'])
    assert.deepEqual(await verdict(video(1920, 0), true), ['picture'])
    assert.deepEqual(await verdict(video(0, 30), true), ['no video size'])
})

test('a paused video is not judged', async () => {
    const v = video(0, 0)
    v.paused = true
    assert.deepEqual(await verdict(v), [])
})

test('the memory is for one browser, and garbage in it is nothing', () => {
    const kept = new Map<string, string>()
    const s = { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v) }
    rememberDolby({ off: true }, s, 'one')
    rememberDolby({ blind: true }, s, 'one')
    assert.deepEqual(dolbyMemory(s, 'one'), { off: true, nativeOff: false, blind: true })
    assert.deepEqual(dolbyMemory(s, 'two'), {})
    for (const junk of ['', '{', 'null', '7', '[]', '{"off":true}']) {
        kept.set('tmplayer-dolby', junk)
        assert.deepEqual(dolbyMemory(s, 'one'), {})
    }
    const broken = { getItem: () => assert.fail('no'), setItem: () => assert.fail('no') }
    assert.deepEqual(dolbyMemory(broken, 'one'), {})
    rememberDolby({ off: true }, broken, 'one')
})

test('the browser\'s own player is given up only once the repack shows a picture', async () => {
    const after = async (v: HTMLVideoElement) => {
        const kept = new Map<string, string>()
        const s = { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, x: string) => void kept.set(k, x) }
        const stop = keepNativeOff(v, s, 'one', 5)
        assert.equal(dolbyMemory(s, 'one').nativeOff, undefined)
        await sleep(80)
        stop()
        return dolbyMemory(s, 'one').nativeOff === true
    }
    assert.equal(await after(video(0, 0)), false)
    assert.equal(await after(video(1920, 30)), true)
    const player = readFileSync(new URL('./Player.tsx', import.meta.url), 'utf8')
    assert.doesNotMatch(player, /rememberDolby\(\{ nativeOff/)
    assert.match(player, /keepNativeOff\(video\)/)
})
