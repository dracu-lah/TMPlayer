import { createResource, For, onMount, Show } from 'solid-js'
import './end.css'
import { t } from '../i18n'
import { progress } from '../store'
import { lastHome } from '../store/homeSeen'
import { Card, tileCard } from '../screens/VideoList'
import { noRows, selectEndRows, type EndRows } from './endRows'
import type { Tile, VideoItem, WatchInfo } from '../tg/types'

/**
 * The screen after the last video there is (HX107), over the paused last frame: a calm card that
 * says it ended, Replay and Back, and under it More from this chat, Recently added and the next
 * series. The rows come from what the page holds (the watch page's other cards, Home as last
 * drawn), never from Telegram; an empty row is not drawn. A card plays its video at once, in
 * place of this one (the history entry is replaced, so Back returns to where the player opened).
 */
export function EndScreen(props: { item: VideoItem; info: WatchInfo | null; onReplay: () => void; onBack: () => void }) {
    let replay!: HTMLButtonElement
    // Never rejects: a failure anywhere (the progress call, a malformed tile, the selection) hides the rows
    // and leaves the card with Replay and Back, and a resource in the error state would throw when read.
    const [rows] = createResource<EndRows>(async () => {
        try {
            const seen = await progress().catch(() => ({ watched: [] as string[], started: [] as string[] }))
            const home = lastHome()?.rows.find((row) => row.kind === 'recent' && row.asRow) ?? lastHome()?.rows.find((row) => row.kind === 'recent')
            return selectEndRows({
                current: props.item,
                own: (props.info?.seasons ?? []).flatMap((season) => season.episodes.map((e) => e.item)),
                ownTitle: props.info?.episode?.show ?? null,
                chat: props.info?.more ?? [],
                recent: home?.tiles ?? [],
                watched: new Set(seen.watched),
            })
        } catch {
            return noRows()
        }
    })
    const shown = () => rows() ?? noRows()
    const episode = () => !!props.info?.episode
    const title = () => props.info?.episode?.code ?? props.info?.title ?? props.item.title
    // The remote or the keyboard starts on Replay; a touch has no focus to start from.
    onMount(() => replay.focus({ preventScroll: true }))
    return (
        <div class="pc-end" role="dialog" aria-label={t('player.end_finished', { title: title() })}>
            <div class="pc-end-scroll">
                <div class="pc-end-card">
                    <h2>{t('player.end_finished', { title: title() })}</h2>
                    <Show when={episode() && props.info?.episode?.show}>{(show) => <p class="pc-end-show">{show()}</p>}</Show>
                    <Show when={shown().seriesComplete}>
                        <p class="pc-end-done">{t('player.end_series_done')}</p>
                    </Show>
                    <div class="pc-end-actions">
                        <button type="button" class="primary" ref={replay} onClick={props.onReplay}>{t('player.end_replay')}</button>
                        <button type="button" onClick={props.onBack}>{episode() ? t('player.end_back_series') : t('player.end_back')}</button>
                    </div>
                </div>
                <EndRow title={t('player.end_more_chat')} tiles={shown().more} />
                <EndRow title={t('player.end_recent')} tiles={shown().recent} />
                <Show when={shown().nextSeries}>{(next) => <EndRow title={t('player.end_next_series')} tiles={[next()]} />}</Show>
            </div>
        </div>
    )
}

/** One row of cards, hidden when it has none. */
function EndRow(props: { title: string; tiles: Tile[] }) {
    return (
        <Show when={props.tiles.length}>
            <section class="pc-end-row">
                <h3>{props.title}</h3>
                <ul class="strip">
                    <For each={props.tiles}>
                        {(tile) => (
                            <li>
                                <Card card={tileCard(tile, true)} direct replace />
                            </li>
                        )}
                    </For>
                </ul>
            </section>
        </Show>
    )
}
