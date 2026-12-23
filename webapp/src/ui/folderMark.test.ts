// `node --test src/ui/folderMark.test.ts` (pnpm test:ui): the name's emoji becomes the tile's mark (core's FolderNamesTest).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { folderMark, splitName } from './folderMark.ts'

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

test('an icon name of the account that no glyph has is a folder', () => {
    const plain = folderMark({ id: 2, title: 'A', icon: '', color: -1 }).icon
    for (const icon of ['constructor', '__proto__', 'toString', '?']) assert.equal(folderMark({ id: 2, title: 'A', icon, color: -1 }).icon, plain)
    assert.notEqual(folderMark({ id: 2, title: 'A', icon: '\u{1F465}', color: -1 }).icon, plain)
})
