// Home's one look for another device's file: a failed read is no answer, never "no file".
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { emptyDoc, encode } from './format.ts'
import { lookForFile, type SyncFile } from './run.ts'

const look = (files: () => Promise<SyncFile[]>) => lookForFile({ account: 1, now: () => 1_800_000_000_000, transport: { files, write: async () => ({ id: 1 }), remove: async () => {} } })

test('a failed search or download keeps nothing', async () => {
    assert.equal(await look(() => Promise.reject(new Error('flood'))), null)
    const { bytes } = await encode({ ...emptyDoc(1), updatedAt: 1 })
    const good = { id: 1, date: 1, bytes: bytes.slice().buffer as ArrayBuffer }
    assert.equal(await look(async () => [good, { id: 2, date: 2, bytes: null, failed: 'download' }]), null)
    assert.deepEqual(await look(async () => [good]), { found: true, chats: null })
    assert.deepEqual(await look(async () => []), { found: false, chats: null })
})
