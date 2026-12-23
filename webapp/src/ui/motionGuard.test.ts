// M2: no screen of the web app writes motion of its own (docs/agents/motion.md). Outside the player, whose files move over in
// their own task, a stylesheet names a role's length and `--settle`, and a script reads them. Loops have their names too.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync } from 'node:fs'
import { test } from 'node:test'
import { springAt } from './motion.ts'

const src = new URL('../', import.meta.url)

/** Every file outside the player, the built rules and the tests, comments stripped. */
function files(ext: RegExp): [string, string][] {
    const out: [string, string][] = []
    const walk = (dir: URL, at: string) => {
        for (const e of readdirSync(dir, { withFileTypes: true })) {
            if (e.isDirectory()) {
                if (!['player', 'rules'].includes(e.name)) walk(new URL(`${e.name}/`, dir), `${at}${e.name}/`)
            } else if (ext.test(e.name) && !e.name.includes('.test.')) {
                out.push([at + e.name, readFileSync(new URL(e.name, dir), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '').replace(/(^|\s)\/\/.*$/gm, '$1')])
            }
        }
    }
    walk(src, '')
    return out
}

/** styles.css holds a few rules of the player's sheets (`.pc-…`), which still use the older names. */
const own = (text: string) => text.split('\n').filter((l) => !/^\s*(html\S* )?\.pc[-\[ .]/.test(l)).join('\n')

test('a stylesheet names a role or a loop, never a number or a curve', () => {
    for (const [name, text] of files(/\.css$/)) {
        const rules = own(text).replace(/--(settle|ease[\w-]*|dur[\w-]*)\s*:[^;]+;/g, '')
        assert.doesNotMatch(rules, /(?<![\w-])(transition|animation)(-duration|-delay|-timing-function)?\s*:\s*[^;{}]*?(?<![\w.-])(?!0m?s\b)\d*\.?\d+m?s\b/, name)
        assert.doesNotMatch(rules, /cubic-bezier\(|(?<![\w-])linear\(/, name)
        assert.doesNotMatch(rules, /var\(--(dur|ease|page|fast|hero-turn)/, name)
    }
})

test('a script reads its lengths and curve from the CSS', () => {
    for (const [name, text] of files(/\.tsx?$/)) {
        assert.doesNotMatch(text, /cubic-bezier\(/, name)
        assert.doesNotMatch(text, /\bduration\s*:\s*[1-9]\d*\s*,\s*(easing|fill|delay)\b/, name)
    }
})

test('what opens and closes is a transition, never a keyframe', () => {
    const styles = files(/\.css$/).map(([, text]) => own(text)).join('\n')
    assert.doesNotMatch(styles, /\.(pop-menu|you-menu|toast|row-more-menu)(?![\w-])[^{}]*\{[^}]*(?<![\w-])animation\s*:/)
    assert.doesNotMatch(styles, /animation: menu-rise (?!var\(--dur-normal\) var\(--ease-decelerate\); \}\n)/)
})

test('a thrown sheet keeps the speed and never passes its place', () => {
    assert.equal(springAt(100, 0, 0), 100)
    assert.ok(Math.abs(springAt(100, 0, 220)) < 1, 'at rest in 220 ms')
    let last = 100
    for (let ms = 16; ms <= 400; ms += 16) {
        const now = springAt(100, 0, ms)
        assert.ok(now >= 0 && now <= last, `${ms} ms`)
        last = now
    }
    // Let go moving away: it carries on that way first.
    assert.ok(springAt(100, 1000, 16) > 100)
})
