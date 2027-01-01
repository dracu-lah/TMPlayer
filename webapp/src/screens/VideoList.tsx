import { trackCardParallax } from '../ui/cardParallax'
import { createEffect, createMemo, createResource, createSignal, For, onCleanup, Show, untrack, useContext } from 'solid-js'
import { A, useNavigate } from '@solidjs/router'
import { MoreVerticalIcon, PlayCircleIcon, PlayIcon, StarIcon } from '@hugeicons/core-free-icons'
import { Icon } from '../ui/Icon'
import { resumes, settings, watchedTick } from '../store'
import { hasOwnPoster, ownPosterUrl } from '../store/ownPoster'
import { AskGate, useCardThumb, useOnScreen } from './cardAsk'
import { coverBackground } from './cover'
import { isPromoCover, useObservedCovers } from './promo'
import { askOf, keptDetails, keptRating, loadBackdrop, loadPoster, peekBackdrop, peekPoster, posterKey, posterSizeFor, type KeptDetails } from './posters'
import { peekThumb } from './thumbs'
import { Rating } from '../ui/Rating'
import { warmDataCentres, warmFile } from '../stream/reader'
import { formatNumber, language, t } from '../i18n'
import { form } from '../form'
import { blurredNow, reveal } from '../ui/sensitive'
import { SensitiveVeil } from '../ui/SensitiveVeil'
import { cardLayout, rowLayout, VirtualGrid } from '../ui/VirtualGrid'
import { cleanCertification, cleanGenres, cleanRuntime, cleanStory, cleanYear, progressChip, scoreText } from '../ui/detailRow'
import './detailRows.css'
import { showFacts } from './showFacts'
import { sameKeys, stableCards } from './stableCards'
export { stableCards }
import { cardMenu, rememberCard } from '../ui/CardMenu'
import { placeSponsored } from './placeSponsored'
import { SponsoredCard } from './Sponsored'
import type { SponsoredItem, Storyboard, Tile, VideoItem } from '../tg/types'
import { TilePreview } from './TilePreview'
import { fastOn } from '../ui/fastState'
import type { PosterAsk } from '../rules'
import { dot, factsLine } from '../ui/dot'
import { fitFacts } from '../ui/fitFacts'
import { continueWords } from './continueWords'

export function size(bytes: number): string {
    if (bytes >= 1e9) return t('format.size_gb', { size: formatNumber(bytes / 1e9, { minimumFractionDigits: 1, maximumFractionDigits: 1 }) })
    return t('format.size_mb', { size: formatNumber(Math.max(1, Math.round(bytes / 1e6))) })
}

/** SeekMath.clock: 1:05, 1:02:03. */
export function clock(seconds: number): string {
    const s = Math.max(0, Math.floor(seconds))
    const h = Math.floor(s / 3600)
    const m = Math.floor((s % 3600) / 60)
    const sec = String(s % 60).padStart(2, '0')
    return h ? `${h}:${String(m).padStart(2, '0')}:${sec}` : `${m}:${sec}`
}

/** The app's short length: 24m, 1h 52m. */
export function shortLength(seconds: number): string {
    if (!seconds) return ''
    const m = Math.max(1, Math.round(seconds / 60))
    return m >= 60 ? t('format.hours_minutes', { hours: formatNumber(Math.floor(m / 60)), minutes: formatNumber(m % 60) }) : t('format.minutes', { minutes: formatNumber(m) })
}

export const watchPath = (v: Pick<VideoItem, 'chatId' | 'messageId'>) => `/watch/${v.chatId}/${v.messageId}`
/** A video's page before it plays (the apps' detail), at `/video/<chat>/<message>`. */
export const detailPath = (v: Pick<VideoItem, 'chatId' | 'messageId'>) => `/video/${v.chatId}/${v.messageId}`
/**
 * Where a card goes: its detail page, as the apps open a card (the TV's too, since the app's Open a
 * video's page first is on by default); `direct` (Continue watching) plays at once. On a TV the
 * remote's Play key plays any card at once (tv/focus.ts).
 */
