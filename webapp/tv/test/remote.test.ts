import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { leaveApp, oncePerPress, remoteKey, TIZEN_KEYS } from '../../src/tv/remote.ts'

const code = (keyCode: number) => remoteKey({ key: 'Unidentified', keyCode } as KeyboardEvent)

test("Samsung's Info, CC, track and channel keys, by code and by name", () => {
    assert.deepEqual([457, 10221, 10232, 10233, 427, 428].map(code), ['info', 'captions', 'previous', 'next', 'next', 'previous'])
    for (const [key, is] of [['Info', 'info'], ['Caption', 'captions'], ['ChannelUp', 'next'], ['ChannelDown', 'previous']] as const) {
        assert.equal(remoteKey({ key } as KeyboardEvent), is)
        assert.ok(oncePerPress(is))
    }
})

test('the wrapper asks Samsung for the same keys as the page', () => {
    const shell = readFileSync(new URL('../shell/index.html', import.meta.url), 'utf8')
    const batch = shell.slice(shell.indexOf('var KEYS = ['), shell.indexOf('];', shell.indexOf('var KEYS = [')))
    assert.deepEqual([...batch.matchAll(/'([A-Za-z0-9]+)'/g)].map((m) => m[1]), TIZEN_KEYS)
})

test('leaving: the TV\'s own call, and nothing to offer on any other browser', () => {
    const left: string[] = []
    const w = (more: object, userAgent = 'Mozilla/5.0') => ({ navigator: { userAgent }, close: () => void left.push('close'), ...more })
    assert.equal(leaveApp(w({})), null)
    leaveApp(w({ tizen: { application: { getCurrentApplication: () => ({ exit: () => void left.push('tizen') }) } } }))!()
    leaveApp(w({ PalmSystem: { platformBack: () => void left.push('webos') } }))!()
    leaveApp(w({}, 'Mozilla/5.0 (Web0S; Linux/SmartTV)'))!()
    assert.deepEqual(left, ['tizen', 'webos', 'close'])
})
