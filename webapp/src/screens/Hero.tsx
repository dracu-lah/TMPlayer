import { HERO_ADVANCE_MS, reducedMotion } from '../ui/motion'
import { createEffect, createSignal, For, on, onCleanup, onMount, Show } from 'solid-js'
import { A, useNavigate } from '@solidjs/router'
import { InformationCircleIcon, PauseIcon, PlayIcon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { Icon } from '../ui/Icon'
import { answer, askOf, loadBackdropLightFirst, loadExtras, loadLogo, loadPoster, type Answer, type Extras } from './posters'
import { hasOwnPoster, ownPosterUrl } from '../store/ownPoster'
import { settings } from '../store'
import { TitleLogo } from '../ui/TitleLogo'
import { Rating } from '../ui/Rating'
import { coverBackground } from './cover'
import { pagePlayLabel, pageTitle, useFeatured } from './featured'
import { featuredFactsLine } from './featuredFacts'
import { detailPath, shortLength, tileCard, useProgress, watchPath } from './VideoList'
import { cardMenu } from '../ui/CardMenu'
import type { HomeRow, Tile } from '../tg/types'
import { onGlobal } from '../ui/globalInput'
import { createDwell } from './heroDwell'
import { fastOn } from '../ui/fastState'
import { blurredNow } from '../ui/sensitive'

/** Nobody has touched the page for this long: the carousel stops on the page it is on. */
const IDLE_MS = 60_000
/** A touchpad's sideways travel that turns the page, and the quiet that ends one gesture. */
const WHEEL_TURN_PX = 60
const WHEEL_QUIET_MS = 220
/** How long the carousel stays still after a touch (a touch screen has no hover to say the viewer is there). */
const TOUCH_STILL_MS = 4_000
/** How long a page's words and picture stay under the next as it cross-fades in (the CSS's 400 ms and a little more). */
const FADE_MS = 520

/** The page that was up when Home was left, so a Back to Home lands on it (the apps keep the page's key). */
let lastKey: string | null = null
/** The viewer stopped the carousel with its Pause button: it stays still for the rest of the session (WCAG 2.2.2). */
const [stopped, setStopped] = createSignal(false)

/**
 * Home's carousel on a phone and a desktop (FeaturedCarousel): the newest five in Recently added,
 * one picture across the top of Home with the name (its logo where TMDB has one), a line of facts,
 * the overview, Play (or Resume) as the bright pill with Details beside it, and the page dots. One
 * picture cross-fades under the pages and the words cross-fade in place. There are no arrow buttons
 * on any form (HX65, decision D1, as the desktop app, and the owner's 2026-12-08 answer): pages turn by the clickable
 * dots, Left and Right, a drag, a swipe and a touchpad's sideways scroll. Tab reaches the carousel
 * (a ring round it), Left and Right turn the page, Enter opens its details and Space plays it. A
 * drag, a swipe and a touchpad's sideways scroll turn one page a gesture. It moves on by itself only while the tab is in sight, the pointer and the
 * keyboard are elsewhere, nothing is held or touched, motion is allowed and the page was touched
 * in the last minute, so a Home left open stops drawing. Its height is held from the first frame
 * (the skeleton is as tall), so the rows under it never move when it fills.
 */
export function Hero(props: {
    rows: HomeRow[] | undefined
    /** Hold the empty frame while the pictures are looked for: not for a Home that had no carousel last time. */
    frame?: boolean
    /** There was one last time and Home has not settled: the kept rows may yield no page yet, so the frame stays. */
    hold?: boolean
    /** Told once it is known whether there are pages to show. */
    onPicks?: (any: boolean) => void
}) {
    const picks = useFeatured(() => props.rows)
    createEffect(() => {
        const found = picks()
        if (found) props.onPicks?.(found.length > 0)
    })
    const navigate = useNavigate()
    const [index, setIndex] = createSignal(0)
    const pick = () => picks()?.[Math.min(index(), (picks()?.length ?? 1) - 1)] ?? null
    const go = (i: number) => {
        const n = picks()?.length ?? 0
        if (n) setIndex(((i % n) + n) % n)
    }
    // Home come back to lands on the page it was left on, while that page is still one of the pages.
    let restored = false
    createEffect(() => {
        const list = picks()
        if (!list?.length || restored) return
        restored = true
        const at = lastKey ? list.findIndex((tile) => tile.key === lastKey) : -1
        if (at > 0) setIndex(at)
    })
    createEffect(() => {
        const key = pick()?.key
        if (key && restored) lastKey = key
    })

    // The clock: one timer per page, stopped while anything says so.
    const [seen, setSeen] = createSignal(!document.hidden)
    const [over, setOver] = createSignal(false)
    const [within, setWithin] = createSignal(false)
    const [held, setHeld] = createSignal(false)
    const [touchStill, setTouchStill] = createSignal(false)
    const [lastTouch, setLastTouch] = createSignal(performance.now())
    const [awake, setAwake] = createSignal(true)
    const touched = () => {
        setLastTouch(performance.now())
        setAwake(true)
    }
    const onVisible = () => setSeen(!document.hidden)
    const offInput: Array<() => void> = []
    onMount(() => {
        document.addEventListener('visibilitychange', onVisible)
        for (const e of ['pointerdown', 'keydown', 'wheel', 'touchstart'] as const) offInput.push(onGlobal(window, e, touched, { passive: true }))
    })
    onCleanup(() => {
        document.removeEventListener('visibilitychange', onVisible)
        for (const off of offInput) off()
    })
    // Reduced motion is read live: a change in the system's setting takes effect without a reload.
    const motion = matchMedia('(prefers-reduced-motion: reduce)')
    const [reduced, setReduced] = createSignal(motion.matches)
    const onMotion = () => setReduced(motion.matches)
    motion.addEventListener?.('change', onMotion)
    onCleanup(() => motion.removeEventListener?.('change', onMotion))
    const still = () => (reduced(), reducedMotion())
    const paused = () => over() || within() || held() || touchStill()
    // The fill is drawn while the carousel could run; a pause, the Pause button or a hidden tab holds it where it is.
    // In Fast mode the carousel stands still too: it is turned by hand only.
    const stands = () => still() || fastOn()
    const filling = () => (picks()?.length ?? 0) > 1 && !stands() && awake()
    const frozen = () => paused() || stopped() || !seen()
    // What is left of the page's dwell: a pause keeps it, so the timer resumes where the bar stopped.
    const dwell = createDwell(HERO_ADVANCE_MS)
    createEffect(() => {
        const n = picks()?.length ?? 0
        dwell.at(index())
        // The fill restarts empty whenever it is taken off (reduced motion, idle sleep), so the dwell restarts whole too.
        if (n < 2 || stands() || !awake()) return dwell.reset()
        if (frozen()) return
        const startedAt = performance.now()
        const timer = window.setTimeout(() => {
            if (performance.now() - lastTouch() > IDLE_MS) return setAwake(false)
            go(index() + 1)
        }, dwell.left())
        onCleanup(() => {
            clearTimeout(timer)
            dwell.spend(performance.now() - startedAt)
        })
    })
    // A touch holds the carousel still for a while.
    let touchTimer = 0
    const touchHold = () => {
        setTouchStill(true)
        clearTimeout(touchTimer)
        touchTimer = window.setTimeout(() => setTouchStill(false), TOUCH_STILL_MS)
    }
    onCleanup(() => clearTimeout(touchTimer))

    // The pages on show: the one up and, for a moment after a turn, the one leaving, so the picture
    // and the words cross-fade in place instead of one being swapped for the other.
    const [layers, setLayers] = createSignal<{ key: string; tile: Tile }[]>([])
    let settle = 0
    createEffect(
        on(pick, (tile) => {
            if (!tile) return setLayers([])
            if (layers().at(-1)?.key === tile.key) return
            setLayers([...layers().slice(-1), { key: tile.key, tile }])
            clearTimeout(settle)
            settle = window.setTimeout(() => setLayers((l) => l.slice(-1)), still() ? 0 : FADE_MS)
        }),
    )
    onCleanup(() => clearTimeout(settle))
    // The next page's logo and facts are asked for ahead, so a turn finds them in the cache.
    createEffect(() => {
        const list = picks()
        const next = list && list.length > 1 ? list[(index() + 1) % list.length] : null
        const ask = next && settings().posters ? askOf(next.item) : null
        if (!ask) return
        const timer = window.setTimeout(() => {
            answer(ask)
                .then((found) => (found.match ? loadExtras(found, null) : null))
                .then((x) => (x?.found ? loadLogo(x) : null))
                .catch(() => {})
        }, 1500)
        onCleanup(() => clearTimeout(timer))
    })

    const progressOf = useProgress()

    // A laptop's touchpad swipes with two fingers as a sideways wheel, not a pointer drag: taken
    // here, it turns the page once per gesture instead of reaching the browser, which read it as
    // Back and left Home. A mostly upright scroll is left to the page.
    let section!: HTMLElement
    let swept = 0
    let gestureTimer = 0
    let turned = false
    const rtl = () => getComputedStyle(section).direction === 'rtl'
    const wheel = (e: WheelEvent) => {
        if (Math.abs(e.deltaX) <= Math.abs(e.deltaY) || e.ctrlKey) return
        e.preventDefault()
        touched()
        clearTimeout(gestureTimer)
        // The gesture ends once the wheel has been quiet a moment (its inertia included).
        gestureTimer = window.setTimeout(() => {
            swept = 0
            turned = false
        }, WHEEL_QUIET_MS)
        if (turned) return
        swept += e.deltaMode === 1 ? e.deltaX * 16 : e.deltaX
        if (Math.abs(swept) < WHEEL_TURN_PX) return
        turned = true
        go(index() + ((swept > 0) !== rtl() ? 1 : -1))
    }
    // Non-passive, so the browser's Back gesture can be held off; set when the section is drawn.
    const hold = (el: HTMLElement) => {
        section = el
        el.addEventListener('wheel', wheel, { passive: false })
    }
    onCleanup(() => {
        section?.removeEventListener('wheel', wheel)
        clearTimeout(gestureTimer)
    })

    // A sideways swipe or drag turns the page.
    let startX = 0
    let startY = 0
    const down = (e: PointerEvent) => {
        startX = e.clientX
        startY = e.clientY
        setHeld(true)
        if (e.pointerType === 'touch') touchHold()
    }
    const up = (e: PointerEvent) => {
        setHeld(false)
        const dx = e.clientX - startX
        if (e.type === 'pointerup' && Math.abs(dx) > 48 && Math.abs(dx) > Math.abs(e.clientY - startY) * 1.5) {
            go(index() + (dx < 0 ? 1 : -1))
            // A drag that began and ended on Play or Details turned the page: the click that follows is not a press.
            const swallow = (c: Event) => {
                c.preventDefault()
                c.stopPropagation()
            }
            section.addEventListener('click', swallow, { capture: true, once: true })
            setTimeout(() => section.removeEventListener('click', swallow, true), 100)
        }
    }

    // Left and Right turn the page once the carousel has the keyboard, wherever in it; Enter on the
    // carousel itself opens the page's details and Space plays it, as on Home's cards.
    const key = (e: KeyboardEvent) => {
        if (e.altKey || e.ctrlKey || e.metaKey || e.shiftKey) return
        const n = picks()?.length ?? 0
        const tile = pick()
        if ((e.key === 'ArrowLeft' || e.key === 'ArrowRight') && n > 1) {
            e.preventDefault()
            go(index() + ((e.key === 'ArrowRight') !== rtl() ? 1 : -1))
            // A button left behind on the old page would keep the keys off the carousel.
            if (document.activeElement !== section) section.focus({ preventScroll: true })
        } else if (e.target === section && tile && (e.key === 'Enter' || e.key === ' ')) {
            e.preventDefault()
            navigate(e.key === 'Enter' ? detailPath(tile.item) : watchPath(tile.item), { state: { video: tile.item } })
        }
    }

    return (
        <Show when={picks()?.length || props.hold || (!picks() && props.frame !== false)}>
            <section
                ref={hold}
                class="hero"
                tabindex="0"
                aria-roledescription="carousel"
                aria-label={t('home.row_recent')}
                onPointerEnter={(e) => e.pointerType === 'mouse' && setOver(true)}
                onPointerLeave={(e) => {
                    setOver(false)
                    if (e.pointerType === 'mouse') setHeld(false)
                }}
                onPointerDown={down}
                onPointerUp={up}
                onPointerCancel={up}
                onFocusIn={() => setWithin(true)}
                onFocusOut={(e) => !section.contains(e.relatedTarget as Node | null) && setWithin(false)}
                onKeyDown={key}
            >
                <Show
                    when={pick()}
                    fallback={
                        <div class="hero-wait" aria-hidden="true">
                            <div class="hero-text hero-skeleton">
                                <i />
                                <i />
                                <i />
                            </div>
                        </div>
                    }
                >
                    <div class="hero-art" aria-hidden="true">
                        <For each={layers()}>{(l, i) => <HeroPicture tile={l.tile} first={i() === 0 && !seenOne} />}</For>
                        <div class="hero-fade" />
                    </div>
                    <For each={layers()}>
                        {(l) => <HeroWords tile={l.tile} leaving={l.key !== pick()?.key} swapping={layers().length > 1} progressOf={progressOf} />}
                    </For>
                    <Show when={(picks()?.length ?? 0) > 1}>
                        <div class="hero-nav">
                            <Show when={!fastOn()}>
                                <button
                                    type="button"
                                    class="hero-pause"
                                    aria-pressed={stopped()}
                                    aria-label={stopped() ? t('home.featured_resume') : t('home.featured_pause')}
                                    title={stopped() ? t('home.featured_resume') : t('home.featured_pause')}
                                    onClick={() => setStopped(!stopped())}
                                >
                                    <Icon icon={stopped() ? PlayIcon : PauseIcon} size={16} />
                                </button>
                            </Show>
                            <div class="hero-dots" role="tablist" aria-label={t('home.featured_page', { index: index() + 1, count: picks()!.length })}>
                                <For each={picks()!}>
                                    {(_, i) => (
                                        <button
                                            type="button"
                                            role="tab"
                                            aria-selected={i() === index()}
                                            aria-label={t('home.featured_page', { index: i() + 1, count: picks()!.length })}
                                            classList={{ on: i() === index(), filling: i() === index() && filling(), frozen: i() === index() && frozen() }}
                                            onClick={() => go(i())}
                                        />
                                    )}
                                </For>
                            </div>
                        </div>
                    </Show>
                </Show>
            </section>
        </Show>
    )
}

/** One page's picture: the title's wide picture, the light copy at once and the full one after it; the cover until then. */
/** The first hero picture of the page is what Largest Contentful Paint measures: it asks to be fetched first (WP-62). */
let seenOne = false

function HeroPicture(props: { tile: Tile; first?: boolean }) {
    // Only the very first one, never the slides that follow it.
    const eager = !!props.first
    if (eager) seenOne = true
    const [src, setSrc] = createSignal<string | null>(null)
    createEffect(() => {
        setSrc(null)
        let live = true
        const item = props.tile.item
        if (props.tile.kind === 'file' && hasOwnPoster(item.chatId, item.messageId)) {
            void ownPosterUrl(item.chatId, item.messageId).then((u) => live && u && setSrc(u))
            onCleanup(() => (live = false))
            return
        }
        const ask = askOf(item)
        if (!ask) return
        let gotBackdrop = false
        const stop = loadBackdropLightFirst(ask, (u) => {
            gotBackdrop = true
            setSrc(u)
        })
        void answer(ask).then((a) => {
            if (live && !gotBackdrop && !a.backdrop && a.poster) {
                void loadPoster(ask, 'w342', { priority: true }).then((u) => {
                    if (live && !gotBackdrop && u) setSrc(u)
                }, () => {})
            }
        }, () => {})
        onCleanup(() => {
            live = false
            stop()
        })
    })
    return (
        <div class="hero-pic" classList={{ blurred: blurredNow(props.tile.item) }} style={{ background: src() ? undefined : coverBackground(tileCard(props.tile, true).title) }}>
            <Show when={src()}>
                <For each={[src()!]}>
                    {(url) => (
                        <>
                            <img class="hero-fill" src={url} alt="" decoding="async" draggable={false} />
                            <img class="hero-frame" src={url} alt="" decoding="async" draggable={false} {...(eager ? { fetchpriority: 'high' } : {})} />
                        </>
                    )}
                </For>
            </Show>
        </div>
    )
}

/**
 * One page's words: its name (the logo, by way of its extras: the apps' carousel draws the logo,
 * not the name), the facts, the score and the overview, Play and Details. Each page asks for its
 * own answers, so two of them can stand over each other while the pages cross-fade.
 */
function HeroWords(props: { tile: Tile; leaving: boolean; swapping: boolean; progressOf: (v: Tile['item']) => number | undefined }) {
    const [found, setFound] = createSignal<Answer | null>(null)
    const [extras, setExtras] = createSignal<Extras | null>(null)
    const [pending, setPending] = createSignal(false)
    createEffect(() => {
        const ask = askOf(props.tile.item)
        setFound(null)
        setExtras(null)
        setPending(!!ask && settings().posters)
        if (!ask || !settings().posters) return
        let live = true
        answer(ask)
            .then((a) => {
                if (live && a.match) setFound(a)
                return a.match ? loadExtras(a, null) : null
            })
            .then((x) => live && setExtras(x?.found ? x : null), () => {})
            .finally(() => live && setPending(false))
        onCleanup(() => (live = false))
    })
    const card = () => {
        const c = tileCard(props.tile, true)
        return { ...c, title: pageTitle(props.tile, c.title) }
    }
    const resumed = () => (props.progressOf(props.tile.item) ?? 0) > 0
    const facts = () =>
        featuredFactsLine(
            {
                isShow: (found()?.kind ?? props.tile.kind) === 'show',
                year: found()?.year,
                genres: extras()?.genres,
                runtimeMin: extras()?.runtime,
                durationSec: props.tile.item.duration,
                seasons: extras()?.seasons,
                chatSeasons: props.tile.seasons,
            },
            { film: t('home.featured_film'), series: t('home.featured_series'), length: shortLength, seasons: (count) => t('metadata.seasons', { count }) },
        )
    const overview = () => found()?.overview?.trim() ?? ''
    return (
        <div class="hero-text" classList={{ leaving: props.leaving, swapping: props.swapping && !props.leaving }} inert={props.leaving} aria-hidden={props.leaving ? 'true' : undefined}>
            <TitleLogo level={2} class="hero-title" name={card().title} extras={extras()} pending={pending()} />
            <p class="hero-facts">{facts()}</p>
            <Show when={extras()?.rating}>
                <p class="hero-score"><Rating class="" value={extras()!.rating!} site="TMDB" /></p>
            </Show>
            <Show when={overview()}>
                <p class="hero-overview">{overview()}</p>
            </Show>
            <div class="hero-actions">
                <A class="hero-play" draggable={false} href={watchPath(props.tile.item)} state={{ video: props.tile.item }} {...cardMenu(props.tile.item, false, 1, card().title)}>
                    <Icon icon={PlayIcon} size={22} />
                    {pagePlayLabel(props.tile, resumed())}
                </A>
                <A class="hero-info" draggable={false} href={detailPath(props.tile.item)} state={{ video: props.tile.item }} aria-label={t('detail.open_details')} title={t('detail.open_details')}>
                    <Icon icon={InformationCircleIcon} size={22} />
                </A>
            </div>
        </div>
    )
}