const cardPath = (v: VideoItem, direct?: boolean) => (direct ? watchPath(v) : detailPath(v))

/**
 * The art of a portrait card, as the app draws a video's (MediaArt, PosterArt): the frame cropped
 * to fill the 2:3 card (HX46: no letterbox over a blurred copy), on the title's cover gradient
 * with a faint play mark in its middle until a picture is in, or where there is none. The name is
 * written once, under the card (HX39), never on the art too. With posters on (Settings), TMDB's
 * poster for the video's title fades in over all of that when there is one, as the app's
 * PosterArt does. A lookup that fails, or posters turned off, leaves the thumbnail. On a desktop,
 * a pointer over the card shows Play in the middle, which plays at once past the video's page
 * (the desktop app's poster hover).
 */
export function CardArt(props: { own?: { chatId: number; messageId: number; sensitive?: boolean }; storyboard?: Storyboard | null; thumb: string | null; cover?: string | null; title: string; poster: PosterAsk | null; tile?: string; badge?: string | null; progress?: number; onPlay?: (e: MouseEvent) => void; bare?: boolean; onLooked?: () => void }) {
    let el!: HTMLDivElement
    // An 18+ video's pictures stay blurred, its storyboard unread, until shown (ui/sensitive.ts).
    const blurred = () => blurredNow(props.own)
    const initThumb = isPromoCover(props.cover) ? null : peekThumb(props.thumb)
    const [src, setSrc] = createSignal<string | null>(initThumb)
    const [thumbCached, setThumbCached] = createSignal(!!initThumb)
    // Card shape set to Landscape: a row's or a grid's card takes the wide picture, asked once it is on screen.
    const initPoster = settings().posters && !settings().cardsLandscape ? (peekPoster(props.poster) ?? null) : null
    // A poster standing in on a wide card is shown whole, never cropped or stretched.
    const [fitted, setFitted] = createSignal(false)
    const [picture, setPicture] = createSignal<string | null>(initPoster)
    const [posterCached, setPosterCached] = createSignal(!!initPoster)
    const thumbKey = createMemo(() => props.thumb)
    const skipThumb = createMemo(() => isPromoCover(props.cover))
    // Asked once the card is on screen (and its Home row has stayed there), taken back when it leaves (HX54).
    // Not asked when it is an uploader's advert (promo.ts): the cover gradient stands in.
    const { seen } = useCardThumb({
        el: () => el,
        thumb: thumbKey,
        skip: skipThumb,
        open: useContext(AskGate),
        onUrl: (url) => {
            if (url === src()) return
            setThumbCached(false)
            setSrc(url)
        },
    })
    // The ask a wide card has had TMDB's answer to (see the score below).
    const [answered, setAnswered] = createSignal<string | null>(null)
    const ownKey = createMemo(() => (props.own && hasOwnPoster(props.own.chatId, props.own.messageId) ? `${props.own.chatId}:${props.own.messageId}` : ''))
    const askKey = createMemo(() => posterKey(props.poster))
    let lastIdentity = ownKey() || askKey()
    createEffect(() => {
        const own = ownKey()
        const key = askKey()
        const wide = settings().cardsLandscape && !!el.closest('.cards, .strip')
        const identity = (own || key) + (wide ? ':wide' : '')
        const on = seen()
        const enabled = settings().posters
        // The picture the viewer chose for this video ("Fix this video"), kept in this browser: over TMDB's, and shown with posters off too.
        if (own) {
            if (!on) return
            setFitted(wide)
            lastIdentity = identity
            const target = untrack(() => props.own!)
            let live = true
            void ownPosterUrl(target.chatId, target.messageId).then((url) => {
                if (!live || !url || url === picture()) return
                setPosterCached(false)
                setPicture(url)
            })
            return onCleanup(() => (live = false))
        }
        if (!enabled) {
            lastIdentity = identity
            setAnswered(null)
            setPicture(null)
            return
        }
        if (!key) {
            if (identity !== lastIdentity) {
                lastIdentity = identity
                setPicture(null)
            }
            return
        }
        if (!on) return
        const ask = untrack(() => props.poster)
        if (!ask) return
        // The size the card is drawn at, so a phone's small cards take the lighter file.
        const size = posterSizeFor(el.clientWidth)
        const wideSize = el.clientWidth * Math.min(2, globalThis.devicePixelRatio || 1) <= 320 ? 'w300' : 'w780'
        const hasThumb = !!props.thumb && !untrack(skipThumb)
        // The wide picture; with none, the video's own frame stays, and only a card with no frame takes the poster.
        const load = () =>
            !wide
                ? loadPoster(ask, size)
                : loadBackdrop(ask, wideSize).then((url) => {
                      setFitted(!url)
                      return url || hasThumb ? url : loadPoster(ask, size)
                  })
        const kept = wide ? peekBackdrop(ask, wideSize) : peekPoster(ask, size)
        // A kept "no wide picture" on a card with no frame still has the poster to ask for.
        const cached = wide && kept === null && !hasThumb ? undefined : kept
        if (wide && cached) setFitted(false)
        if (cached !== undefined) {
            lastIdentity = identity
            if (cached !== picture()) {
                setPosterCached(true)
                setPicture(cached)
            }
            if (wide) setAnswered(key)
            if (cached) untrack(() => props.onLooked?.())
            return
        }
        if (identity !== lastIdentity) {
            lastIdentity = identity
            setPicture(null)
        }
        let live = true
        againOnce(
            load,
            (url) => {
                if (!live) return
                if (url !== picture()) {
                    setPosterCached(false)
                    setPicture(url)
                }
                // The answer is kept by now: a detail row beside the art reads its story from it.
                if (wide) setAnswered(key)
                props.onLooked?.()
            },
            () => !live,
        )
        onCleanup(() => (live = false))
    })
    // The title's one score, once TMDB has answered for the card and only from what this browser keeps.
    const [score, setScore] = createSignal<number | null>(null)
    createEffect(() => {
        const key = askKey()
        // A wide card with no backdrop keeps its frame and has no picture, yet TMDB did answer.
        if (!key || (!picture() && answered() !== key)) return void setScore(null)
        const ask = untrack(() => props.poster)
        if (!ask) return void setScore(null)
        let live = true
        keptRating(ask).then((r) => live && setScore(r), () => {})
        onCleanup(() => (live = false))
    })
    return (
        // The desktop's cover gradient for the title under everything, so a card waiting for its
        // frame or poster, or one with neither, is never a grey box.
        <div class="card-art" classList={{ posted: !!picture(), progressed: !!props.progress, blurred: blurred() }} ref={el} title={picture() ? props.title : undefined} style={{ background: coverBackground(props.title) }}>
            {/* Under the pictures, so it shows only on the bare cover (GeneratedCover's play mark). */}
            <span class="card-mark" aria-hidden="true">
                <Icon icon={PlayCircleIcon} size={56} />
            </span>
            <Show when={src() && !skipThumb()}>
                <img class="card-thumb" classList={{ cached: thumbCached() }} src={src()!} alt="" decoding="async" width="320" height="180" />
            </Show>
            <Show when={picture()}>
                <img class="card-poster" classList={{ cached: posterCached(), fitted: fitted() }} src={picture()!} alt="" decoding="async" width="300" height="450" />
            </Show>
            {/* Telegram's storyboard stepped through on a card pointed at or focused a moment (TP3), under the card's marks. */}
            <TilePreview storyboard={blurred() || fastOn() ? null : props.storyboard} art={() => el} />
            <Show when={props.own}>{(own) => <SensitiveVeil item={own()} />}</Show>
            {/* The resolution pill (FormatBadge on a poster tile): 720p and up, only when known; text, not a control. */}
            <Show when={props.tile && !props.bare}>
                <span class="card-format">{props.tile}</span>
            </Show>
            {/* What the card is when it is not a plain video, from the app's rules: "5 parts", "ZIP". Top start, text, not a control. */}
            <Show when={props.badge}>
                <span class="card-part">{props.badge}</span>
            </Show>
            <Show when={score() && !props.bare}>
                <Rating class={props.progress ? 'card-score lifted' : 'card-score'} value={score()!} site="TMDB" size={11} />
            </Show>
            <Show when={props.progress}>
                <div class="card-progress">
                    <div style={{ width: `${Math.min(100, props.progress! * 100)}%` }} />
                </div>
            </Show>
            <Show when={props.onPlay}>
                {/* Shown by the stylesheet only on a desktop's hover; a span, since the card is a link already. */}
                <span class="card-hover" aria-hidden="true">
                    <span class="card-more" title={t('common.more_options')} onClick={(e) => (e.preventDefault(), e.stopPropagation(), e.currentTarget.closest('a')?.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true })))}>
                        <Icon icon={MoreVerticalIcon} size={20} />
                    </span>
                    <span class="card-play" title={t('common.play')} onClick={(e) => props.onPlay!(e)}>
                        <Icon icon={PlayIcon} size={24} />
                    </span>
                </span>
            </Show>
        </div>
    )
}

