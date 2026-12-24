// `node --test src/ui/dot.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { dot, factsLine } from './dot.ts'

test('right to left, each fact is one isolated run, so a number stays beside its unit', () => {
    assert.equal(factsLine(`Weekend Clips${dot}270 \u0645.\u0628`, true), `\u2068Weekend Clips\u2069${dot}\u2068270 \u0645.\u0628\u2069`)
})

test('left to right the line is left as it is', () => {
    assert.equal(factsLine(`Film Club${dot}270 MB`, false), `Film Club${dot}270 MB`)
})
