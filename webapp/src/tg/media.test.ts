import assert from 'node:assert/strict'
import { test } from 'node:test'
import type { Message } from '@mtcute/web'
import { rawOf, sensitiveOf, toItem } from './media.ts'

// TMPlayer plays videos only (user, 2026-11-16): music, voice messages and audio sent as a file
// never reach a list. Every chat, Home and search list on the web is built from rawOf (the rules
// then read a document's name and type) or toItem.

const message = (media: Record<string, unknown> | null, id = 1) => ({
    id,
    chat: { id: 7, raw: {} },
    raw: { _: 'message' },
    media,
    text: '',
    date: new Date(1_700_000_000_000),
    groupedId: null,
}) as unknown as Message

const video = { type: 'video', isRound: false, isAnimation: false, fileName: 'Holiday.mp4', mimeType: 'video/mp4', fileSize: 1000, duration: 60, width: 1280, height: 720 }

test('music and voice messages are never a video', () => {
    for (const type of ['audio', 'voice']) {
        const msg = message({ type, fileName: 'Track 01.mp3', mimeType: 'audio/mpeg', fileSize: 1000, duration: 200 })
        assert.equal(rawOf(msg, false), null, type)
        assert.equal(toItem(msg), null, type)
    }
})

test('audio sent as a file is never listed as a video', () => {
    for (const [fileName, mimeType] of [['Lecture 3.mp3', 'audio/mpeg'], ['Voice.ogg', 'audio/ogg'], ['Talk.m4a', 'audio/mp4'], ['Album.flac', 'audio/flac'], ['untitled', 'audio/mpeg']]) {
        assert.equal(toItem(message({ type: 'document', fileName, mimeType, fileSize: 1000 })), null, fileName)
    }
})

test('the control: a video is read', () => {
    assert.equal(rawOf(message(video), false)?.kind, 'video')
})

const playable = { ...video, uniqueFileId: 'u1', location: {}, dcId: 2, getThumbnail: () => null, thumbnails: [], attributes: [] }

// LG8: Telegram's 18+ mark is a "sensitive" restriction reason. It blurs; any other reason withholds.
const restricted = (reasons: { reason: string }[], chat: Record<string, unknown> = {}) => {
    const msg = message(playable) as unknown as { raw: Record<string, unknown>; chat: { raw: unknown } }
    msg.raw = { _: 'message', restrictionReason: reasons }
    msg.chat = { id: 7, raw: chat, displayName: 'Chat' } as never
    return msg as unknown as Message
}

test('a sensitive post is listed and marked 18+', () => {
    const msg = restricted([{ reason: 'sensitive' }])
    assert.equal(rawOf(msg, false)?.withheld, false)
    assert.equal(sensitiveOf(msg), true)
    assert.equal(toItem(msg)?.sensitive, true)
})

test('a sensitive chat marks its videos 18+', () => {
    const msg = restricted([], { restrictionReason: [{ reason: 'sensitive' }] })
    assert.equal(sensitiveOf(msg), true)
    assert.equal(toItem(msg)?.sensitive, true)
})

test('any other restriction still withholds the video', () => {
    for (const reasons of [[{ reason: 'copyright' }], [{ reason: 'sensitive' }, { reason: 'terms' }]]) {
        const msg = restricted(reasons)
        assert.equal(rawOf(msg, false)?.withheld, true)
        assert.equal(toItem(msg), null)
    }
})

test('a plain post and garbage restriction data are not 18+', () => {
    for (const reasons of [undefined, null, 'x', 5, {}, [null], [{}]]) {
        const msg = message(playable) as unknown as { raw: Record<string, unknown> }
        msg.raw = { _: 'message', restrictionReason: reasons }
        assert.equal(sensitiveOf(msg as unknown as Message), false, String(reasons))
    }
    assert.equal(toItem(message(playable))?.sensitive, undefined)
})

// A rich message and a poll carry their videos inside, not as the message's own media: the first
// one is listed like any other video (tg-edge-cases E6).
const rawDoc = (id: number, name = `Clip${id}.mp4`) => ({
    _: 'document', id, accessHash: id, fileReference: new Uint8Array(), dcId: 2, size: 1000, mimeType: 'video/mp4', date: 0,
    attributes: [{ _: 'documentAttributeVideo', duration: 60, w: 1280, h: 720 }, { _: 'documentAttributeFilename', fileName: name }],
})
const rawMedia = (id: number) => ({ _: 'messageMediaDocument', document: rawDoc(id) })
const video_ = (videoId: number) => ({ _: 'pageBlockVideo', videoId, caption: {} })

const rich = (blocks: unknown[], ids: number[], extra: Record<string, unknown> = {}) => {
    const msg = message(null) as unknown as { raw: unknown }
    msg.raw = { _: 'message', richMessage: { _: 'richMessage', blocks, photos: [], documents: ids.map((i) => rawDoc(i)) }, ...extra }
    return msg as unknown as Message
}

const poll = (attached: number | null, ...answers: (number | null)[]) => {
    const msg = message({ type: 'poll' }) as unknown as { raw: unknown }
    msg.raw = {
        _: 'message',
        media: {
            _: 'messageMediaPoll',
            poll: { _: 'poll', answers: answers.map((a) => ({ _: 'pollAnswer', ...(a ? { media: rawMedia(a) } : {}) })) },
            ...(attached ? { attachedMedia: rawMedia(attached) } : {}),
        },
    }
    return msg as unknown as Message
}

test("a rich message lists its first video, nested too", () => {
    assert.equal(rawOf(rich([video_(11), video_(12)], [12, 11]), false)?.fileName, 'Clip11.mp4')
    const nested = { _: 'pageBlockDetails', blocks: [{ _: 'pageBlockList', items: [{ _: 'pageListItemBlocks', blocks: [{ _: 'pageBlockCover', cover: video_(21) }] }] }] }
    assert.equal(rawOf(rich([nested, video_(22)], [21, 22]), false)?.fileName, 'Clip21.mp4')
    assert.equal(rawOf(rich([video_(11)], [11], { noforwards: true }), false)?.canBeSaved, false)
})

test("a poll lists the question's video, else an answer's", () => {
    assert.equal(rawOf(poll(41, 42), false)?.fileName, 'Clip41.mp4')
    assert.equal(rawOf(poll(null, null, 42, 43), false)?.fileName, 'Clip42.mp4')
    assert.equal(rawOf(poll(null, null), false), null)
})

test('a rich message with no video, a missing file, garbage or endless nesting is skipped', () => {
    let deep: unknown = video_(31)
    for (let i = 0; i < 5000; i++) deep = { _: 'pageBlockCollage', items: [deep] }
    for (const blocks of [[], [video_(99)], [null], ['x'], [{ _: 'pageBlockCollage', items: 5 }], [deep]]) {
        assert.equal(rawOf(rich(blocks, [31]), false), null)
    }
    assert.equal(rawOf(message({ type: 'something new' }), false), null)
})