/**
 * A card's picture asked again once, a few seconds after a failed ask: the first cards on Home are
 * asked while the connection is still coming up, and one lost answer then left them on their cover
 * for good (HX18). A second failure leaves the cover, as a missing picture does.
 */
const AGAIN_MS = 4_000
function againOnce<T>(ask: () => Promise<T>, done: (value: T) => void, stopped: () => boolean) {
    ask().then(done, () => {
        window.setTimeout(() => {
            if (!stopped()) ask().then((v) => !stopped() && done(v), () => {})
        }, AGAIN_MS)
    })
}

/** One portrait card: what it is called, what it plays and its line of facts. */
export interface CardData {
    key: string
    title: string
    item: VideoItem
    facts: string
    /** How many versions the card stands for (HX38): the same count its page lists. */
    versions?: number
    /** The mark over the picture's top start corner for a video cut into parts or kept in an archive. */
    badge?: string | null
    /** The same as a picture card wears it: a whole video's part count left out, as the apps' posters. */
    posterBadge?: string | null
    /** The chat the video is in, where cards come from several (a detail row names it). */
    chat?: string
    /** A show's tile: its menu has no Rename (a title belongs to one video, renamed from its own page). */
    show?: boolean
}


/**
 * The facts a card gives up first where its line does not fit (the apps' order: size, then length). The count of
 * versions is never one of them: a card that folds copies gives up its chat's name instead.
 */
