import assert from 'node:assert/strict'
import { test } from 'node:test'
import { OwnFrames, type Grab, type SampledVideo } from './ownframes.ts'
import { faceOf, pickFrame } from './previewFrames.ts'

/** A video element that is only what the sampler reads: events, a few properties and the browser's frame callback. */
class FakeVideo extends EventTarget {
    currentTime = 0
    seeking = false
    readyState = 4
    videoWidth = 640
    videoHeight = 360
    frameCallbacks: Array<() => void> = []
    requestVideoFrameCallback = (cb: () => void) => this.frameCallbacks.push(cb)
}

const asVideo = (v: FakeVideo) => v as unknown as SampledVideo
let n = 0
const grab: Grab = async () => ({ url: `blob:frame-${++n}`, bytes: 1000 })
const settle = () => new Promise<void>((r) => setImmediate(r))

test('the first frame is drawn when the browser says a frame is up, not a second later', async () => {
    const v = new FakeVideo()
    let changed = 0
    const own = new OwnFrames(asVideo(v), () => changed++, grab)
    try {
        assert.equal(own.ring.size, 0)
        v.currentTime = 0.04
        v.frameCallbacks.shift()!()
        await settle()
        assert.equal(own.ring.size, 1)
        assert.equal(changed, 1)
        // The very first moment of the video already has a picture, so a card has one to show.
        assert.equal(own.ring.pick(0)?.exact, true)
    } finally {
        own.destroy()
    }
})

test('the frame callback asks again while no frame is kept (hidden, seeking or no picture yet)', async () => {
    const v = new FakeVideo()
    v.videoWidth = 0
    const own = new OwnFrames(asVideo(v), () => {}, grab)
    try {
        v.frameCallbacks.shift()!()
        await settle()
        assert.equal(own.ring.size, 0)
        assert.equal(v.frameCallbacks.length, 1, 'asked again')
        v.videoWidth = 640
        v.frameCallbacks.shift()!()
        await settle()
        assert.equal(own.ring.size, 1)
        assert.equal(v.frameCallbacks.length, 0, 'done once one is kept')
    } finally {
        own.destroy()
    }
})

test('a seek that lands, a pause and a moment with a frame already: one frame each slot, none while seeking', async () => {
    const v = new FakeVideo()
    const own = new OwnFrames(asVideo(v), () => {}, grab)
    try {
        v.currentTime = 30
        v.seeking = true
        v.dispatchEvent(new Event('seeked'))
        await settle()
        assert.equal(own.ring.size, 0, 'not while the seek is under way')
        v.seeking = false
        v.dispatchEvent(new Event('seeked'))
        await settle()
        assert.equal(own.ring.size, 1)
        v.currentTime = 31
        v.dispatchEvent(new Event('pause'))
        await settle()
        assert.equal(own.ring.size, 1, 'the same 3 s slot')
        v.currentTime = 35
        v.dispatchEvent(new Event('pause'))
        await settle()
        assert.equal(own.ring.size, 2)
    } finally {
        own.destroy()
    }
})

test('the card state follows the ring: time only while empty, nearest dimmed once one frame is kept, exact inside its step', async () => {
    const v = new FakeVideo()
    const own = new OwnFrames(asVideo(v), () => {}, grab)
    try {
        assert.equal(faceOf(pickFrame(40_000, 60_000, null, own.ring)), 'time')
        v.currentTime = 1
        v.dispatchEvent(new Event('loadeddata'))
        await settle()
        assert.equal(faceOf(pickFrame(40_000, 60_000, null, own.ring)), 'nearest')
        assert.equal(pickFrame(40_000, 60_000, null, own.ring)?.atMs, 0)
        assert.equal(faceOf(pickFrame(2_000, 60_000, null, own.ring)), 'exact')
    } finally {
        own.destroy()
    }
})

test('a grab that keeps failing stops the sampler, one that works afterwards is not needed', async () => {
    const v = new FakeVideo()
    const own = new OwnFrames(asVideo(v), () => {}, async () => null)
    try {
        for (const s of [0, 4, 8, 12]) {
            v.currentTime = s
            v.dispatchEvent(new Event('pause'))
            await settle()
        }
        assert.equal(own.ring.size, 0)
    } finally {
        own.destroy()
    }
})
