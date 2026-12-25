// Which sync files are downloaded: only one whose size Telegram states and is within the limit.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import type { TelegramClient } from '@mtcute/web'
import { isReadableSize, readFiles } from './syncfile.ts'

test('a file of unknown, zero, negative, absurd or too large a size is not downloaded', () => {
    for (const bad of [undefined, null, 0, -1, NaN, Infinity, 2 * 1024 * 1024 + 1, 2 ** 40]) assert.equal(isReadableSize(bad), false, String(bad))
    for (const ok of [1, 663, 2 * 1024 * 1024]) assert.equal(isReadableSize(ok), true, String(ok))
})

test("a search that fails is no answer for Home's look, and an empty one for a sync", async () => {
    const tg = { searchMessages: () => Promise.reject(new Error('flood')), getHistory: async () => [] } as unknown as TelegramClient
    assert.deepEqual(await readFiles(tg, 0), [])
    await assert.rejects(readFiles(tg, 0, true))
})