const leastFirst = (v: VideoItem, versions = 1) => [size(v.size), shortLength(v.duration), versions > 1 ? v.chat : ''].filter(Boolean)

/** A video on its own: its chat (where cards come from several), size and length. */
export function videoCard(v: VideoItem, showChat = true): CardData {
    return { key: v.key, title: v.title, item: v, facts: [showChat ? v.chat : '', size(v.size), shortLength(v.duration)].filter(Boolean).join(dot), ...(showChat && v.chat ? { chat: v.chat } : {}) }
}

/** A tile of a shelf: a show with its seasons and episodes, or a file with its parts; `showChat` where cards come from several chats. */
export function tileCard(tile: Tile, showChat = false, allRead = true): CardData {
    const v = tile.item
    const facts =
        tile.kind === 'show'
            ? showFacts(tile.seasons, tile.episodes, allRead, t)
            : [
                  showChat ? v.chat : '',
                  tile.parts > 1 ? t('grid.parts_count', { count: tile.parts }) : size(v.size),
                  shortLength(v.duration),
                  // One count with the page's list of copies (VideoCopies.versionCount): the same file posted twice counts once.
                  tile.versions > 1 ? t('detail.versions', { count: tile.versions }) : '',
              ]
                  .filter(Boolean)
                  .join(dot)
    return { key: tile.key, title: tile.title, item: v, facts, ...(showChat && v.chat ? { chat: v.chat } : {}), versions: tile.kind === 'file' ? tile.versions : 1, badge: tile.badge ?? null, posterBadge: tile.posterBadge ?? null, ...(tile.kind === 'show' ? { show: true } : {}) }
}

