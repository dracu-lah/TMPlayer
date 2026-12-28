import { test } from 'node:test'
import assert from 'node:assert/strict'
import { addWindow, choiceOf, decodeFigures, emptyFigures, encodeFigures, factsOf, fastModeLines, figuresFor, judgeWindow, resolveFast, screenOf, watchDone, weakFacts, type Figures } from './fast.ts'

test('facts: 2 GB or less, or two cores or less; nothing said is not weak', () => {
    for (const weak of [{ memoryGb: 0.5 }, { memoryGb: 2 }, { cores: 1 }, { cores: 2 }, { memoryGb: 8, cores: 2 }]) assert.equal(weakFacts(weak), true, JSON.stringify(weak))
    for (const fine of [{}, { memoryGb: 4 }, { cores: 4 }, { memoryGb: 0 }, { cores: 0 }, { cores: -1 }, { memoryGb: NaN }, { memoryGb: '2' }, { cores: null }]) assert.equal(weakFacts(fine), false, JSON.stringify(fine))
})

test("the person's own choice wins, then Full by hand, then the facts, then the measuring", () => {
    const of = (choice: 'automatic' | 'on' | 'off', weak: boolean, slow: boolean, effects?: string) => resolveFast(choice, weak, slow, effects)
    assert.deepEqual(of('on', false, false, 'full'), { on: true, reason: 'hand' })
    assert.deepEqual(of('off', true, true), { on: false, reason: 'hand' })
    assert.deepEqual(of('automatic', true, true, 'full'), { on: false, reason: 'full-by-hand' })
    assert.deepEqual(of('automatic', true, true, ''), { on: true, reason: 'memory' })
    assert.deepEqual(of('automatic', false, true, 'subtle'), { on: true, reason: 'slow-frames' })
    assert.deepEqual(of('automatic', false, false), { on: false, reason: 'none' })
})

test('a stored word that is not a choice reads as Automatic', () => {
    for (const bad of [null, undefined, '', 'yes', 1, {}]) assert.equal(choiceOf(bad), 'automatic')
    assert.equal(choiceOf('on'), 'on')
    assert.equal(choiceOf('off'), 'off')
})

test('late is over twice the window own median, so 30 frames a second is not slow', () => {
    const half = new Array(300).fill(33)
    assert.deepEqual(judgeWindow(half, false), { late: 0, p90: 33, slow: false })
    const janky = [...new Array(260).fill(16), ...new Array(40).fill(50)]
    assert.deepEqual(judgeWindow(janky, false), { late: 40, p90: 50, slow: true })
    assert.equal(judgeWindow([...new Array(270).fill(16), ...new Array(30).fill(50)], false).slow, false)
    // A television is judged by its 90th percentile alone.
    assert.equal(judgeWindow(new Array(60).fill(80), true).slow, true)
    assert.equal(judgeWindow(new Array(60).fill(40), true).slow, false)
})

const add = (f: Figures, slow: boolean, start: number) => addWindow(f, 'home', { frames: 300, late: slow ? 60 : 3, p90: 40, slow }, start)

test('slow needs three of the last four windows from two starts, and is then kept', () => {
    let f = figuresFor(emptyFigures(), '1.0', false)
    for (let i = 0; i < 4; i++) f = add(f, true, 1)
    assert.equal(f.verdict, 'measuring', 'one start only')
    f = add(f, true, 2)
    assert.equal(f.verdict, 'slow')
    for (let i = 0; i < 6; i++) f = add(f, false, 3)
    assert.equal(f.verdict, 'slow', 'no flip back')
    assert.equal(figuresFor(f, '2.0', false).verdict, 'slow', 'kept across versions')
    assert.equal(figuresFor(f, '1.0', true).verdict, 'slow')
})

