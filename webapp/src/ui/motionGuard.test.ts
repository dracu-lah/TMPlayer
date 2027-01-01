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
    assert.doesNotMatch(styles, /animation: menu-rise (?!var\(--part-in\) var\(--settle\); \}\n)/)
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

/** The body of the rule that opens just before `from`, braces matched. */
function body(text: string, from: number): string {
    let depth = 1
    let at = from
    for (; depth && at < text.length; at++) depth += text[at] === '{' ? 1 : text[at] === '}' ? -1 : 0
    return text.slice(from, at - 1)
}

// Chrome 130 and 131 (Samsung TVs of Tizen 10) hang the page for good on a keyframe that gives `scale` a calc() or var() at
// one end and leaves the other end out (#80). `translate` and `rotate` are held to the same rule, as they are the same kind.
test('a keyframe with a computed scale, translate or rotate has both ends', () => {
    const pages = ['../index.html', '../public/check.html', '../tv/shell/index.html'].map((p): [string, string] => [p, readFileSync(new URL(p, src), 'utf8')])
    const sheets = readdirSync(src, { recursive: true, encoding: 'utf8' }).filter((p) => p.endsWith('.css')).map((p): [string, string] => [p, readFileSync(new URL(p, src), 'utf8')])
    const bad: string[] = []
    for (const [name, raw] of [...sheets, ...pages]) {
        const text = raw.replace(/\/\*[\s\S]*?\*\//g, '')
        for (const m of text.matchAll(/@(?:-webkit-)?keyframes\s+([\w-]+)\s*\{/g)) {
            const frames = [...body(text, m.index + m[0].length).matchAll(/([^{}]+)\{([^{}]*)\}/g)]
            for (const prop of ['scale', 'translate', 'rotate']) {
                const has = new RegExp(`(?<![\\w-])${prop}\\s*:`)
                const computed = new RegExp(`(?<![\\w-])${prop}\\s*:[^;]*(calc|var|min|max|clamp)\\(`)
                if (!frames.some(([, , rules]) => computed.test(rules))) continue
                const at = (end: RegExp) => frames.some(([, keys, rules]) => end.test(keys) && has.test(rules))
                if (!at(/(?<![\w.])(from|0%)/) || !at(/(?<![\w.])(to|100%)/)) bad.push(`${name}: ${m[1]} ${prop}`)
            }
        }
    }
    assert.deepEqual(bad, [])
})

test('a Web Animation is never given a single frame', () => {
    for (const [name, text] of files(/\.tsx?$/)) assert.doesNotMatch(text, /\.animate\(\s*(\[\s*\{[^{}\[\]]*\}\s*\]|\{[^{}\[\]]*\})\s*,/, name)
})
