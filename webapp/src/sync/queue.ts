// One sync at a time, as the apps' lock does (HX96 review). A plain ask while a run goes waits for
// that run. An ask that carries the viewer's own act (an answer, a restore, a replace, Sync now) is
// never dropped: it runs right after, and further such asks join it, the later options winning. Before,
// an answer given while a run went was lost, and that run's question came back.

export interface OneAtATime<O, R> {
    ask(o: O): Promise<R>
    /** The run under way, or null. */
    busy(): Promise<R> | null
}

export function oneAtATime<O extends object, R>(run: (o: O) => Promise<R>, carries: (o: O) => boolean): OneAtATime<O, R> {
    let busy: Promise<R> | null = null
    let queued: { o: O; run: Promise<R> } | null = null
    const ask = (o: O): Promise<R> => {
        if (busy) {
            if (!carries(o)) return busy
            if (queued) {
                queued.o = { ...queued.o, ...o }
                return queued.run
            }
            const next: { o: O; run: Promise<R> } = { o, run: busy }
            next.run = busy
                .catch(() => null)
                .then(() => {
                    if (queued === next) queued = null
                    return ask(next.o)
                })
            queued = next
            return next.run
        }
        const current: Promise<R> = run(o).finally(() => {
            if (busy === current) busy = null
        })
        busy = current
        return current
    }
    return { ask, busy: () => busy }
}
