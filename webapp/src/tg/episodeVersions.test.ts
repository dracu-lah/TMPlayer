// Issue #43 on the web over the real rules (core's WebRules, built by `pnpm rules`): the quality
// versions of an episode, their order and labels (the apps' EpisodeVersions), the chip's count, the
// version a row plays by the viewer's remembered choice, the ungrouped list, the watched marks that
// reach every version, and garbage in every place.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules, Video } from '../rules'
import { furthest, labelOf, MAX_VERSIONS, playing, rowsOf, siblingsOf, versionCount, versionsOf, watchedAny, wholeEpisode } from './episodeVersions.ts'
import type { EpisodeRef, VideoItem } from './types'

core.provideCatalog('en', readFileSync(new URL('../../../core/src/commonMain/resources/i18n/en.json', import.meta.url), 'utf8'))
const r = core as unknown as Rules

const CHAT = -1005
function video(messageId: number, fileName: string, o: { size?: number; duration?: number; chat?: number } = {}): Video {
    const v = r.video({
        chatId: o.chat ?? CHAT, messageId, kind: 'document', fileName, mimeType: 'video/x-matroska', caption: null,
        size: o.size ?? 900_000_000 + messageId, duration: o.duration ?? 2_700, width: 0, height: 0,
        date: 1_700_000_000 + messageId, topicId: 0, albumId: null, canBeSaved: true, selfDestructs: false, withheld: false,
    })
    assert.ok(v, fileName)
    return v
}
const itemOf = (v: Video): VideoItem => ({ chatId: v.chatId, messageId: v.messageId, duration: v.duration, size: v.size, title: v.title }) as unknown as VideoItem

function maps(...videos: Video[]) {
    return { videos: new Map(videos.map((v) => [v.id, v])), items: new Map(videos.map((v) => [v.id, itemOf(v)])) }
}

const HD = video(1, 'Harbour.Notes.S01E01.1080p.WEB-DL.x265.mkv', { size: 1_800_000_000 })
const SD = video(2, 'Harbour.Notes.S01E01.720p.WEB-DL.x264.mkv', { size: 700_000_000 })
const UHD = video(3, 'Harbour.Notes.S01E01.2160p.HDR.mkv', { size: 6_000_000_000 })

test('versions are best first with the apps\' labels, whatever order the copies come in', () => {
    const { videos, items } = maps(HD, SD, UHD)
    const out = versionsOf(r, videos, items, { copies: [SD.id, HD.id, UHD.id] })
    assert.deepEqual(out.map((v) => v.label), ['4K  ·  HDR', '1080p', '720p'])
    assert.deepEqual(out.map((v) => v.item.messageId), [3, 1, 2])
    assert.equal(versionCount(out), 3)
    assert.equal(labelOf(out, out[1]!.item), '1080p')
})

test('the same bitrate rule as the apps: height first, then bitrate, then size', () => {
    const slow = video(4, 'Harbour.Notes.S01E01.1080p.mkv', { size: 1_000_000_000, duration: 2_700 })
    const dense = video(5, 'Harbour.Notes.S01E01.1080p.REMUX.mkv', { size: 1_000_000_000, duration: 2_000 })
    const big = video(6, 'Harbour.Notes.S01E01.1080p.WEB.mkv', { size: 4_000_000_000, duration: 2_700 })
    const { videos, items } = maps(slow, dense, big, SD)
    const out = versionsOf(r, videos, items, { copies: [slow.id, dense.id, big.id, SD.id] })
    assert.deepEqual(out.map((v) => v.item.messageId), [6, 5, 4, 2])
})

test('one file, none, a missing one and the same file twice are no versions', () => {
    const { videos, items } = maps(HD, SD)
    assert.deepEqual(versionsOf(r, videos, items, { copies: [] }), [])
    assert.deepEqual(versionsOf(r, videos, items, { copies: [HD.id] }), [])
    assert.deepEqual(versionsOf(r, videos, items, { copies: [HD.id, '9:99'] }), [])
    assert.deepEqual(versionsOf(r, videos, items, { copies: [HD.id, HD.id] }), [])
    assert.equal(versionCount(undefined), 1)
    assert.equal(versionCount([]), 1)
})

test('a dub is listed but not counted by the chip', () => {
    const tamil = video(7, 'Harbour.Notes.S01E01.Tamil.1080p.mkv', { size: 1_100_000_000 })
    const { videos, items } = maps(HD, SD, tamil)
    const out = versionsOf(r, videos, items, { copies: [HD.id, SD.id, tamil.id] })
    assert.equal(out.length, 3)
    assert.equal(out.at(-1)!.otherLanguage, true)
    assert.equal(versionCount(out), 2)
})

