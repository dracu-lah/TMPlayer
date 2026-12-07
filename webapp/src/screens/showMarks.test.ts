// The web twin of core's ShowMarksTest. `node --test src/screens/showMarks.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { episodeChoices, showChoices, type MarkSeason } from './showMarks.ts'

const ep = (messageId: number) => ({ chatId: -100, messageId })
const season = (number: number, ids: number[]): MarkSeason<{ chatId: number; messageId: number }> => ({ number, episodes: ids.map(ep) })
const seen = (...ids: number[]) => new Set(ids.map((id) => `-100:${id}`))

test('a show not started offers its season, then the whole show', () => {
    const seasons = [season(1, [1, 2, 3]), season(2, [4, 5])]
    const lines = showChoices(seasons, seasons[0], seen())
    assert.deepEqual(lines.map((l) => [l.scope, l.watched, l.episodes.length]), [['season', true, 3], ['show', true, 5]])
})

test('each line counts only what it changes, and unwatched comes once something is watched', () => {
    const seasons = [season(1, [1, 2, 3]), season(2, [4, 5])]
    const lines = showChoices(seasons, seasons[0], seen(1, 4))
    assert.deepEqual(lines.map((l) => [l.scope, l.watched, l.episodes.length]), [
        ['season', true, 2],
        ['show', true, 3],
        ['season', false, 1],
        ['show', false, 2],
    ])
})

test('one season alone is not offered twice as the whole show', () => {
    const seasons = [season(1, [1, 2])]
    const lines = showChoices(seasons, seasons[0], seen(1))
    assert.deepEqual(lines.map((l) => [l.scope, l.watched]), [['season', true], ['season', false]])
})

test('a show watched whole offers only unwatched, and an empty one nothing', () => {
    const seasons = [season(1, [1]), season(2, [2])]
    assert.deepEqual(showChoices(seasons, seasons[1], seen(1, 2)).map((l) => [l.scope, l.watched]), [['season', false], ['show', false]])
    assert.deepEqual(showChoices([], undefined, seen()), [])
})

test('five hundred episodes in one season are one line of five hundred', () => {
    const ids = Array.from({ length: 500 }, (_, i) => i + 1)
    const seasons = [season(1, ids)]
    const lines = showChoices(seasons, seasons[0], seen())
    assert.equal(lines.length, 1)
    assert.equal(lines[0].episodes.length, 500)
})

const lines = (l: { scope: string; episodes: unknown[] }[]) => l.map((x) => [x.scope, x.episodes.length])

test('an episode offers earlier and following with their counts, in the page order', () => {
    const seasons = [season(1, [1, 2, 3, 4, 5, 6, 7, 8, 9, 10])]
    const lines5 = episodeChoices(seasons, ep(5), seen())
    assert.deepEqual(lines(lines5), [['through', 5], ['following', 5]])
    assert.deepEqual(lines5[0].episodes.map((e) => e.messageId), [1, 2, 3, 4, 5])
    assert.deepEqual(lines(episodeChoices(seasons, ep(1), seen())), [['following', 9]])
    assert.deepEqual(lines(episodeChoices(seasons, ep(10), seen())), [['through', 10]])
})

test('watched episodes are left alone, and all watched offers nothing', () => {
    const seasons = [season(1, [1, 2, 3, 4, 5, 6, 7, 8, 9, 10])]
    assert.deepEqual(lines(episodeChoices(seasons, ep(5), seen(1, 2, 3, 7))), [['through', 2], ['following', 4]])
    assert.deepEqual(lines(episodeChoices(seasons, ep(5), seen(1, 2, 3, 4))), [['following', 5]])
    assert.deepEqual(episodeChoices(seasons, ep(5), seen(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)), [])
})

test('two seasons keep their own place, specials are a run of their own, one episode offers nothing', () => {
    const seasons = [season(0, [100, 101, 102]), season(1, [1, 2, 3]), season(2, [11, 12, 13])]
    // Season 2 episode 1: all of season one is earlier, no special is.
    const fromTwo = episodeChoices(seasons, ep(11), seen())
    assert.deepEqual(lines(fromTwo), [['through', 4], ['following', 2]])
    assert.ok(fromTwo.flatMap((l) => l.episodes).every((e) => e.messageId < 100))
    // A special: only specials.
    const fromSpecial = episodeChoices(seasons, ep(101), seen())
    assert.deepEqual(lines(fromSpecial), [['through', 2], ['following', 1]])
    assert.ok(fromSpecial.flatMap((l) => l.episodes).every((e) => e.messageId >= 100))
    assert.deepEqual(episodeChoices([season(1, [1])], ep(1), seen()), [])
    // Not in the show at all.
    assert.deepEqual(episodeChoices(seasons, ep(999), seen()), [])
})

test('five hundred episodes are two lines of two hundred and fifty', () => {
    const ids = Array.from({ length: 500 }, (_, i) => i + 1)
    assert.deepEqual(lines(episodeChoices([season(1, ids)], ep(250), seen())), [['through', 250], ['following', 250]])
})
