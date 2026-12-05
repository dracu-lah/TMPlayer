// Screenshots on a report (T3), the web side: the rules that keep a picture safe (types from the bytes, no
// EXIF or XMP, 2 MB, three at most), the ladder of tries, the picks, and the sending after the report.
// The structure walk is also checked against the log inbox's own (workers/log-inbox/src/shots.ts), so what
// the page lets through is what the Worker accepts. `node --test src/ui/shots.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
// The inbox's own checks, loaded by address so the web app's type check does not read the Worker's sources.
const worker = (await import(new URL('../../../workers/log-inbox/src/shots.ts', import.meta.url).href)) as {
    sniffImage: (b: Uint8Array) => { ext: string } | null
    inspectImage: (b: Uint8Array, t: { ext: string }) => string
}
import {
    MAX_SHOT_BYTES,
    MAX_SHOTS,
    MAX_SOURCE_BYTES,
    accept,
    addShots,
    check,
    decodable,
    fit,
    inspect,
    ladder,
    prepareShot,
    scaled,
    shotMemory,
    sniff,
    type Attempt,
    type Decoder,
    type Shot,
} from './shots.ts'
import {
    blankDraft,
    feedbackShotUrl,
    flush,
    makeReport,
    memoryDraftStore,
    parseReport,
    send,
    shotPoster,
    toJson,
    type Facts,
    type Outcome,
    type Poster,
    type ShotPoster,
} from './feedback.ts'

// ---- tiny but correctly built pictures ----

const bytes = (...parts: (number[] | string | Uint8Array)[]): Uint8Array => {
    const chunks = parts.map((p) => (typeof p === 'string' ? Uint8Array.from(p, (c) => c.charCodeAt(0)) : Uint8Array.from(p)))
    const out = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0))
    let at = 0
    for (const c of chunks) {
        out.set(c, at)
        at += c.length
    }
    return out
}
const be32 = (n: number) => [(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255]
const le32 = (n: number) => [n & 255, (n >>> 8) & 255, (n >>> 16) & 255, (n >>> 24) & 255]
const pngChunk = (type: string, data: number[] | string) => {
    const d = typeof data === 'string' ? [...data].map((c) => c.charCodeAt(0)) : data
    return bytes(be32(d.length), type, d, [0, 0, 0, 0])
}
const PNG_SIG = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]
const png = (n = 0, ...extra: Uint8Array[]) =>
    bytes(PNG_SIG, pngChunk('IHDR', [0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0]), ...extra, pngChunk('IDAT', new Array(3 + n).fill(1)), pngChunk('IEND', []))
const jpegSegment = (marker: number, data: number[] | string) => {
    const d = typeof data === 'string' ? [...data].map((c) => c.charCodeAt(0)) : data
    return bytes([0xff, marker], [(d.length + 2) >> 8, (d.length + 2) & 255], d)
}
const jpeg = (...extra: Uint8Array[]) =>
    bytes([0xff, 0xd8], jpegSegment(0xe0, 'JFIF\0\x01\x01\0\0\x01\0\x01\0\0'), ...extra, jpegSegment(0xda, [1, 1, 0, 0, 63, 0]), [1, 2, 3], [0xff, 0xd9])
const webpChunk = (type: string, data: number[]) => bytes(type, le32(data.length), data, data.length % 2 ? [0] : [])
const webp = (...extra: Uint8Array[]) => {
    const body = bytes('WEBP', webpChunk('VP8L', [1, 2, 3, 4]), ...extra)
    return bytes('RIFF', le32(body.length), body)
}
const shot = (n = 0): Shot => ({ bytes: png(n), type: 'png' })

const exifJpeg = jpeg(jpegSegment(0xe1, 'Exif\0\0MM\0*GPSLatitude'))
const xmpJpeg = jpeg(jpegSegment(0xe1, 'http://ns.adobe.com/xap/1.0/\0<x:xmpmeta/>'))
const iptcJpeg = jpeg(jpegSegment(0xed, 'Photoshop 3.0\0'))
const exifPng = png(0, pngChunk('eXIf', [0x4d, 0x4d, 0, 0x2a]))
const xmpPng = png(0, pngChunk('iTXt', 'XML:com.adobe.xmp\0\0\0\0\0<x:xmpmeta/>'))
const exifWebp = webp(webpChunk('EXIF', [0x4d, 0x4d, 0, 0x2a]))
const xmpWebp = webp(webpChunk('XMP ', [60, 120]))

