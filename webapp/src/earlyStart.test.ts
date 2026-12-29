import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { attach, defaultBook, nobodySignedIn, signInFirst } from './ui/accountBook.ts'

const read = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')

test('a browser with no account shows the sign in without waiting, a signed in one waits', () => {
    assert.equal(nobodySignedIn(defaultBook()), true)
    const signedIn = attach(defaultBook(), defaultBook().active, { id: 7, name: 'Test Person' })
    assert.ok('book' in signedIn)
    assert.equal(nobodySignedIn(signedIn.book), false)
})

test('only the front door shows the sign in early: another address is kept until the session is read', () => {
    assert.equal(signInFirst(true, '/'), true)
    assert.equal(signInFirst(true, '/signin'), true)
    for (const path of ['/chats', '/settings', '/settings/appearance', '/watch/-1001/5']) assert.equal(signInFirst(true, path), false, path)
    assert.equal(signInFirst(false, '/'), false)
})

test('index.html asks for the worker early, and the Content Security Policy lists that script', () => {
    const script = /<script data-worker="%TG_WORKER%">([\s\S]*?)<\/script>/.exec(read('../index.html'))?.[1]
    assert.ok(script, 'the early worker request is gone from index.html')
    const hash = createHash('sha256').update(script).digest('base64')
    assert.ok(read('../public/_headers').includes(`'sha256-${hash}'`), `public/_headers lacks 'sha256-${hash}'`)
})
