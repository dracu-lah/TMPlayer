import { createEffect, createMemo, createSignal, onCleanup, Show, untrack, useContext } from 'solid-js'
import { A } from '@solidjs/router'
import { PlayIcon } from '@hugeicons/core-free-icons'
import { Icon } from './Icon'
import { markable, markPlain, markStep, markText } from './titleMark'
import { coverSpec } from '../screens/cover'
import { AskGate, useCardThumb } from '../screens/cardAsk'
import { isPromoCover } from '../screens/promo'
import { peekThumb } from '../screens/thumbs'
import { answer, keptExtras, keptLogo, loadBackdrop, loadExtras, loadLogo, peekBackdrop } from '../screens/posters'
import { settings } from '../store'
import { t } from '../i18n'
import type { PosterAsk } from '../rules'

export const WIDE_LOGO_MAX_WIDTH_PCT = 60
export const WIDE_LOGO_MAX_HEIGHT_PCT = 36
export const WIDE_HOVER_ART_SCALE = 1.03

export interface WideCardArtCandidates {
    backdropW780?: string | null
    backdropW300?: string | null
    frame?: string | null
    failed?: ReadonlySet<string>
}

export interface WideCardArtChoice {
    kind: 'backdrop' | 'frame' | 'cover'
    src: string | null
}

/**
 * Pure art selection chain (T0.10 / T0.11): online wide backdrop (`w780`, stepping down to `w300`
 * on 404/error) > video frame > designed cover (`src: null`).
 */
export function pickWideCardArt(c: WideCardArtCandidates): WideCardArtChoice {
    const failed = c.failed
    if (c.backdropW780 && !failed?.has(c.backdropW780)) return { kind: 'backdrop', src: c.backdropW780 }
    if (c.backdropW300 && !failed?.has(c.backdropW300)) return { kind: 'backdrop', src: c.backdropW300 }
    if (c.frame && !failed?.has(c.frame)) return { kind: 'frame', src: c.frame }
    return { kind: 'cover', src: null }
}

/** Vertical (`9:16`) and square (`1:1`) clips sit contained over a blurred fill (flat on TV). */
export function isContainedClip(naturalWidth: number, naturalHeight: number): boolean {
    return naturalWidth > 0 && naturalHeight > 0 && naturalWidth / naturalHeight < 1.2
}

/** Versions badge label: shown only when `copies > 1`. */
export function versionsLabel(copies: number | undefined, format: (count: number) => string): string | null {
    return typeof copies === 'number' && Number.isFinite(copies) && copies > 1 ? format(Math.floor(copies)) : null
}

export interface WideTitleCardProps {
    title: string
    href?: string
    onClick?: (e: MouseEvent) => void
    /** Explicit wide backdrop URL (e.g. w780), stepping down to `backdropFallback` (w300) on 404. */
    backdrop?: string | null
    backdropFallback?: string | null
    /** Explicit video frame URL. */
    frame?: string | null
    /** Optional Telegram thumbnail key + promo cover check when driven directly from a VideoItem. */
    thumb?: string | null
    coverHint?: string | null
    /** Optional TMDB lookup ask for lazy on-screen backdrop + logo loading. */
    posterAsk?: PosterAsk | null
    /** Explicit title logo URL; falls back to TitleMark on miss or decode error. */
    logo?: string | null
    kindChip?: string | null
    timeLeft?: string | null
    copies?: number
    progress?: number
    class?: string
}

/** Exact 16:9 skeleton matching WideTitleCard across phone, desktop and TV. */
export function WideCardSkeleton(props: { class?: string }) {
    return <div class={`skeleton wide${props.class ? ` ${props.class}` : ''}`} aria-hidden="true" />
}

/**
 * Shared 16:9 wide title card (T0.11): backdrop (with 404 size step-down) > frame > GeneratedCover
 * v2, vertical/square clip containment, bottom-start logo (max 60 % x 36 %) or TitleMark on
 * `--scrim-card-foot`, optional kind chip, time-left chip, versions count and progress bar.
 */