test('the type is told from the bytes, never from a name', () => {
    assert.equal(sniff(png()), 'png')
    assert.equal(sniff(jpeg()), 'jpeg')
    assert.equal(sniff(webp()), 'webp')
    for (const other of ['GIF89a....', "<svg xmlns='x'/>", 'MZ\x90\0', 'RIFF\x04\0\0\0WAVE', '']) assert.equal(sniff(bytes(other)), null, other)
})

test('a clean picture passes and one with EXIF, XMP or IPTC does not, in each type', () => {
    for (const clean of [png(), jpeg(), webp()]) assert.equal(check(clean), null)
    for (const dirty of [exifJpeg, xmpJpeg, iptcJpeg, exifPng, xmpPng, exifWebp, xmpWebp]) {
        assert.equal(check(dirty), 'has_metadata')
        assert.equal(accept(dirty), null)
    }
    // A comment or a text chunk is not location data.
    assert.equal(check(jpeg(jpegSegment(0xfe, 'a comment'))), null)
    assert.equal(check(png(0, pngChunk('tEXt', 'Title\0hi'))), null)
})

test('over two megabytes, not a picture, cut short and mis-built are each refused', () => {
    assert.equal(check(png(MAX_SHOT_BYTES)), 'too_large')
    assert.equal(check(png(MAX_SHOT_BYTES - png().length)), null)
    assert.equal(check(bytes('hello')), 'not_an_image')
    assert.equal(check(new Uint8Array(0)), 'not_an_image')
    const whole = png()
    assert.equal(check(whole.slice(0, whole.length - 5)), 'not_an_image')
    assert.equal(check(webp().slice(0, webp().length - 3)), 'not_an_image')
    assert.equal(check(jpeg().slice(0, 12)), 'not_an_image')
    assert.equal(check(bytes(PNG_SIG, be32(0xffffffff), 'IHDR', [1, 2, 3])), 'not_an_image')
})

test('garbage and cut files never throw, and the page and the inbox agree on every one', () => {
    let seed = 7
    const next = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff)
    const heads = [PNG_SIG, [0xff, 0xd8, 0xff, 0xe1], [82, 73, 70, 70, 0, 0, 0, 0, 87, 69, 66, 80]]
    const samples: Uint8Array[] = [png(), jpeg(), webp(), exifJpeg, xmpJpeg, iptcJpeg, exifPng, xmpPng, exifWebp, xmpWebp]
    for (let i = 0; i < 400; i++) {
        const junk = new Uint8Array(16 + (next() % 400))
        for (let j = 0; j < junk.length; j++) junk[j] = next() & 255
        if (i % 2 === 0) junk.set(heads[i % 3])
        samples.push(junk)
    }
    for (const whole of [png(), jpeg(), webp(), exifJpeg, exifPng, exifWebp]) for (let cut = 0; cut < whole.length; cut++) samples.push(whole.slice(0, cut))
    for (const sample of samples) {
        const mine = sniff(sample)
        const theirs = worker.sniffImage(sample)
        assert.equal(mine === null, theirs === null)
        if (mine && theirs) assert.equal(inspect(sample, mine), worker.inspectImage(sample, theirs))
        check(sample)
    }
})

test('the ladder starts lossless for a screenshot and skips to JPEG for a photo, smaller each time', () => {
    assert.deepEqual(ladder(false)[0], { maxSide: 1920, format: 'png', quality: 1 })
    const photo = ladder(true)
    assert.equal(photo[0].format, 'jpeg')
    for (let i = 1; i < photo.length; i++) {
        assert.ok(photo[i].maxSide <= photo[i - 1].maxSide)
        assert.ok(photo[i].maxSide < photo[i - 1].maxSide || photo[i].quality <= photo[i - 1].quality)
    }
    assert.ok(photo.every((a) => a.maxSide <= 1920))
})

test('sizes only shrink, keep their shape and are never zero', () => {
    assert.deepEqual(scaled(3840, 2160, 1920), [1920, 1080])
    assert.deepEqual(scaled(2160, 3840, 1920), [1080, 1920])
    assert.deepEqual(scaled(800, 600, 1920), [800, 600])
    assert.deepEqual(scaled(1_000_000, 500, 1920), [1920, 1])
    assert.deepEqual(scaled(0, -4, 1920), [1, 1])
    assert.deepEqual(scaled(NaN, 5, 1920), [1, 1])
    assert.equal(decodable(8000, 6000), true)
    assert.equal(decodable(40_000, 40_000), false)
    assert.equal(decodable(0, 10), false)
})

