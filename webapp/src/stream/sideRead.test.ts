// A read beside playback (subtitles inside an MKV) over the same Telegram file as the player: the
// player's read-ahead must go on as if it were alone. `node --test "src/stream/*.test.ts"`.
import assert from 'node:assert/strict'
import { registerHooks } from 'node:module'
import { test } from 'node:test'
import type { ReadOptions } from './reader'

const MiB = 1024 * 1024
let started = 0
let aborted = 0

// The Telegram worker and the accounts, stood in for: every chunk takes 20 ms.
const stub = (code: string) => ({ url: `data:text/javascript,${encodeURIComponent(code)}`, shortCircuit: true })
registerHooks({
    resolve(specifier, context, next) {
        if (specifier.endsWith('/tg/rpc')) return stub('export const api = {}; export const call = (...a) => globalThis.chunkCall(...a)')
        if (specifier.endsWith('/accounts')) return stub('export const activeId = 1; export const book = () => ({ profiles: [1] })')
        return next(/^\.\.?\//.test(specifier) && !/\.\w+$/.test(specifier) ? `${specifier}.ts` : specifier, context)
    },
})
Object.assign(globalThis, {
    location: { hostname: 'test' },
    matchMedia: () => ({ matches: true }),
    chunkCall: (_: string, args: [string, number, number], { signal }: { signal: AbortSignal }) =>
        new Promise((resolve, reject) => {
            started++
            const timer = setTimeout(() => resolve(new ArrayBuffer(args[2])), 20)
            signal.addEventListener('abort', () => {
                clearTimeout(timer)
                aborted++
                reject(new DOMException('aborted', 'AbortError'))
            })
        }),
})
const { TgFile } = await import('./reader.ts')

/** A 1 MiB/s video: the player reads 30 s ahead of the clock, the side reads stay near the clock. */
async function play(side: ReadOptions | null) {
    started = aborted = 0
    const file = new TgFile('k', 2000 * MiB, 2000)
    const clock = 100
    await file.read(clock * MiB, (clock + 1) * MiB)
    for (let i = 0; i < 20; i++) {
        await file.read((clock + 30 + i) * MiB, (clock + 31 + i) * MiB)
        if (side) await file.read((clock + i + 5) * MiB, (clock + i + 5) * MiB + 32768, side)
    }
    // The whole read-ahead comes in before the count.
    while (file.pending) await new Promise((r) => setTimeout(r, 20))
    file.close()
    return { started, aborted }
}

test('side reads abort none of the read-ahead of the player', async () => {
    const alone = await play(null)
    const beside = await play({ side: true })
    assert.ok(beside.aborted <= alone.aborted, `aborted ${beside.aborted} beside, ${alone.aborted} alone`)
    // Each side read costs its own chunk at most.
    assert.ok(beside.started <= alone.started + 20, `asked ${beside.started} beside, ${alone.started} alone`)
})