/** Where each video was left, for the line on its card. */
export function useProgress(): (v: VideoItem) => number | undefined {
    const [left] = createResource(() => ({ tick: watchedTick() }), async () => new Map((await resumes()).map((r) => [`${r.chatId}:${r.messageId}`, r])))
    return (v: VideoItem) => {
        const r = left()?.get(`${v.chatId}:${v.messageId}`)
        const total = r?.length || v.duration
        return r && total ? r.position / total : undefined
    }
}

// A card pointed at for 250 ms, focused, or pressed starts fetching its file's head and tail.
let hoverTimer = 0
const intent = (v: VideoItem) => {
    clearTimeout(hoverTimer)
    hoverTimer = window.setTimeout(() => warmFile(v), 250)
}

/** What every card's link does: warm the file on intent, keep the video it stands for for the page it opens. */
function cardLink(item: VideoItem, direct?: boolean, replace?: boolean, history?: boolean, versions?: number, shown?: string | null) {
    return {
        // The right click and long press menu on every card. A TV remote has no pointer, but its hold of OK and its
        // context key dispatch the same contextmenu event (tv/focus.ts), so the menu opens there too (WP-14).
        ...cardMenu(item, !!history, versions ?? 1, shown),
        href: cardPath(item, direct),
        state: { video: item },
        // The router looks whether the attribute is there, and false would be written as one.
        replace: replace || undefined,
        // An 18+ card's first press shows its picture and stays; the next opens it (Enter, OK and a tap all arrive as a click).
        onClick: (e: MouseEvent) => {
            if (!blurredNow(item)) return
            e.preventDefault()
            reveal(item)
        },
        onPointerEnter: () => intent(item),
        onPointerLeave: () => clearTimeout(hoverTimer),
        onFocus: (e: FocusEvent) => {
            intent(item)
            // The card the grid header's Options button acts on (a TV only).
            if (form() === 'tv') rememberCard(item, !!history, versions ?? 1, shown === undefined ? item.name : shown, e.currentTarget as HTMLElement)
        },
        // A touch may be the start of a scroll: the watch page warms the file once it opens.
        onPointerDown: (e: PointerEvent) => e.pointerType === 'mouse' && warmFile(item),
    }
}

/** One portrait card, which opens the video's page (or plays it, from Continue watching). */
export function Card(props: { card: CardData; progress?: number; replace?: boolean; direct?: boolean; history?: boolean; row?: boolean }) {
    const navigate = useNavigate()
    // The hover's Play: plays at once, past the video's page, as a double click does in the desktop app.
    const play = (e: MouseEvent) => {
        e.preventDefault()
        e.stopPropagation()
        if (blurredNow(props.card.item)) return void reveal(props.card.item)
        navigate(watchPath(props.card.item), { state: { video: props.card.item } })
    }
    return (
        <A class="card" {...cardLink(props.card.item, props.direct, props.replace, props.history, props.card.versions, props.card.show ? null : props.card.title)}>
            <CardArt own={props.card.item} storyboard={props.card.item.storyboard} thumb={props.card.item.thumb} cover={props.card.item.cover} title={props.card.title} poster={askOf(props.card.item)} tile={props.card.item.tile} badge={props.card.posterBadge} progress={props.progress} onPlay={play} />
            {/* Under the card: the facts right under the name; room for two lines of it is kept at the foot, so the pictures line up along a row. */}
            <div class="card-words">
                <div class="card-name">{props.card.title}</div>
                <div class="card-facts" ref={(el) => fitFacts(el, () => props.card.facts, () => leastFirst(props.card.item, props.card.versions))} />
            </div>
            {/* A row's length, on the foot of its small picture (the compact list, CSS .compact-list). */}
            <Show when={props.row && props.card.item.duration > 0}>
                <span class="row-duration">{clock(props.card.item.duration)}</span>
            </Show>
        </A>
    )
}

/**
 * One video as a row (the Details layout, the apps' DetailRow): the 2:3 picture at a fixed width, the
 * name, then one line of year, length, age rating and genres with the score, a two-line story, and
 * chips for quality, size, copies and where it was left; Play beside it plays at once. The row opens
 * the video's page as a card does, and its menu is the card's. The words come only from what this
 * browser keeps of the title's answer (never one lookup per row), so a video with no match is
 * its cleaned name, size, length and quality, with no gap where a story would be.
 */
