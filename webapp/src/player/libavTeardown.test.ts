// node --test: WebKit AudioContext / AudioWorklet / libav.js worker stream-end drain and teardown.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'
import type { MediaFile } from '../stream/reader.ts'
import { readHeader, terminateLibav, toSeconds } from './libav.ts'
import { canvasStreamEnded, closeAudioContext } from './libavcanvas.ts'
import type { LibAV } from './libavload.ts'

test('closeAudioContext tears down sources, AudioWorkletNode ports, limiter and gain before closing AudioContext', async () => {
    const order: string[] = []
    const source = {
        onended: (() => {}) as unknown,
        stop: () => order.push('source.stop'),
        disconnect: () => order.push('source.disconnect'),
    }
    const worklet = {
        onprocessorerror: (() => {}) as unknown,
        port: {
            onmessage: (() => {}) as unknown,
            onmessageerror: (() => {}) as unknown,
            postMessage: (msg: unknown) => order.push(`worklet.post:${(msg as { type: string }).type}`),
            close: () => order.push('worklet.port.close'),
        },
        disconnect: () => order.push('worklet.disconnect'),
    }
    const limiter = {
        set: (on: boolean) => order.push(`limiter.set:${on}`),
        node: { disconnect: () => order.push('limiter.disconnect') },
    }
    const gain = {
        disconnect: () => order.push('gain.disconnect'),
    }
    const ctx = {
        state: 'running',
        close: async () => {
            order.push('ctx.close')
        },
    }

    await closeAudioContext(ctx, { sources: [source], worklets: [worklet], limiter, gain })

    assert.equal(source.onended, null)
    assert.equal(worklet.onprocessorerror, null)
    assert.equal(worklet.port.onmessage, null)
    assert.equal(worklet.port.onmessageerror, null)
    assert.deepEqual(order, [
        'source.stop',
        'source.disconnect',
        'worklet.post:close',
        'worklet.port.close',
        'worklet.disconnect',
        'limiter.set:false',
        'limiter.disconnect',
        'gain.disconnect',
        'ctx.close',
    ])
})

test('closeAudioContext bounds a hanging WebKit suspended AudioContext.close() and swallows late rejections', async () => {
    let rejectClose!: (e: Error) => void
    const hanging = new Promise<void>((_, reject) => {
        rejectClose = reject
    })
    const ctx = {
        state: 'suspended',
        close: () => hanging,
    }

    const t0 = Date.now()
    await closeAudioContext(ctx, { timeoutMs: 30 })
    const elapsed = Date.now() - t0
    assert.ok(elapsed < 250, `expected bounded close timeout, took ${elapsed} ms`)

    // A late rejection from WebKit after teardown must not become an unhandled rejection.
    rejectClose(new Error('InvalidStateError'))
    await new Promise((r) => setTimeout(r, 10))

    // Already closed or synchronous throw on close is a clean no-op.
    let closedCalls = 0
    await closeAudioContext({ state: 'closed', close: () => void closedCalls++ })
    assert.equal(closedCalls, 0)
    await closeAudioContext({
        state: 'interrupted',
        close: () => {
            throw new Error('InvalidStateError')
        },
    })
})

test('canvasStreamEnded finishes cleanly when WebKit AudioContext clock stalls slightly below soundEnd after sources end', () => {
    // Picture still has frames queued -> not ended.
    assert.equal(
        canvasStreamEnded({
            eof: true,
            ringLength: 1,
            now: 4.0,
            lastShown: 3.96,
            frameLength: 0.04,
            soundEnd: 4.0,
            activeSources: 0,
            silent: false,
            useContextClock: true,
        }),
        false,
    )

    // Last picture frame not yet finished showing -> not ended.
    assert.equal(
        canvasStreamEnded({
            eof: true,
            ringLength: 0,
            now: 3.95,
            lastShown: 3.96,
            frameLength: 0.04,
            soundEnd: 4.0,
            activeSources: 0,
            silent: false,
            useContextClock: true,
        }),
        false,
    )

    // All AudioBufferSourceNodes fired onended (activeSources === 0), picture frame finished,
    // even though WebKit's ctx.currentTime - latency stalled 60 ms below container soundEnd (4.05).
    assert.equal(
        canvasStreamEnded({
            eof: true,
            ringLength: 0,
            now: 3.99,
            lastShown: 3.96,
            frameLength: 0.04,
            soundEnd: 4.05,
            activeSources: 0,
            silent: false,
            useContextClock: true,
        }),
        true,
    )

    // Active source still playing past picture end -> waits until soundEnd or onended.
    assert.equal(
        canvasStreamEnded({
            eof: true,
            ringLength: 0,
            now: 3.99,
            lastShown: 3.96,
            frameLength: 0.04,
            soundEnd: 4.2,
            activeSources: 1,
            silent: false,
            useContextClock: true,
        }),
        false,
    )
    assert.equal(
        canvasStreamEnded({
            eof: true,
            ringLength: 0,
            now: 4.19,
            lastShown: 3.96,
            frameLength: 0.04,
            soundEnd: 4.2,
            activeSources: 1,
            silent: false,
            useContextClock: true,
        }),
        true,
    )
})

