// The page draws Edit Home before (and without) the rules, which live in the worker, so homeOrder.ts
// keeps its own releasesOn; here it is held to core's over the plan's Default table.
import assert from 'node:assert/strict'
import { existsSync } from 'node:fs'
import { test } from 'node:test'
import { releasesOn } from './homeOrder.ts'

const rules = new URL('../rules/core/tmplayer-rules.mjs', import.meta.url)

test('releasesOn answers as core does', { skip: !process.env.CI && !existsSync(rules) && 'pnpm rules first' }, async () => {
    const core = await import(rules.href)
    const orders = ['', 'continue,recent', 'new-releases,recent', 'continue,new-releases', 'garbage!!', ' ,, ', 'recent']
    for (const said of ['', 'on', 'off']) for (const order of orders) for (const recent of [true, false]) assert.equal(releasesOn(said, order, recent), core.homeReleasesOn(said, order, recent), JSON.stringify([said, order, recent]))
})
