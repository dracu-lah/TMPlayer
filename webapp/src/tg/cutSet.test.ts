import assert from 'node:assert/strict'
import { test } from 'node:test'
import { cutSet, type CutChat } from './cutSet.ts'

interface File {
    id: string
    size: number
    part: number
}

/** A RAR5 volume's first bytes saying it is part `n`. */
const header = (n: number) => Uint8Array.from([0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00, 0, 0, 0, 0, ...(n === 1 ? [3, 1, 0, 1] : [4, 1, 0, 3, n - 1])])

const f = (id: string, part: number, size: number): File => ({ id, part, size })

/** The chat's pages, newest first. */
function chat(pages: File[][], fail = false): CutChat<File> {
    let read = 1
    return {
        files: () => pages.slice(0, read).flat(),
        done: () => read >= pages.length,
        more: async () => void read++,
        head: async (file) => {
            if (fail) throw new Error('FLOOD_WAIT')
            return header(file.part)
        },
    }
}

test('parts over two pages are one set', async () => {
    const a1 = f('a1', 1, 20)
    const set = await cutSet(a1, chat([[a1, f('a2', 2, 20)], [f('a3', 3, 7)]]))
    assert.deepEqual([...set!.keys()].sort(), [1, 2, 3])
})

test('an older page that claims a number again ends it', async () => {
    const a1 = f('a1', 1, 20)
    assert.equal(await cutSet(a1, chat([[a1, f('b2', 2, 7)], [f('a2', 2, 20), f('a3', 3, 6), f('b1', 1, 20)]])), null)
})

test('a chat that cannot be read joins nothing and does not throw', async () => {
    const a1 = f('a1', 1, 20)
    assert.equal(await cutSet(a1, chat([[a1, f('a2', 2, 7)]], true)), null)
})

test('heads that never answer end in time', async () => {
    const a1 = f('a1', 1, 20)
    const stuck = { ...chat([[a1]]), head: () => new Promise<null>(() => {}) }
    assert.equal(await cutSet(a1, stuck, 20), null)
})
