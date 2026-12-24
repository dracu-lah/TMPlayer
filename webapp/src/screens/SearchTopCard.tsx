// The strong title match over the rest of a search's answer (T3.49, T3.54): its picture, kind, title and facts, with Play.
import { t } from '../i18n'
import type { Tile } from '../tg/types'
import { isFilmTile } from '../ui/searchPalette'
import { factsLine } from '../ui/dot'
import { askOf } from './posters'
import { CardArt, tileCard } from './VideoList'

/**
 * The card itself opens the video's page and Play plays it. In the palette the field keeps the keyboard
 * (`focusable` false: the arrows reach the card as a line, Enter opens it, Ctrl+Enter plays it); on the
 * Search page both buttons are Tab stops.
 */
export function SearchTopCard(props: { tile: Tile; on?: boolean; focusable?: boolean; onOpen: () => void; onPlay: () => void }) {
    const card = () => tileCard(props.tile, true)
    const kind = () => (props.tile.kind === 'show' ? t('grid.filter_shows') : isFilmTile(props.tile) ? t('search.films_heading') : t('search.videos_heading'))
    const tab = () => (props.focusable === false ? -1 : undefined)
    return (
        <section class="search-top-card" aria-label={t('search.sort_best')} aria-current={props.on ? 'true' : undefined}>
            <button type="button" class="search-top-main" tabindex={tab()} onClick={() => props.onOpen()}>
                <span class="search-top-art">
                    <CardArt own={props.tile.item} storyboard={props.tile.item.storyboard} thumb={props.tile.item.thumb} cover={props.tile.item.cover} title={props.tile.title} poster={askOf(props.tile.item)} badge={null} bare />
                </span>
                <span class="search-top-meta">
                    <span class="search-top-kind">{kind()}</span>
                    <span class="search-top-title">{card().title}</span>
                    {card().facts ? <span class="search-top-facts">{factsLine(card().facts)}</span> : null}
                </span>
            </button>
            <button type="button" class="primary search-top-play" tabindex={tab()} onClick={() => props.onPlay()}>
                {t('common.play')}
            </button>
        </section>
    )
}
