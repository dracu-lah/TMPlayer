// Data the browser drops from the buffer ahead of the playhead (Safari's Managed Media Source may, at
// any time) is read again, rather than the picture standing still at the edge of it.
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor, openCard, openClips, playsPast } from './helpers'

test('a piece of the buffer dropped ahead is read again, and the video plays past it', async ({ page, context }) => {
    await fakeCase(context, 'subbed')
    await page.addInitScript(() => {
        const sources = [window.MediaSource, (window as { ManagedMediaSource?: typeof MediaSource }).ManagedMediaSource]
        for (const source of sources) {
            if (!source) continue
            const add = source.prototype.addSourceBuffer
            source.prototype.addSourceBuffer = function (mime: string) {
                return ((window as { fed?: SourceBuffer }).fed = add.call(this, mime))
            }
        }
    })
    await noSizeFloor(page)
    await openClips(page)
    await openCard(page, 'Subtitled Clip')
    await playsPast(page, 1)
    const dropped = await page.evaluate(async () => {
        const video = document.querySelector('video')!
        const fed = (window as unknown as { fed: SourceBuffer }).fed
        while (fed.updating) await new Promise((r) => setTimeout(r, 5))
        const from = video.currentTime + 2
        fed.remove(from, from + 6)
        video.playbackRate = 2
        return from
    })
    await playsPast(page, dropped + 8)
})