test('terminateLibav settles pending worker RPC promises and suppresses late onblockread replies', async () => {
    let sendCalls = 0
    let terminated = false
    let pendingReject: ((e: unknown) => void) | null = null
    const pendingRpc = new Promise<unknown>((_, rej) => {
        pendingReject = rej
    })

    let releaseRead!: (err?: Error) => void
    const slowFile: MediaFile = {
        key: 'cut-test',
        chunk: 4096,
        size: 8192,
        loaded: 0,
        received: 0,
        pending: 1,
        waiting: true,
        wantAhead: false,
        searched: false,
        warmUp: () => {},
        close: () => {},
        read: () =>
            new Promise<Uint8Array>((_, reject) => {
                releaseRead = (err) => reject(err ?? new Error('closed'))
            }),
    }

    const fakeL = {
        AVMEDIA_TYPE_VIDEO: 0,
        AVMEDIA_TYPE_AUDIO: 1,
        AV_NOPTS_VALUE_LO: 0,
        AV_NOPTS_VALUE_HI: -0x80000000,
        onblockread: undefined as ((n: string, pos: number, len: number) => Promise<void>) | undefined,
        worker: { onmessage: (() => {}) as unknown, onerror: (() => {}) as unknown },
        handlers: {
            onready: [() => {}, null],
            '7': [() => {}, pendingReject],
        },
        mkblockreaderdev: async () => {},
        ff_block_reader_dev_send: async () => {
            sendCalls++
        },
        ff_init_demuxer_file: async () => {
            // Trigger an in-flight block read that will reject after terminateLibav.
            void fakeL.onblockread?.('in-cut-test', 0, 4096)
            return pendingRpc
        },
        terminate: () => {
            terminated = true
        },
    } as unknown as LibAV

    const failure: { error: unknown } = { error: null }
    const headerPromise = readHeader(fakeL, slowFile, 'AVI', 4, failure)
    await new Promise((r) => setTimeout(r, 5))

    terminateLibav(fakeL)
    assert.equal(terminated, true)
    assert.equal(fakeL.onblockread, undefined)
    assert.equal((fakeL as unknown as { worker: { onmessage: unknown } }).worker.onmessage, null)

    await assert.rejects(headerPromise, /libav terminated/)

    // Now the underlying MediaFile closes and rejects the in-flight read: must not send to dead worker or set failure.error.
    releaseRead(new Error('file closed'))
    await new Promise((r) => setTimeout(r, 5))
    assert.equal(sendCalls, 0)
    assert.equal(failure.error, null)
})

