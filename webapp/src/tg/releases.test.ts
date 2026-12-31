import assert from 'node:assert/strict'
import { test } from 'node:test'
import { heldFromReleases, noteListed, releaseAsks } from './releases.ts'
import type { VideoItem } from './types'

const item = (messageId: number, sensitive?: boolean) => ({ chatId: 1, messageId, ...(sensitive ? { sensitive } : {}) }) as VideoItem

test('an 18+ video stays out of New releases past the capped list, and so does an unknown one', () => {
    const items = new Map<string, VideoItem>([['old', item(0, true)]])
    for (let i = 1; i <= 3_001; i++) items.set(`v${i}`, item(i))
    noteListed(items)
    assert.ok(!releaseAsks().some((v) => v.messageId === 0), 'the cap has dropped the oldest')
    assert.deepEqual(heldFromReleases([{ id: 'old' }, { id: 'v1' }, { id: 'v3001' }, { id: 'never-listed' }], items), ['old', 'never-listed'])
})
