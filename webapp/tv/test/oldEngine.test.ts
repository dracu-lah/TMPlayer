// tv/oldEngine.mjs: what it must catch, and the page's own sources, which fail here without a TV build.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync } from 'node:fs'
import { test } from 'node:test'
// @ts-expect-error a plain script with no types
import { oldEngineFaults, wasmFaults } from '../oldEngine.mjs'

test('catches what a 2020 TV cannot read', () => {
    const bad = [
        String.raw`const a = /\p{Extended_Pictographic}/u`,
        String.raw`const a = new RegExp('^\\p{Extended_Pictographic}', 'u')`,
        String.raw`const e = '\\p{Extended_Pictographic}'; const a = new RegExp(e, 'u')`,
        String.raw`const a = new RegExp(${'`'}(?:\\p{Extended_Pictographic})${'`'}, 'u')`,
        'const a = /x/d',
        "const a = new RegExp(x, 'v')",
        'a?.b',
        'a ?? b',
        'a ||= b',
        'class A { b = 1 }',
        'class A { #b() {} }',
        'class A { static {} }',
        'const a = 1_000',
        'await a',
        "export * as a from './b'",
        'const = ',
    ]
    for (const code of bad) assert.notDeepEqual(oldEngineFaults(code), [], code)
})

test('lets through what it can', () => {
    const good = [
        String.raw`const a = /(?<n>\p{L})(?<=a)./su`,
        'const a = async () => { for await (const b of c) await b }',
        "try { import('./a') } catch { import.meta.url }",
        'const a = { ...b, c: 1n, _1: "1_000" }',
    ]
    for (const code of good) assert.deepEqual(oldEngineFaults(code), [], code)
})

test('a wasm global that crosses the module', () => {
    // One i32 global, mutable, exported as "g".
    const module = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 6, 6, 1, 0x7f, 1, 0x41, 0, 0x0b, 7, 5, 1, 1, 0x67, 3, 0])
    assert.equal(wasmFaults(module).length, 1)
    assert.deepEqual(wasmFaults(module.slice(0, 8)), [])
})

test('a call_indirect written for reference types, which Chromium 91 to 95 refuses', () => {
    // () -> (), one table, one function: i32.const 0, call_indirect type 0 of table [table].
    const module = (table: number[]) => {
        const body = [0, 0x41, 0, 0x11, 0, ...table, 0x0b]
        return new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 4, 1, 0x60, 0, 0, 3, 2, 1, 0, 4, 4, 1, 0x70, 0, 1, 10, body.length + 2, 1, body.length, ...body])
    }
    assert.deepEqual(wasmFaults(module([0])), [])
    assert.equal(wasmFaults(module([0x80, 0x80, 0x80, 0x80, 0])).length, 1)
})

test('the worker in public/, which no build step lowers', () => {
    assert.deepEqual(oldEngineFaults(readFileSync(new URL('../../public/sw.js', import.meta.url), 'utf8')), [])
})

// Sources are TypeScript, so only the patterns are read: whatever \p{...} they write ends up in the build as written.
test("no Unicode property in the page's sources that a 2020 TV cannot read", () => {
    const src = new URL('../../src/', import.meta.url)
    const bad: string[] = []
    for (const file of readdirSync(src, { recursive: true, encoding: 'utf8' })) {
        if (!/\.(tsx?|mjs)$/.test(file) || /\.test\.|\.d\.m?ts$/.test(file)) continue
        for (const m of readFileSync(new URL(file, src), 'utf8').matchAll(/\\{1,2}[pP]\{[\w=]+\}/g)) {
            const property = m[0].replace(/^\\+/, '\\')
            if (oldEngineFaults(`/${property}/u`).length) bad.push(`${file}: ${property}`)
        }
    }
    assert.deepEqual(bad, [])
})
