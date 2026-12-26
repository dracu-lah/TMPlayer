import { test } from 'node:test'
import assert from 'node:assert/strict'
import { showFacts } from './showFacts.ts'

const t = (key: string, args: Record<string, number>) => `${key} ${Object.values(args).join(' ')}`

test('a chat read to its start counts seasons and episodes, one not read counts a floor', () => {
    assert.equal(showFacts(3, 37, true, t), 'series.summary 3 37')
    assert.equal(showFacts(3, 37, false, t), 'series.episodes_so_far 37')
})