export function DetailCard(props: { card: CardData; progress?: number; replace?: boolean; direct?: boolean; history?: boolean }) {
    let el!: HTMLDivElement
    const [kept, setKept] = createSignal<KeptDetails | null>(null)
    const [looked, setLooked] = createSignal(0)
    const onScreen = useOnScreen(() => el)
    const askKey = createMemo(() => posterKey(askOf(props.card.item)))
    createEffect(() => {
        const key = askKey()
        looked()
        if (!onScreen() || !key || !settings().posters) return void setKept(null)
        const ask = untrack(() => askOf(props.card.item))
        if (!ask) return void setKept(null)
        let live = true
        keptDetails(ask).then((d) => live && setKept(d), () => {})
        onCleanup(() => (live = false))
    })
    const item = () => props.card.item
    const title = () => props.card.title.trim() || t('grid.row_untitled')
    const year = () => cleanYear(kept()?.year) ?? cleanYear(item().poster?.year)
    const score = () => scoreText(kept()?.rating, language())
    const story = () => cleanStory(kept()?.overview)
    const runtime = () => {
        const m = cleanRuntime(kept()?.runtime)
        return m ? shortLength(m * 60) : ''
    }
    const info = () => [year(), runtime(), cleanCertification(kept()?.certification), cleanGenres(kept()?.genres).join(', ')].filter(Boolean).join(dot)
    const stopped = () => progressChip(props.progress)
    const progressText = () => {
        const p = stopped()
        if (p.kind === 'watched') return t('common.watched')
        if (p.kind !== 'left') return ''
        return item().duration > 0 ? t('grid.stopped_at', { time: clock((props.progress ?? 0) * item().duration) }) : t('grid.percent_watched', { percent: p.percent })
    }
    // A show's tile has no size of its own: its seasons and episodes are its facts.
    const chips = createMemo(() => {
        const c = props.card
        const v = item()
        const out: string[] = []
        if (c.show) out.push(c.facts)
        else {
            if (v.tile) out.push(v.tile)
            if (c.badge) out.push(c.badge)
            else if (v.size > 0) out.push(size(v.size))
            if (v.duration > 0 && !runtime()) out.push(shortLength(v.duration))
            if ((c.versions ?? 1) > 1) out.push(t('detail.versions', { count: c.versions! }))
        }
        if (c.chat) out.push(c.chat)
        return out
    })
    // One spoken label for the row, as the apps' row has; Play is its own button.
    const spoken = () => [title(), year(), ...chips(), progressText(), score() ? t('metadata.score_out_of_ten', { site: 'TMDB', score: score()! }) : ''].filter(Boolean).join(', ')
    return (
        <div class="drow" ref={el}>
            <A class="card drow-body" aria-label={spoken()} {...cardLink(item(), props.direct, props.replace, props.history, props.card.versions, props.card.show ? null : props.card.title)}>
                <div class="drow-art">
                    <CardArt own={item()} storyboard={item().storyboard} thumb={item().thumb} cover={item().cover} title={props.card.title} poster={askOf(item())} badge={null} progress={props.progress} bare onLooked={() => setLooked(looked() + 1)} />
                </div>
                <div class="drow-text" aria-hidden="true">
                    <div class="drow-title">{title()}</div>
                    <Show when={score() || info()}>
                        <div class="drow-info">
                            <Show when={score()}>
                                <span class="drow-score">
                                    <Icon icon={StarIcon} size={14} />
                                    {score()}
                                </span>
                            </Show>
                            <Show when={info()}>
                                <span class="drow-line">{factsLine(info())}</span>
                            </Show>
                        </div>
                    </Show>
                    <Show when={story()}>
                        <p class="drow-story">{story()}</p>
                    </Show>
                    <div class="drow-chips">
                        <For each={chips()}>{(chip, i) => <span class="drow-chip" classList={{ quality: i() === 0 && !!item().tile && chip === item().tile }}>{chip}</span>}</For>
                        <Show when={progressText()}>
                            <span class="drow-chip going">{progressText()}</span>
                        </Show>
                    </div>
                </div>
            </A>
            <A class="drow-play" href={watchPath(item())} state={{ video: item() }} replace={props.replace || undefined} aria-label={t('grid.row_play', { title: title() })} title={t('common.play')} onClick={() => clearTimeout(hoverTimer)}>
                <Icon icon={PlayIcon} size={22} />
            </A>
        </div>
    )
}