export function WideTitleCard(props: WideTitleCardProps) {
    let artEl!: HTMLDivElement
    const skipThumb = createMemo(() => isPromoCover(props.coverHint ?? undefined))
    const initThumb = !props.thumb || isPromoCover(props.coverHint ?? undefined) ? null : peekThumb(props.thumb)
    const [fetchedThumb, setFetchedThumb] = createSignal<string | null>(initThumb)
    const [thumbCached, setThumbCached] = createSignal(Boolean(initThumb))

    const initW780 = settings().posters ? (peekBackdrop(props.posterAsk, 'w780') ?? null) : null
    const initW300 = settings().posters ? (peekBackdrop(props.posterAsk, 'w300') ?? null) : null
    const [fetchedW780, setFetchedW780] = createSignal<string | null>(initW780)
    const [fetchedW300, setFetchedW300] = createSignal<string | null>(initW300)
    const [backdropCached, setBackdropCached] = createSignal(Boolean(initW780 || initW300))
    const [fetchedLogo, setFetchedLogo] = createSignal<string | null>(null)
    const [logoFailed, setLogoFailed] = createSignal(false)
    const [failedUrls, setFailedUrls] = createSignal<Set<string>>(new Set())
    const [contained, setContained] = createSignal(false)

    const { seen } = useCardThumb({
        el: () => artEl,
        thumb: () => props.thumb ?? null,
        skip: skipThumb,
        open: useContext(AskGate),
        onUrl: (url) => {
            if (url === fetchedThumb()) return
            setThumbCached(false)
            setFetchedThumb(url)
        },
    })

    createEffect(() => {
        const ask = props.posterAsk
        const on = seen()
        const enabled = settings().posters
        if (!ask || !enabled) {
            setFetchedW780(null)
            setFetchedW300(null)
            setFetchedLogo(null)
            return
        }
        if (!on) return
        let live = true
        const c780 = peekBackdrop(ask, 'w780')
        const c300 = peekBackdrop(ask, 'w300')
        if (c780 !== undefined) {
            setBackdropCached(true)
            setFetchedW780(c780)
        } else {
            loadBackdrop(ask, 'w780').then(
                (u) => {
                    if (!live) return
                    setBackdropCached(false)
                    setFetchedW780(u)
                },
                () => {},
            )
        }
        if (c300 !== undefined) {
            setFetchedW300(c300)
        } else {
            loadBackdrop(ask, 'w300').then(
                (u) => live && setFetchedW300(u),
                () => {},
            )
        }
        void answer(ask)
            .then(async (found) => {
                if (!live || !found.match) return
                const extras = (await keptExtras(found, null)) ?? (await loadExtras(found, null).catch(() => null))
                if (!live || !extras?.found || !extras.logo) return
                const url = (await keptLogo(extras)) ?? (await loadLogo(extras).catch(() => null))
                if (live && url) {
                    setLogoFailed(false)
                    setFetchedLogo(url)
                }
            })
            .catch(() => {})
        onCleanup(() => {
            live = false
        })
    })

    createEffect(() => {
        void props.logo
        setLogoFailed(false)
    })

    const artChoice = createMemo(() =>
        pickWideCardArt({
            backdropW780: props.backdrop ?? fetchedW780(),
            backdropW300: props.backdropFallback ?? fetchedW300(),
            frame: props.frame ?? (skipThumb() ? null : fetchedThumb()),
            failed: failedUrls(),
        }),
    )

    createEffect(() => {
        void artChoice().src
        setContained(false)
    })

    const activeLogo = createMemo(() => {
        if (logoFailed()) return null
        return props.logo ?? fetchedLogo()
    })

    const spec = createMemo(() => coverSpec(props.title))
    const versions = createMemo(() =>
        versionsLabel(props.copies, (count) => untrack(() => t('detail.versions', { count }))),
    )
    const hasProgress = createMemo(() => typeof props.progress === 'number' && Number.isFinite(props.progress) && props.progress > 0)

    const noteArtFailure = (badSrc: string) => {
        setFailedUrls((prev) => {
            if (prev.has(badSrc)) return prev
            const next = new Set(prev)
            next.add(badSrc)
            return next
        })
    }

    const body = () => (
        <div
            ref={artEl}
            class="wide-card-art"
            classList={{
                progressed: hasProgress(),
                'has-versions': Boolean(versions()),
            }}
            style={artChoice().kind === 'cover' ? { background: spec().background } : undefined}
        >
            <Show when={artChoice().kind === 'cover'}>
                <span class="cover-watermark" aria-hidden="true">
                    <Show when={spec().initial} fallback={<Icon icon={PlayIcon} size={48} />}>
                        {spec().initial}
                    </Show>
                </span>
            </Show>

            <Show when={artChoice().src}>
                {(src) => (
                    <>
                        <Show when={contained()}>
                            <img
                                class="wide-card-fill"
                                classList={{ cached: backdropCached() || thumbCached() }}
                                src={src()}
                                alt=""
                                decoding="async"
                            />
                        </Show>
                        <img
                            class="wide-card-img"
                            classList={{
                                contained: contained(),
                                cached: backdropCached() || thumbCached(),
                            }}
                            src={src()}
                            alt=""
                            decoding="async"
                            onLoad={(e) => {
                                const el = e.currentTarget
                                setContained(isContainedClip(el.naturalWidth, el.naturalHeight))
                            }}
                            onError={() => noteArtFailure(src())}
                        />
                    </>
                )}
            </Show>

            <span class="wide-card-scrim" aria-hidden="true" />

            <Show when={props.kindChip}>
                <span class="wide-card-chip kind">{props.kindChip}</span>
            </Show>
            <Show when={props.timeLeft}>
                <span class="wide-card-chip time">{props.timeLeft}</span>
            </Show>
            <Show when={versions()}>
                <span class="wide-card-chip versions">{versions()}</span>
            </Show>

            <div class="wide-card-mark" classList={{ 'has-logo': Boolean(activeLogo()) }}>
                <Show
                    when={activeLogo()}
                    fallback={
                        <Show when={markable(props.title)} fallback={<span>{props.title}</span>}>
                            <span
                                class="title-mark"
                                dir="auto"
                                data-step={markStep(spec().title)}
                                classList={{ plain: markPlain(props.title) }}
                            >
                                {spec().title}
                            </span>
                        </Show>
                    }
                >
                    {(logoSrc) => (
                        <img
                            class="wide-card-logo"
                            src={logoSrc()}
                            alt=""
                            decoding="async"
                            onError={() => setLogoFailed(true)}
                        />
                    )}
                </Show>
            </div>

            <Show when={hasProgress()}>
                <div class="wide-card-progress">
                    <div style={{ 'inline-size': `${Math.min(100, Math.max(0, props.progress! * 100))}%` }} />
                </div>
            </Show>

            <span class="wide-card-hover" aria-hidden="true" />
        </div>
    )

    return (
        <Show
            when={props.href}
            fallback={
                <button
                    type="button"
                    class={`wide-card${props.class ? ` ${props.class}` : ''}`}
                    aria-label={props.title}
                    onClick={(e) => props.onClick?.(e)}
                >
                    {body()}
                </button>
            }
        >
            {(href) => (
                <A
                    href={href()}
                    class={`wide-card${props.class ? ` ${props.class}` : ''}`}
                    aria-label={props.title}
                    onClick={(e) => props.onClick?.(e)}
                >
                    {body()}
                </A>
            )}
        </Show>
    )
}