test('fine after four windows, and measured again with the next version', () => {
    let f = figuresFor(emptyFigures(), '1.0', false)
    for (const slow of [true, false, false, false]) f = add(f, slow, 1)
    assert.equal(f.verdict, 'fine')
    assert.equal(watchDone(f), true)
    assert.equal(figuresFor(f, '1.0', false), f)
    const next = figuresFor(f, '1.1', false)
    assert.equal(next.verdict, 'measuring')
    assert.equal(watchDone(next), false)
})

test('with Fast mode on the windows are for the logs: never a verdict', () => {
    let f = figuresFor(emptyFigures(), '1.0', true)
    for (let i = 0; i < 4; i++) f = add(f, true, i)
    assert.equal(f.verdict, 'measuring')
    assert.equal(watchDone(f), true)
})

test('stored figures: garbage is an empty sheet, a bad entry is left out', () => {
    for (const bad of [null, '', '{', '[]', 'null', '7', '{"windows":5,"screens":"x"}', 'x'.repeat(100_000)]) assert.deepEqual(decodeFigures(bad), emptyFigures(), String(bad).slice(0, 20))
    const half = decodeFigures(JSON.stringify({ version: '1', verdict: 'sideways', windows: [null, { slow: 'yes' }, { slow: true, start: 4 }], screens: [{ name: 'a chat' }, { name: 'home', frames: 300, late: 301, p90: 4, windows: 1 }] }))
    assert.deepEqual(half.windows, [{ slow: true, start: 4 }])
    assert.deepEqual(half.screens, [])
    assert.equal(half.verdict, 'measuring')
    const f = add(figuresFor(emptyFigures(), '1.0', false), true, 9)
    assert.deepEqual(decodeFigures(encodeFigures(f)), f)
})

test('screens are our own words, never a name from the address', () => {
    assert.equal(screenOf('/'), 'home')
    assert.equal(screenOf('/chat/-100123'), 'chat')
    assert.equal(screenOf('/settings/appearance'), 'settings')
    assert.equal(screenOf('/My%20holiday'), 'other')
})

test('the two lines of Send logs, in the words core writes', () => {
    const lines = fastModeLines({ on: true, reason: 'memory' }, 'automatic', { memoryGb: 2, cores: 4 }, 'full', emptyFigures())
    assert.deepEqual(lines, ['Fast mode: on, chosen=automatic, reason=memory, facts=2GB/4cores, animations=full', 'Late frames while moving: not measured (first day, no scrolling)'])
    let f = figuresFor(emptyFigures(), '1.2.0', false)
    f = addWindow(f, 'home', { frames: 100, late: 14, p90: 41, slow: true }, 1)
    f = addWindow(f, 'chats', { frames: 100, late: 9, p90: 33, slow: false }, 1)
    assert.equal(fastModeLines({ on: false, reason: 'none' }, 'automatic', {}, '', f)[1], 'Late frames while moving: home 14% p90 41ms (1 windows), chats 9% p90 33ms (1); version 1.2.0, fast=off')
})

test('a 120 Hz screen dropping to 60 is not late', () => {
    const dropped = [...new Array(200).fill(8.3), ...new Array(100).fill(16.7)]
    assert.equal(judgeWindow(dropped, false).late, 0)
    assert.equal(judgeWindow([...new Array(250).fill(8.3), ...new Array(50).fill(50)], false).slow, true)
})

test('Apple WebKit may say two cores for any device, so cores are no fact there', () => {
    const iphone = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1'
    const ipad = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15'
    for (const userAgent of [iphone, ipad]) assert.equal(weakFacts(factsOf({ userAgent, hardwareConcurrency: 2 })), false, userAgent)
    const chromeOnMac = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36'
    const tizen = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.0) AppleWebKit/537.36 (KHTML, like Gecko) Version/5.0 TV Safari/537.36'
    for (const userAgent of [chromeOnMac, tizen, '']) assert.equal(weakFacts(factsOf({ userAgent, hardwareConcurrency: 2 })), true, userAgent)
})