test('fit takes the first attempt that is small enough and safe, and null when none is', async () => {
    const tried: Attempt[] = []
    const got = await fit(false, async (a) => {
        tried.push(a)
        // The PNG is too big, the first JPEG carries EXIF (a browser that kept it), the second is clean.
        return tried.length === 1 ? png(MAX_SHOT_BYTES) : tried.length === 2 ? exifJpeg : jpeg()
    })
    assert.equal(got?.type, 'jpeg')
    assert.equal(tried.length, 3)
    assert.equal(await fit(true, async () => png(MAX_SHOT_BYTES)), null)
    // An encoder that throws or answers nothing is skipped, not fatal.
    assert.equal(await fit(true, async () => { throw new Error('canvas') }), null)
    assert.equal(await fit(true, async () => null), null)
})

/** A decoder with no browser: a picture of [w] by [h] that writes whatever the test says. */
const fake = (w: number, h: number, write: (w: number, h: number, format: 'png' | 'jpeg', quality: number) => Uint8Array | null): { decoder: Decoder; closed: () => boolean; drew: [number, number][] } => {
    let closed = false
    const drew: [number, number][] = []
    return {
        decoder: {
            decode: async () => ({
                width: w,
                height: h,
                write: async (rw, rh, format, quality) => (drew.push([rw, rh]), write(rw, rh, format, quality)),
                close: () => void (closed = true),
            }),
        },
        closed: () => closed,
        drew,
    }
}
const blob = (size: number, type = 'image/png') => new Blob([new Uint8Array(size)], { type })

test('a chosen picture is drawn again at most 1920 wide and the new file is what is kept', async () => {
    const f = fake(4000, 2500, (_w, _h, format) => (format === 'png' ? png(5) : jpeg()))
    const got = await prepareShot(blob(100), f.decoder)
    assert.equal(got?.type, 'png')
    assert.deepEqual(f.drew[0], [1920, 1200])
    assert.equal(f.closed(), true)
})

test('a photo goes straight to JPEG, a PNG too big for the cap falls to JPEG', async () => {
    const photo = fake(800, 600, (_w, _h, format) => (format === 'png' ? png(MAX_SHOT_BYTES) : jpeg()))
    assert.equal((await prepareShot(blob(100, 'image/jpeg'), photo.decoder))?.type, 'jpeg')
    const shotty = fake(800, 600, (_w, _h, format) => (format === 'png' ? png(MAX_SHOT_BYTES) : jpeg()))
    assert.equal((await prepareShot(blob(100, 'image/png'), shotty.decoder))?.type, 'jpeg')
    assert.equal(shotty.drew.length, 2)
})

test('what cannot be decoded, is huge, empty or too big to read is null, and the browser is let go', async () => {
    assert.equal(await prepareShot(blob(0), fake(10, 10, () => png()).decoder), null)
    assert.equal(await prepareShot(blob(100), { decode: async () => null }), null)
    assert.equal(await prepareShot(blob(100), { decode: async () => { throw new Error('boom') } }), null)
    const bomb = fake(40_000, 40_000, () => png())
    assert.equal(await prepareShot(blob(100), bomb.decoder), null)
    assert.equal(bomb.closed(), true)
    assert.equal(bomb.drew.length, 0)
    assert.equal(await prepareShot({ size: MAX_SOURCE_BYTES + 1, type: 'image/png' } as Blob, fake(10, 10, () => png()).decoder), null)
    // Every try written with metadata, or nothing, is no picture.
    assert.equal(await prepareShot(blob(100), fake(10, 10, () => exifJpeg).decoder), null)
    assert.equal(await prepareShot(blob(100), fake(10, 10, () => null).decoder), null)
})