test('terminateLibav mid-ff_block_reader_dev_send produces zero unhandled rejections', async () => {
    const unhandled: unknown[] = []
    const onUnhandled = (reason: unknown) => unhandled.push(reason)
    process.on('unhandledRejection', onUnhandled)
    try {
        let rejectSend: ((e: unknown) => void) | null = null
        let rejectDemux: ((e: unknown) => void) | null = null
        let inFlightOnRead: unknown
        const handlers: Record<string, [((v: unknown) => void) | null, ((e: unknown) => void) | null]> = {}

        const fastFile: MediaFile = {
            key: 'mid-send',
            chunk: 4096,
            size: 4096,
            loaded: 1,
            received: 4096,
            pending: 0,
            waiting: false,
            wantAhead: false,
            searched: false,
            warmUp: () => {},
            close: () => {},
            read: async () => new Uint8Array(64),
        }

        const fakeL = {
            AVMEDIA_TYPE_VIDEO: 0,
            AVMEDIA_TYPE_AUDIO: 1,
            AV_NOPTS_VALUE_LO: 0,
            AV_NOPTS_VALUE_HI: -0x80000000,
            onblockread: undefined as ((n: string, pos: number, len: number) => Promise<void>) | undefined,
            worker: { onmessage: (() => {}) as unknown, onerror: (() => {}) as unknown },
            handlers,
            mkblockreaderdev: async () => {},
            ff_block_reader_dev_send: () =>
                new Promise<void>((_, rej) => {
                    rejectSend = rej
                    handlers['12'] = [() => {}, rejectSend]
                }),
            ff_init_demuxer_file: () => {
                // Fire-and-forget onblockread, matching libav.js's worker bridge without awaiting it directly.
                inFlightOnRead = fakeL.onblockread?.('in-mid-send', 0, 64)
                return new Promise<unknown>((_, rej) => {
                    rejectDemux = rej
                    handlers['11'] = [() => {}, rejectDemux]
                })
            },
            terminate: () => {},
        } as unknown as LibAV

        const failure: { error: unknown } = { error: null }
        const headerPromise = readHeader(fakeL, fastFile, 'AVI', 4, failure)
        // Let fastFile.read() finish so onRead is suspended inside await L.ff_block_reader_dev_send(...).
        await new Promise((r) => setTimeout(r, 10))
        assert.ok(rejectSend !== null, 'ff_block_reader_dev_send should be pending')

        terminateLibav(fakeL)
        await assert.rejects(headerPromise, /libav terminated/)
        await Promise.resolve(inFlightOnRead)
        await new Promise((r) => setTimeout(r, 15))
        assert.deepEqual(unhandled, [])
        assert.equal(failure.error, null)
    } finally {
        process.off('unhandledRejection', onUnhandled)
    }
})

test('truncated AVI (cut.avi) drains through libav.js to EOF with monotonic timestamps including flushed B-frame', async () => {
    const base = fileURLToPath(new URL('../../public/libav', import.meta.url))
    const mod = await import(`${base}/libav-6.10.9.0-tmplayer.mjs`)
    const LibAVFactory = mod.default ?? mod
    const L: LibAV = await LibAVFactory.LibAV({ noworker: true, base, variant: 'tmplayer' })
    await L.av_log_set_level(L.AV_LOG_QUIET)
    try {
        const bytes = new Uint8Array(readFileSync(new URL('../../e2e/media/cut.avi', import.meta.url)))
        const file = {
            key: 'cut.avi',
            size: bytes.length,
            read: async (start: number, end: number) => bytes.subarray(start, Math.min(bytes.length, end)),
        } as unknown as MediaFile
        const failure = { error: null as unknown }
        const h = await readHeader(L, file, 'AVI', 4, failure)
        const pkt = await L.av_packet_alloc()
        const [, vc, vpkt, vframe] = await L.ff_init_decoder(h.pic.codecId, { codecpar: h.pic.codecpar, time_base: h.pic.tb })
        const frameLength = h.pic.tb[0] / h.pic.tb[1]
        let lastVideoAt = -1
        const emitted: number[] = []
        for (;;) {
            const [res, packets] = await L.ff_read_frame_multi(h.fmt, pkt, { limit: 256 * 1024 })
            const end = res === L.AVERROR_EOF || (res < 0 && res !== -L.EAGAIN && emitted.length > 0)
            const vp = packets[h.pic.index] ?? []
            const frames = vp.length || end ? await L.ff_decode_multi(vc, vpkt, vframe, vp, { fin: end, ignoreErrors: true, copyoutFrame: 'video_packed' }) : []
            for (const f of frames) {
                let at =
                    (f.pts != null ? toSeconds(f.pts, f.ptshi ?? 0, h.pic.tb, L) : null) ??
                    (f.best_effort_timestamp != null ? toSeconds(f.best_effort_timestamp, f.best_effort_timestamphi ?? 0, h.pic.tb, L) : null)
                if (at !== null) at -= h.base
                if (at === null) at = lastVideoAt >= 0 ? lastVideoAt + frameLength : null
                if (at === null) continue
                if (lastVideoAt >= 0 && at <= lastVideoAt) at = lastVideoAt + 0.001
                lastVideoAt = at
                emitted.push(at)
            }
            if (end) break
        }
        // All 49 decoded frames of cut.avi (including the flushed final B-frame whose raw pts was AV_NOPTS_VALUE) are emitted strictly monotonically.
        assert.equal(emitted.length, 49)
        assert.ok(emitted.every((t, i) => i === 0 || t > emitted[i - 1]))
    } finally {
        terminateLibav(L)
    }
})
