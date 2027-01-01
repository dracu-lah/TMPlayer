// Reading on for the next episode (NE3), over the real rules (core's WebRules, `pnpm rules`).
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules, Video } from '../rules'
import { fillShow, readOn, type FillShow, type ReadOn } from './readOn.ts'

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

const show = Array.from({ length: 28 }, (_, i) => video(200 + i, `Quiet.Hills.2026.S01E${String(i + 1).padStart(2, '0')}.1080p.IQIYI.WEB-DL.AAC.H.264-GRP.mkv`))

/** A chat holding `all`, of which `loaded` is read; a search finds the words of the query, `size` a page. */
function buried(loaded: Video[], all: Video[], size = 100, failing = false) {
    const videos = [...loaded]
    const asked: string[] = []
    let open = true
    const from: FillShow = {
        videos: () => videos,
        search: (query) => {
            const words = query.toLowerCase().split(/[ ._]+/)
            const found = all.filter((v) => words.every((w) => v.fileName.toLowerCase().includes(w)))
            let at = 0
            return async () => {
                asked.push(query)
                if (failing) throw new Error('FLOOD_WAIT_30')
                const page = found.slice(at, (at += size))
                videos.push(...page.filter((v) => !videos.includes(v)))
                return { ids: page.map((v) => v.id), more: at < found.length }
            }
        },
        open: () => open,
    }
    const seasons = () => (r.steps(loaded[0]!, videos).series?.seasons ?? []).map((s) => s.episodes.length)
    return { from, asked, seasons, close: () => (open = false) }
}

test("an old episode standing alone gets its show's season, from E01 alone or E01 and E02", async () => {
    for (const loaded of [show.slice(0, 1), show.slice(0, 2)]) {
        const c = buried(loaded, show)
        assert.deepEqual(await fillShow(r, loaded[0]!, c.from, 10), { added: true, failed: false, complete: true })
        assert.deepEqual(c.seasons(), [28])
        assert.deepEqual(c.asked, ['Quiet Hills'])
    }
})

test('a second page of results is read, and the pages are bounded', async () => {
    const c = buried(show.slice(0, 1), show, 10)
    await fillShow(r, show[0]!, c.from, 10)
    assert.deepEqual(c.seasons(), [28])
    assert.equal(c.asked.length, 3)
    const capped = buried(show.slice(0, 1), show, 2)
    await fillShow(r, show[0]!, capped.from, 4)
    assert.equal(capped.asked.length, 4)
})

test('dotted files are found by their release spelling when the typed name finds nothing', async () => {
    const c = buried(show.slice(0, 1), show)
    const typed = c.from.search
    c.from.search = (query) => (query.includes(' ') ? async () => (c.asked.push(query), { ids: [], more: false }) : typed(query))
    await fillShow(r, show[0]!, c.from, 10)
    assert.deepEqual(c.seasons(), [28])
    assert.equal(c.asked.length, 2)
})

test('a single episode costs one search, a film none', async () => {
    const lone = buried(show.slice(0, 1), show.slice(0, 1))
    await fillShow(r, show[0]!, lone.from, 10)
    assert.deepEqual(lone.asked, ['Quiet Hills'])
    const film = video(300, 'Quiet.Harbour.2021.1080p.mkv')
    const none = buried([film], [film])
    await fillShow(r, film, none.from, 10)
    assert.deepEqual(none.asked, [])
})

test('a flood wait ends it after one ask, and a closed page asks nothing', async () => {
    const bad = buried(show.slice(0, 1), show, 100, true)
    assert.deepEqual(await fillShow(r, show[0]!, bad.from, 10), { added: false, failed: true, complete: false })
    assert.equal(bad.asked.length, 1)
    const closed = buried(show.slice(0, 1), show)
    closed.close()
    assert.equal((await fillShow(r, show[0]!, closed.from, 10)).complete, false)
    assert.deepEqual(closed.asked, [])
})

test('garbage names do not throw', async () => {
    for (const name of ['S01E01.mkv', '...S99E999999....mkv', '(((.S01E01.mkv', '\u0000\u202e S01E01 %$*.mkv', `${'x.'.repeat(500)}S01E01.mkv`]) {
        const v = video(400, name)
        await fillShow(r, v, buried([v], [v]).from, 10)
    }
})
