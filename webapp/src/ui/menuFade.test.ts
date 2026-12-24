// A row's menu (a <details>) fades both ways: the closing half needs its content kept until the fade is over.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')

test("a row's menu fades as it closes", () => {
    assert.match(css, /\.row-more::details-content \{ opacity: 0; transition: opacity var\(--small-out\)[^}]*content-visibility var\(--small-out\) allow-discrete/)
    assert.match(css, /@starting-style \{ \.row-more\[open\]::details-content \{ opacity: 0; \} \}/)
})
