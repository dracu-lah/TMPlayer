import { test } from 'node:test'
import assert from 'node:assert/strict'
import { tagNotes } from './tagNotes.ts'

const keys = (facts: string[][]) => tagNotes(facts).map((n) => n.key.slice('detail.copy_tag_'.length) + ' ' + n.tag)

test('source first, then format, then colour, each once', () => {
    assert.deepEqual(keys([['4K', 'HEVC', 'HDR10', 'WEB-DL'], ['1080p', 'H.264', 'HDRip'], ['720p', 'HEVC', 'WEB-DL']]), [
        'web_dl WEB-DL', 'hdrip HDRip', 'hevc HEVC', 'h264 H.264', 'hdr HDR10',
    ])
})

test('no labels, no notes, and words no line knows are left out', () => {
    assert.deepEqual(tagNotes([]), [])
    assert.deepEqual(tagNotes([[], ['1080p', 'constructor', 'toString', '']]), [])
})
