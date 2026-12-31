// Every icon-only control in the page has a name and a tooltip, and the next one cannot lose them.
// `node --test src/ui/iconLabels.test.ts`
//
// A control is icon-only when its element (a <button>, or anything clickable by role or onClick) holds an <Icon> or an
// <svg> and no words: no text, no `{t(...)}` and no other expression that prints one. Such a control needs
//  - a NAME for a screen reader: `aria-label` (or `aria-labelledby`), and
//  - a TOOLTIP for a pointer: `title` or `data-tip` (the player's own tooltip, player.css).
// A decorative icon-only element (one that is not a control) is not looked at. A control that gets both from a
// spread (`{...p}`) is left to the component that wrote the spread, which is scanned like any other.
// Anything that must stay unnamed on purpose is in ALLOWED below, with the reason.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { test } from 'node:test'

const SRC = new URL('..', import.meta.url).pathname

/** file:line of an element that is allowed to be icon-only without a tooltip or a name, and why. */
const ALLOWED: Record<string, string> = {
    'ui/TagsInfo.tsx:37': 'has a tooltip of its own (.tags-tip, the list of meanings); a title would draw a second one over it',
}

function files(dir: string): string[] {
    return readdirSync(dir).flatMap((name) => {
        const path = join(dir, name)
        if (statSync(path).isDirectory()) return name === 'rules' || name === 'node_modules' ? [] : files(path)
        return /\.tsx$/.test(name) && !/\.test\./.test(name) ? [path] : []
    })
}

/** The code without comments, same length, so positions still count lines. */
function blank(src: string): string {
    return src
        .replace(/\/\*[\s\S]*?\*\//g, (m) => m.replace(/[^\n]/g, ' '))
        .replace(/(^|[^:'"`\\])\/\/[^\n]*/g, (m, lead) => lead + ' '.repeat(m.length - lead.length))
}

/** The index just past the `>` that closes the tag opened at `start` (`<`), skipping braces and quotes; and whether it self-closes. */
function tagEnd(src: string, start: number): { end: number; selfClose: boolean } | null {
    let depth = 0
    for (let i = start + 1; i < src.length; i++) {
        const c = src[i]
        if (c === '"' || c === "'") {
            if (depth === 0) {
                const j = src.indexOf(c, i + 1)
                if (j < 0) return null
                i = j
            }
        } else if (c === '`') {
            const j = src.indexOf('`', i + 1)
            if (j < 0) return null
            i = j
        } else if (c === '{') depth++
        else if (c === '}') depth--
        else if (c === '>' && depth === 0) return { end: i + 1, selfClose: src[i - 1] === '/' }
    }
    return null
}

/** The body between a tag's end and its closing tag, counting nested tags of the same name. */
function bodyOf(src: string, name: string, from: number): string | null {
    const open = new RegExp(`<${name}(?=[\\s>/])`, 'g')
    const close = new RegExp(`</${name}\\s*>`, 'g')
    let depth = 1
    let i = from
    while (depth > 0) {
        open.lastIndex = i
        close.lastIndex = i
        const o = open.exec(src)
        const c = close.exec(src)
        if (!c) return null
        if (o && o.index < c.index) {
            const t = tagEnd(src, o.index)
            if (!t) return null
            if (!t.selfClose) depth++
            i = t.end
        } else {
            depth--
            i = c.index + c[0].length
            if (depth === 0) return src.slice(from, c.index)
        }
    }
    return null
}

export interface Control {
    file: string
    line: number
    tag: string
    open: string
    body: string
}

export function iconOnlyControls(src: string, file = ''): Control[] {
    const code = blank(src)
    const found: Control[] = []
    const tags = /<([a-z][A-Za-z0-9]*)(?=[\s>/])/g
    for (let m = tags.exec(code); m; m = tags.exec(code)) {
        const name = m[1]
        const t = tagEnd(code, m.index)
        if (!t || t.selfClose) continue
        const open = code.slice(m.index, t.end)
        const clickable = name === 'button' || /\brole="(button|menuitem|tab|switch|checkbox|option)"/.test(open) || (/\bonClick=/.test(open) && name !== 'div' && name !== 'span' && name !== 'li') || (/\bonClick=/.test(open) && /\btabIndex=|\brole=/.test(open))
        if (!clickable) continue
        const body = bodyOf(code, name, t.end)
        if (body === null) continue
        if (!/<Icon\b|<svg\b/.test(body)) continue
        // Words: text between tags, or an expression that is not just an icon or a boolean/ternary of icons.
        const stripped = body.replace(/<Icon\b[^>]*?\/>/g, '').replace(/<svg[\s\S]*?<\/svg>/g, '').replace(/<[^>]+>/g, ' ')
        const words = /[A-Za-z]{2,}/.test(stripped.replace(/\b(Show|when|fallback|keyed|children|Icon|icon|size|true|false|null|undefined|props|p|and|or)\b/g, ''))
        if (words) continue
        found.push({ file, line: code.slice(0, m.index).split('\n').length, tag: name, open, body })
    }
    return found
}

const hasName = (open: string) => /\baria-label(ledby)?=/.test(open) || /\{\s*\.\.\./.test(open)
const hasTip = (open: string) => /\b(title|data-tip)=/.test(open) || /\{\s*\.\.\./.test(open)

test('the scanner sees an icon-only button and what it lacks', () => {
    const bad = iconOnlyControls('<button type="button" onClick={go}>\n<Icon icon={X} size={20} />\n</button>')
    assert.equal(bad.length, 1)
    assert.equal(hasName(bad[0].open), false)
    assert.equal(hasTip(bad[0].open), false)
    const good = iconOnlyControls('<button class="a" aria-label={t(\'common.close\')} title={t(\'common.close\')} onClick={() => go(1)}><Icon icon={X} /></button>')
    assert.equal(good.length, 1)
    assert.equal(hasName(good[0].open) && hasTip(good[0].open), true)
    assert.equal(iconOnlyControls('<button onClick={go}><Icon icon={X} /> {t(\'common.close\')}</button>').length, 0, 'a button with words is not icon-only')
    assert.equal(iconOnlyControls('<span><Icon icon={X} /></span>').length, 0, 'a decoration is not a control')
})

test('every icon-only control in the page has an aria-label', () => {
    const missing: string[] = []
    for (const file of files(SRC)) {
        for (const c of iconOnlyControls(readFileSync(file, 'utf8'), file)) {
            const where = `${relative(SRC, file)}:${c.line}`
            if (!hasName(c.open) && !(where in ALLOWED)) missing.push(`${where} <${c.tag}> has no aria-label`)
        }
    }
    assert.deepEqual(missing, [], 'name every icon-only control (aria-label from the catalog), or list it in ALLOWED with the reason:\n' + missing.join('\n'))
})

test('every icon-only control in the page has a tooltip (title or data-tip)', () => {
    const missing: string[] = []
    for (const file of files(SRC)) {
        for (const c of iconOnlyControls(readFileSync(file, 'utf8'), file)) {
            const where = `${relative(SRC, file)}:${c.line}`
            if (!hasTip(c.open) && !(where in ALLOWED)) missing.push(`${where} <${c.tag}> has no title or data-tip`)
        }
    }
    assert.deepEqual(missing, [], 'give every icon-only control a title or data-tip, or list it in ALLOWED with the reason:\n' + missing.join('\n'))
})

test('the page has icon-only controls to look at (a broken scanner finds none)', () => {
    let n = 0
    for (const file of files(SRC)) n += iconOnlyControls(readFileSync(file, 'utf8'), file).length
    assert.ok(n >= 10, `found ${n}`)
})
