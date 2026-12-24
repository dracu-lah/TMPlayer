// The settings object in the database keeps what another version of the page put in it (store/kv.ts).
import assert from 'node:assert/strict'
import { register } from 'node:module'
import { test } from 'node:test'

// idb-keyval over a map, one open profile (accounts.ts reads Vite's env), and the app's extensionless imports.
const hooks = `
const fake = \`const m = () => (globalThis.kept ??= new Map())
export const createStore = () => ({})
export const get = async (k) => m().get(k)
export const set = async (k, v) => void m().set(k, v)
export const update = async (k, fn) => void m().set(k, fn(m().get(k)))
export const del = async (k) => void m().delete(k)
export const delMany = async (ks) => ks.forEach((k) => m().delete(k))
export const clear = async () => m().clear()
export const entries = async () => [...m()]\`
export async function resolve(spec, context, next) {
    if (spec === 'idb-keyval') return { url: 'data:text/javascript,' + encodeURIComponent(fake), shortCircuit: true }
    if (spec === '../accounts') return { url: 'data:text/javascript,export const names={keyPrefix:""};export const writesOpen=()=>true', shortCircuit: true }
    try {
        return await next(spec, context)
    } catch (e) {
        if (!spec.startsWith('.')) throw e
        return next(spec + '.ts', context)
    }
}`
register('data:text/javascript,' + encodeURIComponent(hooks))

const kept = ((globalThis as { kept?: Map<string, unknown> }).kept = new Map<string, unknown>())
const { setSetting } = await import('./store/settings.ts')
const { flushWrites } = await import('./store/kv.ts')
const stored = () => kept.get('settings') as Record<string, unknown>

test('a change keeps the keys a newer version stored', async () => {
    kept.set('settings', { fromNewer: 'kept', sort: 'Newest' })
    setSetting('carousel', false)
    await flushWrites()
    assert.equal(stored().fromNewer, 'kept')
    assert.equal(stored().carousel, false)
})

test('broken stored data is written over', async () => {
    for (const broken of ['nonsense', 7, null, ['a']]) {
        kept.set('settings', broken)
        setSetting('carousel', true)
        await flushWrites()
        assert.equal(stored().carousel, true)
    }
})
