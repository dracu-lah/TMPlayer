// "Read all videos in this chat" (discovery-2026-12-22, DSC-G; the apps' MediaListViewModel.readAll):
// a page at a time, waiting out a flood wait, until the chat's start, a failed page or Stop. Pure,
// so it runs under node --test.

/** What one page asked came to: more to read, the start reached, a failure, or a flood wait in seconds. */
export type WholeStep = 'more' | 'done' | 'failed' | { wait: number }

export async function readWhole(o: {
    step: () => Promise<WholeStep>
    /** False once Stop was pressed or the chat was left: nothing more is asked. */
    alive: () => boolean
    /** The seconds now being sat out; 0 when the reading goes on. */
    waiting: (seconds: number) => void
    sleep: (ms: number) => Promise<void>
}): Promise<void> {
    while (o.alive()) {
        const got = await o.step()
        if (got === 'done' || got === 'failed' || !o.alive()) return
        if (got === 'more') continue
        o.waiting(got.wait)
        await o.sleep(got.wait * 1000 + 250)
        if (o.alive()) o.waiting(0)
    }
}