test('picks are added in order; the same picture twice is one, a fourth is refused, a bad one is said', () => {
    let state = addShots([], [shot(0), shot(0), shot(1)])
    assert.equal(state.list.length, 2)
    assert.equal(state.note, null)
    state = addShots(state.list, [shot(2), shot(3)])
    assert.equal(state.list.length, MAX_SHOTS)
    assert.equal(state.note, 'too_many')
    assert.equal(addShots([], [null]).note, 'unreadable')
    assert.equal(addShots([], [{ bytes: bytes('hello'), type: 'png' }]).note, 'unreadable')
    assert.equal(addShots([], [{ bytes: exifJpeg, type: 'jpeg' }]).note, 'unreadable')
    assert.equal(addShots([], [{ bytes: png(MAX_SHOT_BYTES), type: 'png' }]).note, 'too_large')
    assert.equal(addShots([], [{ bytes: exifJpeg, type: 'jpeg' }]).list.length, 0)
})

// ---- sending ----

const FACTS: Facts = { version: 'web', platform: 'Web', device: 'Safari 17 on iPhone', language: 'en' }
const CODE = 'FB-7K3Q-M4XP'
const sent: Outcome = { kind: 'sent', code: CODE, duplicate: false }

function recorders(shotAnswers: Outcome[] = []) {
    const events: string[] = []
    const posted: string[] = []
    const post: Poster = async (json) => {
        events.push('report')
        posted.push(json)
        return sent
    }
    const postShot: ShotPoster = async (_id, n) => {
        events.push(`shot${n}`)
        return shotAnswers.shift() ?? sent
    }
    return { events, posted, post, postShot }
}

test('the report counts its pictures, a report without any is the same as before, and nonsense counts as none', () => {
    const id = '0123456789abcdef0123456789abcdef'
    for (const n of [1, 2, 3]) assert.equal(parseReport(toJson(makeReport(id, 'problem', 'x', null, FACTS, null, n)!))?.shots, n)
    assert.ok(!toJson(makeReport(id, 'problem', 'x', null, FACTS)!).includes('shots'))
    assert.equal(makeReport(id, 'problem', 'x', null, FACTS, null, 9)!.shots, 3)
    assert.equal(makeReport(id, 'problem', 'x', null, FACTS, null, -2)!.shots, 0)
    assert.equal(makeReport(id, 'problem', 'x', null, FACTS, null, 1.5)!.shots, 0)
    for (const bad of ['"2"', '1.5', '-1', 'null', '[]', '{}', '1e30']) {
        assert.equal(parseReport(toJson(makeReport(id, 'problem', 'x', null, FACTS)!).replace('"v":1', `"v":1,"shots":${bad}`))?.shots, 0, bad)
    }
})

test('Send files the report first, then each picture in order under the draft id, and leaves nothing behind', async () => {
    const r = recorders()
    const store = memoryDraftStore()
    const d = { ...blankDraft(), message: 'It froze.' }
    shotMemory.set(d.id, [shot(0), shot(1), shot(2)])
    const step = await send(d, FACTS, r.post, store, [shot(0), shot(1), shot(2)], r.postShot)
    assert.deepEqual(step, { step: 'sent', code: CODE, duplicate: false, shotsSent: 3, shotsMissed: 0 })
    assert.deepEqual(r.events, ['report', 'shot1', 'shot2', 'shot3'])
    assert.equal(parseReport(r.posted[0])?.shots, 3)
    assert.equal(store.draft, null)
    assert.equal(shotMemory.get(d.id).length, 0)
})

test('a report with no pictures is one request, exactly as before', async () => {
    const r = recorders()
    const step = await send({ ...blankDraft(), message: 'x' }, FACTS, r.post, memoryDraftStore())
    assert.equal(step.step, 'sent')
    assert.deepEqual(r.events, ['report'])
    assert.ok(!r.posted[0].includes('shots'))
})

test('pictures are not announced when the page cannot send them', async () => {
    const r = recorders()
    await send({ ...blankDraft(), message: 'x' }, FACTS, r.post, memoryDraftStore(), [shot()], null)
    assert.ok(!r.posted[0].includes('shots'))
    assert.deepEqual(r.events, ['report'])
})

test('the line dropping between pictures keeps the report filed, and the next try sends only the rest', async () => {
    const r = recorders([sent, { kind: 'offline' }])
    const store = memoryDraftStore()
    const d = { ...blankDraft(), message: 'It froze.' }
    const list = [shot(0), shot(1), shot(2)]
    const first = await send(d, FACTS, r.post, store, list, r.postShot)
    assert.equal(first.step, 'queued')
    if (first.step !== 'queued') return
    assert.equal(first.draft.filed, CODE)
    assert.equal(first.draft.shotsDone, 1)
    assert.equal(parseReport(first.draft.pending ?? '')?.shots, 3)
    assert.equal(store.draft?.shotsDone, 1)
    const second = await send(first.draft, FACTS, r.post, store, list, r.postShot)
    assert.deepEqual(second, { step: 'sent', code: CODE, duplicate: false, shotsSent: 3, shotsMissed: 0 })
    // The report went once; pictures 1 and 2 once each besides the one that failed.
    assert.deepEqual(r.events, ['report', 'shot1', 'shot2', 'shot2', 'shot3'])
    assert.equal(store.draft, null)
})

