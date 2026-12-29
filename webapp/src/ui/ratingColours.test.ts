// The score labels' colours: readable on their own fill, and the same numbers as the apps' RatingColors.kt.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
const kotlin = readFileSync(new URL('../../../ui/src/shared/kotlin/com/tmplayer/ui/theme/RatingColors.kt', import.meta.url), 'utf8')

const token = (name: string) => css.match(new RegExp(`--score-${name}: (#[0-9a-f]{6});`))![1]
const app = (name: string) => `#${kotlin.match(new RegExp(`val ${name} = Color\\(0xFF([0-9A-F]{6})\\)`))![1].toLowerCase()}`

const luminance = (hex: string) =>
    [1, 3, 5]
        .map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
        .map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
        .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0)
const ratio = (a: string, b: string) => {
    const [low, high] = [luminance(a), luminance(b)].sort((x, y) => x - y)
    return (high + 0.05) / (low + 0.05)
}

test('the web table is the apps table', () => {
    for (const [web, name] of [['tmdb-fill', 'TmdbFill'], ['tmdb-green', 'TmdbGreen'], ['tmdb-blue', 'TmdbBlue'], ['anilist-fill', 'AniListFill'], ['anilist-ink', 'AniListInk']])
        assert.equal(token(web), app(name), web)
})

test('each label reads at 4.5 to 1 on its fill', () => {
    for (const [ink, fill] of [['tmdb-green', 'tmdb-fill'], ['tmdb-blue', 'tmdb-fill'], ['anilist-ink', 'anilist-fill']])
        assert.ok(ratio(token(ink), token(fill)) >= 4.5, ink)
})
