// The chat's count and length line: the table of core's ChatTotalsTest (the apps), read through the
// page's own ICU subset and core's en.json, so the web says what the phone, the TV and the desktop say.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { PAGE_STRINGS } from '../../strings.config.ts'
import { format, formatsFor } from '../ui/language.ts'
import { chatTotalsLine, type Say } from './chatTotals.ts'

const catalog = (tag: string) => JSON.parse(readFileSync(new URL(`../../../core/src/commonMain/resources/i18n/${tag}.json`, import.meta.url), 'utf8')) as Record<string, Record<string, string>>

function sayIn(tag: string): { say: Say; num: (n: number) => string } {
    const english = catalog('en')
    const own = tag === 'en' ? english : catalog(tag)
    const formats = formatsFor(tag)
    const say: Say = (key, args) => {
        const [section, name] = key.split('.')
        const text = own[section]?.[name] ?? english[section][name]
        return format(text, args ?? {}, formats)
    }
    return { say, num: (n) => formats.number(n) }
}

const en = sayIn('en')
const line = (videos: number, seconds: number, unlengthed = 0, hidden = 0, done = true) => chatTotalsLine({ videos, seconds, unlengthed }, hidden, done, en.say, en.num)

test('the new lines are in the page strings', () => {
    for (const key of ['grid.totals_at_least', 'grid.totals_of', 'grid.totals_so_far', 'grid.totals_videos', 'grid.totals_with_length']) {
        assert.ok((PAGE_STRINGS as readonly string[]).includes(key), key)
    }
})

test('an empty chat has no line', () => {
    assert.equal(line(0, 0), null)
    assert.equal(line(0, 0, 0, 0, false), null)
})

test('one video, many, with their length', () => {
    assert.equal(line(1, 42 * 60), '1 video, 42m')
    assert.equal(line(3, 3600 + 1800 + 5, 0), '3 videos, 1h 30m')
})

test('unknown lengths add nothing and the length is at least', () => {
    assert.equal(line(3, 3600, 2), '3 videos, at least 1h 00m')
})

test('no length at all gives the count alone', () => {
    assert.equal(line(2, 0, 2), '2 videos')
    assert.equal(line(1, 0, 1), '1 video')
})

test('while more is read the count is a floor', () => {
    assert.equal(line(1204, 1204 * 60, 0, 0, false), '1,204+ videos so far, at least 20h 04m')
    assert.equal(line(1, 60, 0, 0, false), '1+ video so far, at least 1m')
})

test('the size limits say N of M', () => {
    assert.equal(line(3, 180, 0, 2), '3 of 5 videos, 3m')
    assert.equal(line(1, 60, 0, 1), '1 of 2 videos, 1m')
    assert.equal(line(0, 0, 0, 4), '0 of 4 videos')
})

test('a huge count stays whole', () => {
    assert.equal(line(50_000, 50_000 * 7200), '50,000 videos, 100,000h 00m')
})

test('garbage numbers never throw or invent a figure', () => {
    assert.equal(line(-5, 100), null)
    assert.equal(line(Number.NaN, Number.NaN), null)
    assert.equal(line(2, Number.NaN, 0), '2 videos')
    assert.equal(line(1, 60, 0, -3), '1 video, 1m')
})

test('German groups numbers its own way', () => {
    const de = sayIn('de')
    const text = chatTotalsLine({ videos: 1204, seconds: 1204 * 60, unlengthed: 0 }, 0, false, de.say, de.num)
    assert.ok(text?.startsWith('1.204+'), String(text))
})

test('Arabic keeps one line with its own digits and no broken placeholders', () => {
    const ar = sayIn('ar')
    const text = chatTotalsLine({ videos: 12, seconds: 7200, unlengthed: 0 }, 0, true, ar.say, ar.num)
    assert.ok(text && !text.includes('{') && !text.includes('#'), String(text))
})

test('fifty thousand counted lines cost no time', () => {
    const started = performance.now()
    for (let i = 0; i < 50_000; i++) chatTotalsLine({ videos: i, seconds: i * 60, unlengthed: i % 3 }, i % 5, i % 2 === 0, en.say, en.num)
    assert.ok(performance.now() - started < 5_000)
})