test("the inbox's limit on a picture waits and says how long", async () => {
    const r = recorders([{ kind: 'slow', seconds: 60 }])
    const step = await send({ ...blankDraft(), message: 'x' }, FACTS, r.post, memoryDraftStore(), [shot()], r.postShot)
    assert.equal(step.step === 'queued' ? step.wait : -1, 60)
})

test('an inbox that does not know pictures (an older worker) takes the report; the result says the pictures did not go', async () => {
    const r = recorders([{ kind: 'failed', status: 404 }, { kind: 'failed', status: 404 }])
    const store = memoryDraftStore()
    const step = await send({ ...blankDraft(), message: 'x' }, FACTS, r.post, store, [shot(0), shot(1)], r.postShot)
    assert.deepEqual(step, { step: 'sent', code: CODE, duplicate: false, shotsSent: 0, shotsMissed: 2 })
    assert.equal(store.draft, null)
})

test('one picture refused for good and the others taken is counted both ways', async () => {
    const r = recorders([sent, { kind: 'failed', status: 400 }, sent])
    const step = await send({ ...blankDraft(), message: 'x' }, FACTS, r.post, memoryDraftStore(), [shot(0), shot(1), shot(2)], r.postShot)
    assert.deepEqual(step, { step: 'sent', code: CODE, duplicate: false, shotsSent: 2, shotsMissed: 1 })
})

test('a report the inbox refuses sends no picture, and one that is offline sends none yet', async () => {
    const refused: Poster = async () => ({ kind: 'failed', status: 400 })
    const r = recorders()
    const step = await send({ ...blankDraft(), message: 'x' }, FACTS, refused, memoryDraftStore(), [shot()], r.postShot)
    assert.equal(step.step, 'refused')
    const offline: Poster = async () => ({ kind: 'offline' })
    const again = await send({ ...blankDraft(), message: 'x' }, FACTS, offline, memoryDraftStore(), [shot()], r.postShot)
    assert.equal(again.step, 'queued')
    assert.deepEqual(r.events, [])
})

test('the background retry sends a waiting report with the pictures the page still holds, and without a count when it holds none', async () => {
    const r = recorders()
    const store = memoryDraftStore()
    const d = { ...blankDraft(), message: 'x' }
    // Offline first: queued with its pictures, as the form leaves it.
    const offline: Poster = async () => ({ kind: 'offline' })
    const list = [shot(0), shot(1)]
    shotMemory.set(d.id, list)
    await send(d, FACTS, offline, store, list, r.postShot)
    assert.equal(parseReport(store.draft?.pending ?? '')?.shots, 2)
    assert.equal(await flush(r.post, store, r.postShot), true)
    assert.deepEqual(r.events, ['report', 'shot1', 'shot2'])
    assert.equal(store.draft, null)
    // A page opened since holds none: the report goes without announcing pictures that will not come.
    const r2 = recorders()
    const store2 = memoryDraftStore()
    const d2 = { ...blankDraft(), message: 'y' }
    shotMemory.set(d2.id, [shot(0)])
    await send(d2, FACTS, offline, store2, [shot(0)], r2.postShot)
    shotMemory.clear()
    assert.equal(await flush(r2.post, store2, r2.postShot), true)
    assert.equal(parseReport(r2.posted[0])?.shots, 0)
    assert.deepEqual(r2.events, ['report'])
})

test('the background retry clears a filed report whose pictures are gone, and leaves one that is still waiting', async () => {
    const r = recorders()
    const store = memoryDraftStore({ ...blankDraft(), message: 'x', filed: CODE, shotsDone: 1 })
    shotMemory.clear()
    assert.equal(await flush(r.post, store, r.postShot), true)
    assert.equal(store.draft, null)
    assert.deepEqual(r.events, [])
    const slow = recorders([{ kind: 'offline' }])
    const d = { ...blankDraft(), message: 'x', filed: CODE }
    const store2 = memoryDraftStore(d)
    shotMemory.set(d.id, [shot()])
    assert.equal(await flush(slow.post, store2, slow.postShot), false)
    assert.equal(store2.draft?.filed, CODE)
})

