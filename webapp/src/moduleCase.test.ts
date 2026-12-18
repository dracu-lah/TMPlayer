// A script module is found by its extension-less name, and Windows and macOS keep one file for names that differ only in case, so a clone breaks on them.
// Also the icon import prefix: Windows paths come with backslashes.
import assert from 'node:assert/strict'
import { readdirSync } from 'node:fs'
import { join } from 'node:path'
import { test } from 'node:test'
import { importDir } from '../iconPath.ts'

const root = new URL('..', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1')
const SKIP = new Set(['node_modules', 'dist', 'build', '.git'])

function clashes(dir: string, out: string[]): string[] {
    const seen = new Map<string, string>()
    for (const e of readdirSync(dir, { withFileTypes: true })) {
        if (SKIP.has(e.name)) continue
        if (e.isDirectory()) clashes(join(dir, e.name), out)
        if (!e.isFile() || !/\.(m?[tj]sx?)$/.test(e.name)) continue
        const stem = e.name.replace(/\.[^.]+$/, '')
        const prior = seen.get(stem.toLowerCase())
        if (prior !== undefined && prior !== stem) out.push(`${dir}: ${prior} vs ${stem}`)
        else seen.set(stem.toLowerCase(), stem)
    }
    return out
}

test('no two modules in one folder differ only in case', () => {
    const found: string[] = []
    for (const d of ['src', 'e2e', 'tmdb', 'shared', 'functions']) {
        try { clashes(join(root, d), found) } catch { /* folder absent */ }
    }
    assert.deepEqual(found, [])
})

test('the icon import folder uses forward slashes and one trailing slash', () => {
    assert.equal(importDir('D:\\a\\b\\'), 'D:/a/b/')
    assert.equal(importDir('D:\\a\\b'), 'D:/a/b/')
    assert.equal(importDir('/Users/x/a b/'), '/Users/x/a b/')
})
