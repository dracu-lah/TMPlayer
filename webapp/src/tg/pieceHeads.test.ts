import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readFileSync } from 'node:fs'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules, Video } from '../rules'
import { keepHeads, readHeads } from './pieceHeads.ts'

core.provideCatalog('en', readFileSync(new URL('../../../core/src/commonMain/resources/i18n/en.json', import.meta.url), 'utf8'))
const r = core as unknown as Rules

const MKV = Uint8Array.from([0x1a, 0x45, 0xdf, 0xa3, 0x93, 0x42, 0x82, 0x88, 0x6d, 0x61])
const BYTES = Uint8Array.from({ length: 16 }, (_, i) => i + 1)

let next = 0
/** An upload of parts, all one size but the smaller last, sent as documents (no length). */
function upload(name: string, sizes = [2_000_000_000, 700_000_000]): Video[] {
    return sizes.map((size, i) => {
        const messageId = ++next
        return r.video({
            chatId: -5, messageId, kind: 'document', fileName: `${name}.part00${i + 1}.mkv`, mimeType: 'video/x-matroska', caption: null,
            size, duration: 0, width: 0, height: 0, date: 1000 + messageId, topicId: 0, albumId: null, canBeSaved: true, selfDestructs: false, withheld: false,
        })!
    })
}

const tiles = (videos: Video[]) => r.shelf(videos, 'Newest', 0, r.sizeLimits().ceiling, [], []).tiles

/** Whole videos are one card whose parts play one after another, as in the apps: none of their bytes joined. */
function assertWhole(videos: Video[]) {
    const [tile, ...rest] = tiles(videos)
    assert.equal(rest.length, 0)
    assert.equal(tile.pieces.length, 0)
    assert.deepEqual(tile.parts, videos.map((v) => v.id))
}

/** A reader answering `head` for every file, and the ids it was asked. */
function reader(head: Uint8Array | null | Error) {
    const asked: string[] = []
    const read = async (v: Video) => {
        asked.push(v.id)
        if (head instanceof Error) throw head
        return head
    }
    return { asked, read }
}

test('a later part that opens as a video keeps the files apart, after one read', async () => {
    r.clearPieceHeads()
    const videos = upload('Lake Walk')
    assert.equal(tiles(videos).length, 1)
    const { asked, read } = reader(MKV)
    await readHeads(r, videos, read)
    assert.deepEqual(asked, [videos[1].id])
    assertWhole(videos)
    assert.equal(r.wholePartsCount(), 1)
    await readHeads(r, videos, read)
    assert.equal(asked.length, 1)
})

test('byte pieces stay one card', async () => {
    r.clearPieceHeads()
    const videos = upload('River Walk')
    await readHeads(r, videos, reader(BYTES).read)
    const [tile, ...rest] = tiles(videos)
    assert.equal(rest.length, 0)
    assert.equal(tile.pieces.length, 2)
})

test('an unread, failed or silent head joins as before', async () => {
    for (const read of [reader(null).read, reader(new Error('FLOOD_WAIT')).read, () => new Promise<null>(() => {})]) {
        r.clearPieceHeads()
        const videos = upload('Hill Walk')
        await readHeads(r, videos, read, 20)
        assert.equal(tiles(videos)[0].pieces.length, 2)
    }
})

test('a failed read is asked again when the line returns', async () => {
    r.clearPieceHeads()
    const videos = upload('Cave Walk')
    let down = true
    await readHeads(r, videos, async () => (down ? null : MKV))
    down = false
    r.pieceHeadsLineBack()
    await new Promise((resolve) => setTimeout(resolve, 50))
    assertWhole(videos)
})

test('two uploads of one name each read a head of their own', async () => {
    r.clearPieceHeads()
    const first = upload('Sea Walk', [2_000_000_000, 700_000_000])
    const second = upload('Sea Walk', [1_500_000_000, 400_000_000])
    const { asked, read } = reader(BYTES)
    await readHeads(r, [...first, ...second], read)
    assert.deepEqual(asked.sort(), [first[1].id, second[1].id].sort())
})

test('the store is not opened before a list wants it', async () => {
    let opened = 0
    keepHeads(r, { read: async () => void opened++, write: async () => {} })
    assert.equal(opened, 0)
    await readHeads(r, [], async () => null)
    await readHeads(r, [], async () => null)
    assert.equal(opened, 1)
})

test('a stored answer spares the read, and garbage in the store is skipped', async () => {
    r.clearPieceHeads()
    const videos = upload('Snow Walk')
    let kept = ''
    keepHeads(r, { read: async () => null, write: async (text) => void (kept = text) })
    await readHeads(r, videos, reader(MKV).read)
    await new Promise((resolve) => setTimeout(resolve, 20))
    assert.match(kept, / 1$/)

    const stored = kept
    for (const garbage of [{ a: 1 }, 'x'.repeat(200_000), '<script>\n-5:abc:1 1\n\u0000 9', 42]) {
        r.clearPieceHeads()
        keepHeads(r, { read: async () => garbage, write: async () => {} })
        await readHeads(r, [], async () => null)
        assert.equal(r.wholePartsCount(), 0)
    }

    r.clearPieceHeads()
    keepHeads(r, { read: async () => `nonsense\n${stored}`, write: async () => {} })
    const { asked, read } = reader(MKV)
    await readHeads(r, videos, read)
    assert.equal(asked.length, 0)
    assertWhole(videos)
})
