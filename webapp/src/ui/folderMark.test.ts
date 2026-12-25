// `node --test src/ui/folderMark.test.ts` (pnpm test:ui): the name's emoji becomes the tile's mark (core's FolderNamesTest).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readFileSync } from 'node:fs'
import { CONCEPT_WORDS, EMOJI_GLYPHS } from './folderWords.ts'
import { encodeChoices, folderMarks, parseChoices, splitName } from './folderMark.ts'

const is = (title: string, emoji: string | null, name = title) => assert.deepEqual(splitName(title), { emoji, name }, title)

test('a leading emoji is the mark, the rest the name', () => {
    is('Shelf', null)
    is('\u{1F3AC} Shelf', '\u{1F3AC}', 'Shelf')
    is('\u2B50Picks', '\u2B50', 'Picks')
    is('\u{1F1EE}\u{1F1F3} Home', '\u{1F1EE}\u{1F1F3}', 'Home')
    is('\u{1F468}\u200D\u{1F469}\u200D\u{1F467} Kin', '\u{1F468}\u200D\u{1F469}\u200D\u{1F467}', 'Kin')
    is('\u{1F44D}\u{1F3FD} Ok', '\u{1F44D}\u{1F3FD}', 'Ok')
    is('\u{1F3AC}', '\u{1F3AC}')
    is('2024', null)
    is('', null)
    is(Array(9).fill('\u{1F468}').join('\u200D'), null)
    is('\uD83C', null)
})

const core = (path: string) => readFileSync(new URL(`../../../core/src/${path}`, import.meta.url), 'utf8')

/** Telegram's emoji for the icon names core's cases are written with. */
const ICON_EMOJI: Record<string, string> = { Work: '\u{1F4BC}', Groups: '\u{1F465}', Channels: '\u{1F4E2}', Unread: '\u2705', Custom: '\u{1F4C1}', '': '' }

test("core's shared cases (folder-marks.json)", () => {
    const cases = JSON.parse(core('jvmTest/resources/folder-marks.json')) as { name: string; folders: [number, string, string, number][]; choices: string; marks: string[] }[]
    assert.ok(cases.length)
    for (const c of cases) {
        const folders = c.folders.map(([id, title, icon, color]) => ({ id, title, icon: ICON_EMOJI[icon], color }))
        const marks = folderMarks(folders, parseChoices(c.choices))
        const written = folders.map(({ id }) => {
            const m = marks.get(id)!
            return [m.glyph, m.hue, m.emoji ?? (m.letter ? '' : null), m.letter].filter((p) => p !== null).join(':')
        })
        assert.deepEqual(written, c.marks, c.name)
    }
})

test("the words and emoji are core's", () => {
    const kotlin = core('pureMain/kotlin/com/tmplayer/data/FolderWords.kt')
    const concepts = [...kotlin.split('internal object')[0].matchAll(/^ {4}([A-Z]+)\((.*?)\),\n/gms)]
    assert.deepEqual(Object.keys(CONCEPT_WORDS), concepts.map((m) => m[1].toLowerCase()))
    for (const [, name, body] of concepts) assert.equal(CONCEPT_WORDS[name.toLowerCase() as keyof typeof CONCEPT_WORDS], [...body.matchAll(/"(.*?)"/g)].map((m) => m[1]).join(''), name)
    assert.deepEqual(EMOJI_GLYPHS, [...kotlin.matchAll(/put\(FolderGlyph\.([A-Z]+), "(.*?)"\)/g)].map((m) => [m[1].toLowerCase(), m[2]]))
})

test('stored choices: garbage is no choice, and what is written reads back', () => {
    for (const text of ['', null, 'x', '1:2', '1:nothing:none', ':::', '1.5:cat:', 'a:cat:red', ','.repeat(100_000)]) assert.equal(parseChoices(text).size, 0)
    const read = parseChoices('3:clapper:blue,7::red,3:cat:,9:unknown:pink')
    assert.equal(encodeChoices(read), '3:clapper:blue,7::red,9::pink')
})

test('thirty folders and odd names all have a mark, up to eight without a colour never share one', () => {
    const odd = ['', '   ', 'WWWWWWWWWWWW', '\u{1F3AC}', '\uD800', 'constructor', '__proto__']
    const many = [...odd, ...Array.from({ length: 30 }, (_, i) => `Folder ${i}`)].map((title, i) => ({ id: i + 2, title, icon: 'toString', color: -1 }))
    assert.equal(folderMarks(many).size, many.length)
    const eight = many.slice(0, 8)
    assert.equal(new Set([...folderMarks(eight).values()].map((m) => m.hue)).size, 8)
})
