// The floating bars' tokens, read from styles.css (user, 2026-12-06): the chat bar is the main bar's own cells, so its buttons are
// one width with one gap by construction; the account's picture is the apps' FloatingChrome.Avatar (40) in a 48 target, the
// ring and the target fit the pill's cell. A change that gives a bar's cell its own width or gap, or shrinks the picture, fails here.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '')

/** Every declaration block whose selector (the part before the brace) satisfies `match`. */
function rules(match: (selector: string) => boolean): { selector: string; body: string }[] {
    const out: { selector: string; body: string }[] = []
    for (const m of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
        const selector = m[1]!.trim()
        if (match(selector)) out.push({ selector, body: m[2]! })
    }
    return out
}
const px = (value: string | undefined) => Number(/^(\d+(?:\.\d+)?)px$/.exec(value ?? '')?.[1])
const decl = (body: string, name: string) => new RegExp(`(?:^|[;\\s])${name}\\s*:\\s*([^;]+)`).exec(body)?.[1]?.trim()

test('the avatar tokens are 40 in a 48 target with a 2 ring, and the pill cell holds the target', () => {
    const cells = rules((s) => s === '.nav-cells')[0]!.body
    assert.equal(px(decl(cells, '--avatar')), 40)
    assert.equal(px(decl(cells, '--avatar-target')), 48)
    assert.equal(px(decl(cells, '--avatar-ring')), 2)
    const pill = rules((s) => s === '.nav-pill')[0]!.body
    assert.ok(px(decl(pill, '--cell-h')) >= px(decl(cells, '--avatar-target')), 'the 48 target fits the pill cell')
    // The ring leaves room for a picture of at least the old caption-less 28.
    assert.ok(px(decl(cells, '--avatar')) - 2 * px(decl(cells, '--avatar-ring')) >= 28)
})

test('the picture is drawn at the token, and its glyph slot is the target (or the cell, where that is shorter)', () => {
    const picture = rules((s) => s === '.nav-picture')[0]!.body
    assert.equal(decl(picture, 'width'), 'var(--avatar)')
    assert.equal(decl(picture, 'height'), 'var(--avatar)')
    assert.equal(decl(picture, 'border'), 'var(--avatar-ring) solid transparent')
    const slot = rules((s) => s === '.nav-glyph.picture')[0]!.body
    assert.equal(decl(slot, 'width'), 'min(var(--avatar-target), var(--cell-h))')
    assert.equal(decl(slot, 'height'), 'min(var(--avatar-target), var(--cell-h))')
})

test("the chat bar's cells take the main bar's width and gap: no rule gives one of them its own", () => {
    const own = rules((s) => /\.chat-bar/.test(s) && /\.nav-cell\b/.test(s) && !/\.nav-cells\b/.test(s))
    for (const rule of own) {
        for (const prop of ['width', 'min-width', 'max-width', 'margin', 'margin-left', 'margin-right', 'padding', 'flex']) {
            assert.equal(decl(rule.body, prop), undefined, `${rule.selector} sets ${prop}`)
        }
    }
    const cell = rules((s) => s === '.nav-cell')[0]!.body
    assert.equal(decl(cell, 'width'), 'var(--cell-w)')
    assert.equal(decl(cell, 'height'), 'var(--cell-h)')
    const cells = rules((s) => s === '.nav-cells')[0]!.body
    assert.ok(decl(cells, 'gap') === 'var(--gap)', 'one gap between every cell')
})

test('detail floating Back leaves at least FloatingChrome.TopClearance (66px) above the eyebrow', () => {
    const close = rules((s) => s === '.detail-close')[0]!.body
    assert.equal(px(decl(close, 'width')), 48)
    assert.equal(px(decl(close, 'height')), 48)
    const hero = rules((s) => s === '.detail-hero')[0]!.body
    const body = rules((s) => s === '.detail-body')[0]!.body
    const minHero = Number(/(\d+)px/.exec(decl(hero, 'min-height') ?? '')?.[1])
    const overlap = Number(/-(\d+)px/.exec(decl(body, 'margin-top') ?? '')?.[1])
    assert.ok(minHero - overlap >= 66, `expected >= 66px top clearance, got ${minHero} - ${overlap}`)
})
