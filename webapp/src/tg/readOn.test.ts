// Reading on for the next episode (NE3), over the real rules (core's WebRules, `pnpm rules`).
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules, Video } from '../rules'
import { readOn, type ReadOn } from './readOn.ts'

core.provideCatalog('en', readFileSync(new URL('../../../core/src/commonMain/resources/i18n/en.json', import.meta.url), 'utf8'))
const r = core as unknown as Rules

function video(messageId: number, fileName: string): Video {
    const v = r.video({
        chatId: -1005, messageId, kind: 'document', fileName, mimeType: 'video/x-matroska', caption: null,
        size: 900_000_000 + messageId, duration: 2_700, width: 0, height: 0,
        date: 1_700_000_000 + messageId, topicId: 0, albumId: null, canBeSaved: true, selfDestructs: false, withheld: false,
    })
    assert.ok(v, fileName)
    return v
}

const e08 = video(1, 'Harbour Notes 4X08.mkv')
const e09 = video(2, 'Harbour Notes 4x09.mkv')
const e10 = video(3, 'Harbour Notes 4X10.mkv')
const dotted = video(4, 'Harbour.Notes.4X10.mkv')
const e11 = video(5, 'Harbour Notes 4X11.mkv')

/** A chat of which `loaded` is on screen: a search finds only the spelling asked for, `rest` comes a page at a time. */
function chat(loaded: Video[], searched: Video[] = [], rest: Video[][] = [], failing = false) {
    const videos = [...loaded]
    const asked: string[] = []
    let open = true
    const from: ReadOn = {
        videos: () => videos,
        search: async (query) => {
            asked.push(query)
            if (failing) throw new Error('FLOOD_WAIT_30')
            videos.push(...searched.filter((v) => !videos.includes(v) && v.fileName.toLowerCase().includes(query.toLowerCase())))
        },
        more: async () => {
            asked.push('page')
            const page = rest.shift()
            if (!page) return false
            videos.push(...page)
            return true
        },
        open: () => open,
    }
    return { from, asked, videos, close: () => (open = false) }
}

const nextOf = (c: ReturnType<typeof chat>) => r.steps(e09, c.videos).next?.id

test('a next episode on the second page is read for', async () => {
    const c = chat([e08, e09], [], [[video(9, 'Unrelated.mkv')], [e10]])
    await readOn(r, e09, c.from, 4)
    assert.equal(nextOf(c), e10.id)
    assert.equal(c.asked.filter((q) => q === 'page').length, 2)
})

test('one found only by the dotted spelling, though a later one is already loaded', async () => {
    const c = chat([e08, e09, e11], [dotted])
    await readOn(r, e09, c.from, 4)
    assert.equal(nextOf(c), dotted.id)
    assert.deepEqual(c.asked, ['Harbour Notes', 'harbour_notes', 'harbour.notes'])
})

test('a failure ends the reading and keeps what is loaded, and the next open works', async () => {
    const bad = chat([e08, e09], [e10], [[e11]], true)
    await readOn(r, e09, bad.from, 4)
    assert.deepEqual(bad.asked, ['Harbour Notes'])
    assert.equal(bad.videos.length, 2)
    const good = chat([e08, e09], [e10])
    await readOn(r, e09, good.from, 4)
    assert.equal(nextOf(good), e10.id)
})

test('nothing is asked when the next one is known, or for a video that is no episode', async () => {
    const known = chat([e09, e10])
    await readOn(r, e09, known.from, 4)
    const film = video(20, 'Quiet.Harbour.2021.1080p.mkv')
    const none = chat([film])
    await readOn(r, film, none.from, 4)
    assert.deepEqual([...known.asked, ...none.asked], [])
})

test('no next episode at all ends after the capped reads, and a closed page asks nothing more', async () => {
    const c = chat([e08, e09], [], Array.from({ length: 30 }, (_, i) => [video(100 + i, 'Unrelated.mkv')]))
    await readOn(r, e09, c.from, 4)
    assert.equal(c.asked.length, 3 + 4)
    const closed = chat([e08, e09], [e10])
    closed.close()
    await readOn(r, e09, closed.from, 4)
    assert.deepEqual(closed.asked, [])
})
