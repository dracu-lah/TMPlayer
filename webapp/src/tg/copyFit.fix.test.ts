import assert from 'node:assert/strict'
import { test } from 'node:test'
import { cleanContext, correctionLines } from './copyFit.ts'

test('a join and a split made on another device reach the grouping, and garbage does not', () => {
    const ctx = cleanContext({ apart: ['-1005:2'], fixed: [{ id: '-1005:1', lines: 'same=-1005:1' }, { id: '-1005:2', lines: 'same=-1005:1' }, { id: 'x', lines: 'separate' }, { id: '-1005:3', lines: 'wrong' }, 7, null] })
    assert.deepEqual(correctionLines(ctx, () => ''), { ids: ['-1005:1', '-1005:2'], texts: ['same=-1005:1', 'same=-1005:1\nseparate'] })
})