/** Where a video was left: how far through, and how long is left. */
export interface Left {
    fraction: number
    seconds: number
}

/** Where each video was left, as its Continue watching card says it. */
export function useLeft(): (v: VideoItem) => Left | undefined {
    const [left] = createResource(() => ({ tick: watchedTick() }), async () => new Map((await resumes()).map((r) => [`${r.chatId}:${r.messageId}`, r])))
    return (v: VideoItem) => {
        const r = left()?.get(`${v.chatId}:${v.messageId}`)
        const total = r?.length || v.duration
        return r && total ? { fraction: Math.min(1, r.position / total), seconds: Math.max(0, total - r.position) } : undefined
    }
}

/**
 * A Continue watching card (ContinueCardArt): the picture across 16:9 under the tile's foot fade,
 * how long is left in a chip at its top end, a pill of progress along its foot, and under it the
 * name ("S1 E3  ·  Harbour Notes") over the chat and size. It plays the video at once.
 */
export function ContinueCard(props: { item: VideoItem; left?: Left }) {
    let el!: HTMLDivElement
    const initThumb = isPromoCover(props.item.cover) ? null : peekThumb(props.item.thumb)
    const [src, setSrc] = createSignal<string | null>(initThumb)
    const [thumbCached, setThumbCached] = createSignal(!!initThumb)
    const initWide = settings().posters ? (peekBackdrop(askOf(props.item)) ?? null) : null
    const [wide, setWide] = createSignal<string | null>(initWide)
    const [wideCached, setWideCached] = createSignal(!!initWide)
    const thumbKey = createMemo(() => props.item.thumb)
    const skipThumb = createMemo(() => isPromoCover(props.item.cover))
    const { seen } = useCardThumb({
        el: () => el,
        thumb: thumbKey,
        skip: skipThumb,
        open: useContext(AskGate),
        onUrl: (url) => {
            if (url === src()) return
            setThumbCached(false)
            setSrc(url)
        },
    })
    const askKey = createMemo(() => posterKey(askOf(props.item)))
    let lastKey = askKey()
    // The title's own wide picture where TMDB has one (OnlineArt), the video's frame until then.
    createEffect(() => {
        const key = askKey()
        const on = seen()
        const enabled = settings().posters
        if (!enabled) {
            lastKey = key
            setWide(null)
            return
        }
        if (!key) {
            if (key !== lastKey) {
                lastKey = key
                setWide(null)
            }
            return
        }
        if (!on) return
        const ask = untrack(() => askOf(props.item))
        if (!ask) return
        const cached = peekBackdrop(ask)
        if (cached !== undefined) {
            lastKey = key
            if (cached !== wide()) {
                setWideCached(true)
                setWide(cached)
            }
            return
        }
        if (key !== lastKey) {
            lastKey = key
            setWide(null)
        }
        let live = true
        loadBackdrop(ask).then(
            (url) => {
                if (!live || url === wide()) return
                setWideCached(false)
                setWide(url)
            },
            () => {},
        )
        onCleanup(() => (live = false))
    })
    // An episode is a card for its show (HX109): the show's name, and "S2 E4" first on the facts line.
    const words = () => continueWords(props.item.name, t('series.episode_short', { season: 0, episode: 0 }), t('series.episode_range', { season: 0, first: 0, last: 0 }))
    const facts = () => [words().line, props.item.chat, size(props.item.size)].filter(Boolean).join(dot)
    return (
        <A class="card continue-card" {...cardLink(props.item, true, undefined, form() !== 'tv', undefined, props.item.name.includes(dot) ? null : props.item.name)}>
            <div class="continue-art" classList={{ blurred: blurredNow(props.item) }} ref={(art) => ((el = art), trackCardParallax(art))} style={skipThumb() ? { background: coverBackground(props.item.title) } : undefined}>
                <Show when={src() && !skipThumb()}>
                    <img class="continue-img" classList={{ cached: thumbCached() }} src={src()!} alt="" decoding="async" />
                </Show>
                <Show when={wide()}>
                    <img class="continue-img" classList={{ cached: wideCached() }} src={wide()!} alt="" decoding="async" />
                </Show>
                <div class="continue-scrim" />
                <Show when={props.left && props.left.seconds > 0}>
                    <span class="tile-badge">{t('browse.time_left', { time: shortLength(props.left!.seconds) })}</span>
                </Show>
                <Show when={props.left}>
                    <div class="pill-progress" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow={Math.round(props.left!.fraction * 100)}>
                        <div style={{ width: `${Math.max(props.left!.fraction * 100, 3)}%` }} />
                    </div>
                </Show>
                <SensitiveVeil item={props.item} />
            </div>
            <div class="continue-name">{words().title}</div>
            <div class="card-facts" ref={(el) => fitFacts(el, facts, () => leastFirst(props.item))} />
        </A>
    )
}

