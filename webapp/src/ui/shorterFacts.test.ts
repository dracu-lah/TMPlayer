import { test } from 'node:test'
import assert from 'node:assert/strict'
import { shorterFacts } from './shorterFacts.ts'
import { dot } from './dot.ts'

test('a fact goes whole, the size before the length, and the last one stays', () => {
    assert.deepEqual(shorterFacts(['Clips', '1 MB', '1m'].join(dot), ['1 MB', '1m']), [`Clips${dot}1m`, 'Clips'])
    assert.deepEqual(shorterFacts('8.1 GB', ['8.1 GB']), [])
    assert.deepEqual(shorterFacts('', ['', 'x']), [])
})
