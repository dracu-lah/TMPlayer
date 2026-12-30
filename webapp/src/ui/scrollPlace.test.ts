import { test } from 'node:test'
import assert from 'node:assert/strict'
import { Places, ready, WAIT_MS, type Place } from './scrollPlace.ts'

const place = (path: string, y: number): Place => ({ path, y, rows: {}, anchor: null })

test('a push drops the places at and above the new depth', () => {
    const p = new Places()
    p.save(1, place('/', 10))
    p.save(2, place('/chats', 20))
    p.save(3, place('/chat/1', 30))
    p.drop(2)
    assert.equal(p.get(1, '/')?.y, 10)
    assert.equal(p.get(2, '/chats'), null)
    assert.equal(p.get(3, '/chat/1'), null)
})

test('two visits of one address keep their own places, and another page at that depth gets none', () => {
    const p = new Places()
    p.save(1, place('/chats', 100))
    p.save(3, place('/chats', 900))
    assert.equal(p.get(1, '/chats')?.y, 100)
    assert.equal(p.get(3, '/chats')?.y, 900)
    assert.equal(p.get(3, '/recent'), null)
})

test('places come back from storage, and noise is no place', () => {
    const p = new Places()
    p.save(4, { path: '/', y: 7, rows: { continue: 616 }, anchor: { href: '/video/1/2', top: 90 } })
    assert.deepEqual(new Places(p.text()).get(4, '/'), p.get(4, '/'))
    for (const bad of [null, '', 'nope', '[1,2]', 'null', '{"1":7}', '{"1":{"path":1,"y":2}}', '{"1":{"path":"/","y":"2"}}', '{"x":{"path":"/","y":2}}'])
        assert.equal(new Places(bad).get(1, '/'), null, String(bad))
    assert.deepEqual(new Places('{"1":{"path":"/","y":2,"rows":{"a":"3"},"anchor":{"href":1}}}').get(1, '/'), place('/', 2))
})

test('the wait ends once the page reaches the place, or the time is up', () => {
    assert.equal(ready(1500, 844, 844, 0), false)
    assert.equal(ready(1500, 2344, 844, 16), true)
    assert.equal(ready(0, 844, 844, 0), true)
    // A list that got shorter: never tall enough, so the time ends it.
    assert.equal(ready(1500, 900, 844, WAIT_MS - 1), false)
    assert.equal(ready(1500, 900, 844, WAIT_MS), true)
})