test('garbage: wrong types, a throwing rule, an absurd list, hostile names', () => {
    const { videos, items } = maps(HD, SD)
    const bad = ['x', 5, null, undefined, {}, [], 'x'.repeat(100_000)] as unknown[]
    for (const copies of bad) assert.doesNotThrow(() => versionsOf(r, videos, items, { copies: copies as string[] }))
    assert.deepEqual(versionsOf({ episodeVersions: () => { throw new Error('boom') } }, videos, items, { copies: [HD.id, SD.id] }), [])
    assert.deepEqual(versionsOf({ episodeVersions: () => 'nope' as never }, videos, items, { copies: [HD.id, SD.id] }), [])
    assert.deepEqual(versionsOf({ episodeVersions: () => [null, 3, { id: 7 }, { id: HD.id, label: 9 }] as never }, videos, items, { copies: [HD.id, SD.id] }), [])
    const hostile = [video(10, 'ح'.repeat(3_000) + '.S01E01.mkv'), video(11, '💥'.repeat(500) + '.S01E01.1080p.mkv'), video(12, '\u0000\u0000')]
    const h = maps(...hostile)
    assert.doesNotThrow(() => versionsOf(r, h.videos, h.items, { copies: hostile.map((v) => v.id) }))
    // Thousands of copies are cut at the limit, and stay quick.
    const many = Array.from({ length: 5_000 }, (_, i) => video(100 + i, `Harbour.Notes.S01E01.${i % 2 ? 720 : 1080}p.${i}.mkv`))
    const all = maps(...many)
    const t0 = Date.now()
    const out = versionsOf(r, all.videos, all.items, { copies: many.map((v) => v.id) })
    assert.ok(out.length <= MAX_VERSIONS)
    assert.ok(Date.now() - t0 < 5_000)
})

function episode(...vs: Video[]): EpisodeRef {
    const { videos, items } = maps(...vs)
    const versions = versionsOf(r, videos, items, { copies: vs.map((v) => v.id) })
    return { code: 'S01E01', name: null, item: itemOf(vs[0]!), versions }
}

test('the row plays the version the viewer chose, else the listed file; a gone choice falls through', () => {
    const e = episode(HD, SD)
    const key = (v: Video) => `${v.chatId}:${v.messageId}`
    assert.equal(playing(e, []).messageId, 1)
    assert.equal(playing(e, [key(SD)]).messageId, 2)
    // Newest choice first.
    assert.equal(playing(e, [key(HD), key(SD)]).messageId, 1)
    assert.equal(playing(e, ['9:99', key(SD)]).messageId, 2)
    assert.equal(playing(e, ['9:99', 'x', '']).messageId, 1)
    assert.equal(playing({ item: e.item, versions: [] }, [key(SD)]).messageId, 1)
    assert.equal(playing({ item: e.item, versions: undefined as never }, [key(SD)]).messageId, 1)
})

test('ungrouped, every version is a row of its own with its label, and no chip', () => {
    const e = episode(HD, SD)
    const single = { code: 'S01E02', name: null, item: itemOf(UHD), versions: [] } as EpisodeRef
    const grouped = rowsOf([e, single], true)
    assert.equal(grouped.length, 2)
    const rows = rowsOf([e, single], false)
    assert.deepEqual(rows.map((x) => x.item.messageId), [1, 2, 3])
    assert.ok(rows.every((x) => versionCount(x.versions) === 1))
    assert.equal(labelOf(rows[0]!.versions, rows[0]!.item), '1080p')
    assert.equal(labelOf(rows[1]!.versions, rows[1]!.item), '720p')
    // Nothing to ungroup: the same rows.
    assert.deepEqual(rowsOf([single], false), [single])
    assert.deepEqual(rowsOf([], false), [])
})

test('an episode is watched, and shows its furthest place, in any version; marks and siblings reach all of them', () => {
    const e = episode(HD, SD)
    const seen = new Set([`${CHAT}:2`])
    assert.equal(watchedAny(e, seen), true)
    assert.equal(watchedAny(e, new Set()), false)
    assert.equal(wholeEpisode(e).length, 2)
    assert.equal(furthest(e, (v) => (v.messageId === 2 ? 0.4 : undefined)), 0.4)
    assert.equal(furthest(e, () => NaN), undefined)
    assert.equal(furthest(e, () => undefined), undefined)
    const info = { seasons: [{ episodes: [e] }] }
    assert.deepEqual(siblingsOf(info, { chatId: CHAT, messageId: 1 }).map((v) => v.messageId), [2])
    assert.deepEqual(siblingsOf(info, { chatId: CHAT, messageId: 2 }).map((v) => v.messageId), [1])
    assert.deepEqual(siblingsOf(info, { chatId: CHAT, messageId: 9 }), [])
    assert.deepEqual(siblingsOf(null, { chatId: CHAT, messageId: 1 }), [])
    assert.deepEqual(siblingsOf({ seasons: [{ episodes: [{ item: e.item } as never] }] }, { chatId: CHAT, messageId: 1 }), [])
})

test('a place carries between versions only within 1.5 per cent or 20 seconds', () => {
    assert.equal(r.episodeCarry(600_000, 2_700, 2_710), 600_000)
    assert.equal(r.episodeCarry(600_000, 2_700, 2_742), null)
    assert.equal(r.episodeCarry(100_000, 600, 620), 100_000)
    assert.equal(r.episodeCarry(100_000, 600, 621), null)
    assert.equal(r.episodeCarry(0, 2_700, 2_700), null)
    assert.equal(r.episodeCarry(600_000, 0, 2_700), null)
    assert.equal(r.episodeCarry(NaN, 2_700, 2_700), null)
})