/** Once a list has drawn, connect to the data centres its files live in. */
export function useWarmDataCentres(items: () => VideoItem[]) {
    let dcTimer = 0
    createEffect(() => {
        const list = items().slice(0, 20)
        clearTimeout(dcTimer)
        if (list.length) dcTimer = window.setTimeout(() => warmDataCentres(list), 1500)
    })
    onCleanup(() => clearTimeout(dcTimer))
}

const isSponsored = (e: CardData | SponsoredItem): e is SponsoredItem => !('item' in e)

/**
 * A grid of portrait cards, drawn a few rows at a time. `onEnd` asks for more near the foot. A
 * channel's sponsored messages take rows of their own, spaced as Telegram asks.
 */
export function VideoList(props: { cards: CardData[]; label?: string; onEnd?: () => void; onViewerEnd?: () => void; sponsored?: SponsoredItem[]; sponsoredBetween?: number }) {
    useWarmDataCentres(() => props.cards.map((c) => c.item))
    useObservedCovers(() => props.cards.map((c) => c.item))
    onCleanup(() => clearTimeout(hoverTimer))
    const progress = useProgress()
    // The grid's columns, so a sponsored message never leaves a hole in a row.
    const [cols, setCols] = createSignal(1)
    const entries = createMemo(() => placeSponsored(props.cards, props.sponsored ?? [], props.sponsoredBetween ?? 0, cols()))
    const entryKey = (e: CardData | SponsoredItem) => (isSponsored(e) ? `ad:${e.id}` : `c:${e.key}`)
    const entryKeys = createMemo(() => entries().map(entryKey), [] as string[], { equals: sameKeys })
    const entryByKey = createMemo(() => new Map(entries().map((e) => [entryKey(e), e])))
    // The Details layout (Sort and filter > Layout, kept on this device): one row per video, a few across on a wide screen.
    const rows = () => settings().videoLayout === 'details'
    return (
        <VirtualGrid items={entryKeys()} layout={rows() ? rowLayout : cardLayout} rowClass={rows() ? 'drows' : 'cards'} label={props.label} onEnd={props.onEnd} onViewerEnd={props.onViewerEnd} onColumns={setCols} wide={(k) => k.startsWith('ad:')}>
            {(key) => {
                let kept: CardData | SponsoredItem
                const entry = () => (kept = entryByKey().get(key) ?? kept)
                if (key.startsWith('ad:')) return <SponsoredCard item={entry() as SponsoredItem} />
                return (
                    <Show when={rows()} fallback={<Card card={entry() as CardData} progress={progress((entry() as CardData).item)} />}>
                        <DetailCard card={entry() as CardData} progress={progress((entry() as CardData).item)} />
                    </Show>
                )
            }}
        </VirtualGrid>
    )
}