test('changing the draft after a try draws a new id and forgets what was filed', async () => {
    const { edited } = await import('./feedback.ts')
    const was = { ...blankDraft(), message: 'x', filed: CODE, shotsDone: 2, shotsMissed: 1 }
    const next = edited(was, { ...was, message: 'y' })
    assert.notEqual(next.id, was.id)
    assert.equal(next.filed, null)
    assert.equal(next.shotsDone, 0)
    assert.equal(next.shotsMissed, 0)
})

test('a stored draft with a filed code, a done count or a missed count that is nonsense falls back', async () => {
    const { decodeDraft, encodeDraft } = await import('./feedback.ts')
    const id = '0123456789abcdef0123456789abcdef'
    const text = JSON.stringify({ kind: 'problem', message: 'x', contact: '', id, filed: 'not a code', shotsDone: 99, shotsMissed: -5 })
    const d = decodeDraft(text)!
    assert.equal(d.filed, null)
    assert.equal(d.shotsDone, MAX_SHOTS)
    assert.equal(d.shotsMissed, 0)
    const round = decodeDraft(encodeDraft({ ...blankDraft(), id, message: 'x', filed: CODE, shotsDone: 2, shotsMissed: 1 }))!
    assert.deepEqual([round.filed, round.shotsDone, round.shotsMissed], [CODE, 2, 1])
    for (const junk of ['{"shotsDone":"2"}', '{"shotsDone":1.5}', '{"filed":5}', '{"shotsMissed":null}']) assert.doesNotThrow(() => decodeDraft(junk))
})

// ---- the poster ----

test('the picture route is built from the build address and refuses anything odd', () => {
    const id = '0123456789abcdef0123456789abcdef'
    assert.equal(feedbackShotUrl('https://h.example/v1/report', id, 2), `https://h.example/v1/feedback/image?id=${id}&n=2`)
    assert.equal(feedbackShotUrl('', id, 1), null)
    assert.equal(feedbackShotUrl('http://h.example/v1/report', id, 1), null)
    assert.equal(feedbackShotUrl('https://h.example/v1/report', id, 0), null)
    assert.equal(feedbackShotUrl('https://h.example/v1/report', id, 4), null)
    assert.equal(feedbackShotUrl('https://h.example/v1/report', '../x', 1), null)
})

test('the poster sends the picture with its own type, no cookies, no referrer, and a lost connection is offline', async () => {
    const calls: { url: string; init: RequestInit }[] = []
    const fetcher = (async (url: string, init: RequestInit) => {
        calls.push({ url, init })
        return new Response(JSON.stringify({ code: CODE, n: 1, duplicate: false }), { status: 201 })
    }) as unknown as typeof fetch
    const id = '0123456789abcdef0123456789abcdef'
    const post = shotPoster('https://h.example/v1/report', fetcher, 1000, () => true)
    assert.deepEqual(await post(id, 1, { bytes: jpeg(), type: 'jpeg' }), { kind: 'sent', code: CODE, duplicate: false })
    assert.equal(calls[0].url, `https://h.example/v1/feedback/image?id=${id}&n=1`)
    const headers = calls[0].init.headers as Record<string, string>
    assert.equal(headers['Content-Type'], 'image/jpeg')
    assert.equal(calls[0].init.credentials, 'omit')
    assert.equal(calls[0].init.referrerPolicy, 'no-referrer')
    assert.equal(calls[0].init.redirect, 'error')
    // Offline, a throwing fetch and a bad picture.
    assert.deepEqual(await shotPoster('https://h.example/v1/report', fetcher, 1000, () => false)(id, 1, shot()), { kind: 'offline' })
    const throwing = (async () => { throw new TypeError('network') }) as unknown as typeof fetch
    assert.deepEqual(await shotPoster('https://h.example/v1/report', throwing, 1000, () => true)(id, 1, shot()), { kind: 'offline' })
    assert.deepEqual(await post(id, 1, { bytes: exifJpeg, type: 'jpeg' }), { kind: 'failed', status: 400 })
    assert.deepEqual(await shotPoster('', fetcher)(id, 1, shot()), { kind: 'failed', status: 400 })
    assert.equal(calls.length, 1)
})
