// The menu a video card opens on a long press (touch) or a right click: the actions the apps' hold
// menu has (Play, Details, Watched, Watch later) and, on a Continue watching or Watched card, Remove
// from history, which the toast's Undo takes back; on a card of a video posted more than once, Not
// the same video (and Group with its copies again on a file kept apart, HX38). One menu for the whole page. The browser's own
// right click menu is turned off page wide (blockBrowserMenu) so a right click feels like the app's.
import { createEffect, createMemo, createSignal, on, onCleanup, onMount, Show } from 'solid-js'
import { useNavigate } from '@solidjs/router'
import { Clock01Icon, Copy01Icon, Download04Icon, Delete02Icon, Edit02Icon, InformationCircleIcon, LeftToRightListBulletIcon, Link04Icon, MoreVerticalIcon, PlayIcon, Share08Icon, TelegramIcon, Tick02Icon, Unlink04Icon, ViewOffSlashIcon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { historyId, removeWithUndo } from '../historyEdits'
import { addedView, filterMin, laterIds, settings, setLater, setWatched, watchedIds, watchedTick } from '../store'
import { Icon } from './Icon'
import { clipName } from './optionsName'
import { openFix } from './fixTarget'
import { linger } from './linger'
import { growFrom } from './motion'
import { FixSheet } from './FixSheet'
import { showToast } from './Toast'
import { copyLink, isTgLink, linkOf, linkOffered } from './tgLinks'
import { canShare, shareVideo } from './shareVideo'
import { canSaveToDevice, saveToDevice } from './saveRuntime'
import { api } from '../tg/rpc'
import { openListPicker } from '../screens/Lists'
import { removeRow } from '../screens/HomeEditing'
import { form } from '../form'
import { isApart, keepApart } from '../copies'
import type { VideoItem } from '../tg/types'

interface Target {
    item: VideoItem
    /** A history card: Remove from history is offered too. */
    history: boolean
    /** How many versions the card stands for: from two, Not the same video is offered. */
    versions: number
    /** The title the card shows, where Rename starts from; null for a card with no Rename (a show's). */
    shown: string | null
    /** The card the remote was on (a TV): the Options button opens this menu from elsewhere, and Back from it lands here. */
    from?: HTMLElement
}

const [target, setTarget] = createSignal<Target | null>(null)
/** What was held or pressed to open the menu. */
let opener: Element | null = null

/** The Home row a card stands in: a television cannot reach a row's heading, so its cards' menu takes the row off too. */
function homeRow(card: Element | null | undefined) {
    const section = card?.closest<HTMLElement>('section.home-row')
    return section?.dataset.row ? { key: section.dataset.row, title: section.dataset.rowTitle ?? '' } : null
}

/**
 * The card the remote was on last in this grid (a TV, WP-14): the grid header's Options button names it
 * and opens its menu, for a remote that has no Menu key and a long OK that is hard to hold.
 */
const [lastCard, setLastCard] = createSignal<Target | null>(null)

/** A card took the remote: it is the one the Options button acts on. The same card again changes nothing. */
export function rememberCard(item: VideoItem, history = false, versions = 1, shown: string | null = item.name, from?: HTMLElement) {
    const now = lastCard()
    if (now && now.item.chatId === item.chatId && now.item.messageId === item.messageId && now.from === from) return
    setLastCard({ item, history, versions, shown, from })
}

/** Opens the menu of the card remembered (what a long OK on it opens); false while none was focused. */
export function openLastCardMenu(): boolean {
    const now = lastCard()
    if (!now) return false
    opener = now.from ?? null
    setTarget(now)
    return true
}

/**
 * The grid header's Options button on a TV (WP-14): hidden until a card has had the remote, then it
 * says which video it means ("Options for {name}", in a tip while it is focused and to a screen
 * reader) and opens the same menu a long OK opens. A new page starts with none.
 */
export function OptionsButton() {
    onMount(() => setLastCard(null))
    onCleanup(() => setLastCard(null))
    return (
        <Show when={lastCard()}>
            {(card) => {
                const label = () => t('browse.tile_options_named', { name: clipName(card().shown ?? card().item.name) })
                return (
                    <button class="round-button options-button" type="button" aria-label={label()} data-tip={label()} onClick={openLastCardMenu}>
                        <Icon icon={MoreVerticalIcon} size={22} />
                    </button>
                )
            }}
        </Show>
    )
}

const HOLD_MS = 500
const SLOP = 10

/**
 * Handlers for a card's link. A long press with a finger or a right click opens the menu; the click
 * that follows a long press is swallowed so the card does not also open.
 */
export function cardMenu(item: VideoItem, history = false, versions = 1, shown: string | null = item.name) {
    return holdMenu((el) => {
        opener = el
        setTarget({ item, history, versions, shown })
    })
}

/** The video's own menu, opened from another menu's More options line (HX108). */
export function openVideoMenu(item: VideoItem, history = false) {
    opener = null
    setTarget({ item, history, versions: 1, shown: item.name })
}

/**
 * The hold handlers of cardMenu for any menu: a long press with a finger, a right click and a
 * remote's held OK (the TV build turns it into a context menu event) call open; the click that
 * follows a long press is swallowed so the link does not also open.
 */
export function holdMenu(open: (card: Element) => void) {
    let timer = 0
    let x = 0
    let y = 0
    let held = false
    const stop = () => clearTimeout(timer)
    return {
        'on:contextmenu': (e: MouseEvent) => {
            e.preventDefault()
            open(e.currentTarget as Element)
        },
        'on:pointerdown': (e: PointerEvent) => {
            if (e.pointerType === 'mouse') return
            held = false
            x = e.clientX
            y = e.clientY
            stop()
            const card = e.currentTarget as Element
            timer = window.setTimeout(() => {
                held = true
                // A finger's hold opens the menu: a short buzz on the same frame, where the phone has one.
                navigator.vibrate?.(10)
                open(card)
            }, HOLD_MS)
        },
        'on:pointermove': (e: PointerEvent) => {
            if (Math.abs(e.clientX - x) > SLOP || Math.abs(e.clientY - y) > SLOP) stop()
        },
        'on:pointerup': stop,
        'on:pointercancel': stop,
        'on:click': (e: MouseEvent) => {
            if (!held) return
            held = false
            e.preventDefault()
            e.stopPropagation()
        },
    }
}

/**
 * Turns the browser's right click menu off for the whole page, as an app has none: a card opens its
 * own menu instead (cardMenu), and anywhere else the click does nothing. Left alone where a menu is
 * useful: text fields and a text selection (Copy, Paste).
 */
export function blockBrowserMenu(doc: Document = document) {
    doc.addEventListener('contextmenu', (e) => {
        if (e.defaultPrevented) return
        const el = e.target instanceof Element ? e.target : null
        if (el?.closest('input, textarea, select, [contenteditable=""], [contenteditable="true"]')) return
        if (doc.getSelection()?.toString()) return
        e.preventDefault()
    })
}

export function CardMenu() {
    let dialog!: HTMLDialogElement
    const navigate = useNavigate()
    createEffect(() => {
        if (target() && !dialog.open) {
            dialog.showModal()
            growFrom(dialog, opener)
        }
        else if (!target() && dialog.open) dialog.close()
    })
    // What the menu shows: the card's, kept while the closed menu fades. The lines a press has just changed hold still too.
    const view = linger(target)
    const row = createMemo((was: ReturnType<typeof homeRow>) => (target() ? (form() === 'tv' ? homeRow(opener) : null) : was), null)
    const removeFromHome = () => {
        const now = row()
        close()
        if (now) removeRow(now)
    }
    const later = createMemo((was: boolean) => (target() ? laterIds().has(historyId(target()!.item)) : was), false)
    const apartNow = createMemo((was: boolean) => (target() ? isApart(target()!.item) : was), false)
    // Watched or not, read when the menu opens and again after a change (the tick).
    const [watched, setWatchedNow] = createSignal(false)
    createEffect(() => {
        const now = target()
        watchedTick()
        if (!now) return
        void watchedIds().then((ids) => {
            if (target() === now) setWatchedNow(ids.includes(historyId(now.item)))
        })
    })
    // Closed from the Options button, the remote goes back to the card it was on, not to the button.
    const close = () => {
        const back = target()?.from
        setTarget(null)
        if (back) queueMicrotask(() => back.isConnected && back.focus())
    }
    // The video's Telegram link, asked as the menu opens so the tap that copies it has it already (a browser lets a page copy only in the tap).
    // undefined: not here yet; null: none to give. `manual` is the link shown for copying by hand when the browser refused the clipboard.
    const [link, setLink] = createSignal<string | null | undefined>(undefined)
    const [manual, setManual] = createSignal<string | null>(null)
    // Telegram says this video may not be passed on now (the chat became protected, or the message destroys itself): no link entries.
    const [blocked, setBlocked] = createSignal(false)
    let copying = false
    createEffect(
        on(view, (now) => {
            setLink(undefined)
            setManual(null)
            setBlocked(false)
            if (!now || !linkOffered(now.item)) return
            void linkOf(now.item, api.messageLink).then((a) => {
                if (target() !== now) return
                setLink('link' in a ? a.link : null)
                setBlocked(!('link' in a) && a.none === 'protected')
            })
        }),
    )
    createEffect(() => {
        const text = manual()
        if (text) queueMicrotask(() => dialog.querySelector<HTMLInputElement>('input.link-field')?.select())
    })
    const saveFrom = (item: VideoItem) => {
        close()
        void saveToDevice(item)
    }
    const share = (href: string, name: string) => {
        close()
        void shareVideo(href, name)
    }
    const copy = async () => {
        const now = target()
        if (!now || copying) return
        copying = true
        try {
            const out = await copyLink(now.item, 0, api.messageLink)
            if (target() !== now) return
            if (out.done === 'shown') return void setManual(out.link)
            close()
            showToast({ kind: out.done === 'copied' ? 'success' : 'warning', text: out.done === 'copied' ? t('common.link_copied') : out.why === 'gone' ? t('link.not_found') : t('share.no_message_links') })
        } finally {
            copying = false
        }
    }
    const go = (path: string) => {
        const now = target()
        close()
        if (now) navigate(path, { state: { video: now.item } })
    }
    const toggleWatched = () => {
        const now = target()
        close()
        if (now) setWatched(now.item.chatId, now.item.messageId, !watched())
    }
    const toggleLater = () => {
        const now = target()
        close()
        if (now) setLater(now.item, !laterIds().has(historyId(now.item)))
    }
    const pickList = () => {
        const now = target()
        close()
        if (now) openListPicker(now.item)
    }
    // A card stands for every copy of its video; Fix this video is written to all of them (the apps' filesOf), found out when the sheet opens.
    const copiesOf = (now: Target) => async () => {
        const info = await api.watch(now.item.chatId, now.item.messageId, { sort: settings().sort, minBytes: filterMin(), maxBytes: settings().sizeMax, watched: [], started: [], query: '', added: addedView() })
        return info?.group.length ? info.group : (info?.copies.map((c) => c.item) ?? [])
    }
    const fix = () => {
        const now = target()
        close()
        if (now) openFix(now.item, now.shown ?? now.item.title, copiesOf(now))
    }
    const apart = (on: boolean) => {
        const now = target()
        close()
        if (now) keepApart(now.item, on)
    }
    const remove = () => {
        const now = target()
        close()
        if (now) void removeWithUndo([historyId(now.item)])
    }
    return (
        <>
        <dialog class="confirm card-menu grouped" ref={dialog} aria-label={t('detail.open_details')} onClose={close} onClick={(e) => e.target === dialog && close()}>
            <Show when={view()}>
                {(now) => (
                    <>
                        <h2>{now().item.name}</h2>
                        <div class="menu-group" role="group">
                            <button class="menu-row" type="button" onClick={() => go(`/watch/${now().item.chatId}/${now().item.messageId}`)}>
                                <Icon icon={PlayIcon} size={22} />
                                <span>{t('common.play')}</span>
                            </button>
                            <button class="menu-row" type="button" onClick={() => go(`/video/${now().item.chatId}/${now().item.messageId}`)}>
                                <Icon icon={InformationCircleIcon} size={22} />
                                <span>{t('detail.open_details')}</span>
                            </button>
                        </div>
                        <div class="menu-group" role="group">
                            <button class="menu-row" type="button" onClick={toggleWatched}>
                                <Icon icon={Tick02Icon} size={22} />
                                <span>{watched() ? t('detail.round_unwatched') : t('detail.round_watched')}</span>
                            </button>
                            <button class="menu-row" type="button" onClick={toggleLater}>
                                <Icon icon={Clock01Icon} size={22} />
                                <span>{later() ? t('detail.watch_later_remove') : t('detail.watch_later_add')}</span>
                            </button>
                            <button class="menu-row" type="button" onClick={pickList}>
                                <Icon icon={LeftToRightListBulletIcon} size={22} />
                                <span>
                                    {t('lists.add_to')}
                                    <Show when={form() === 'tv'}><small>{t('lists.add_to_detail')}</small></Show>
                                </span>
                            </button>
                            {/* Save to device (WP-86): the file itself, streamed to the browser's download; never for a chat that restricts saving, nor where the browser cannot. */}
                            <Show when={canSaveToDevice(now().item)}>
                                <button class="menu-row" type="button" onClick={() => saveFrom(now().item)}>
                                    <Icon icon={Download04Icon} size={22} />
                                    <span>
                                        {t('web.save_to_device')}
                                        <Show when={form() === 'tv'}><small>{t('web.save_to_device_detail')}</small></Show>
                                    </span>
                                </button>
                            </Show>
                        </div>
                        <div class="menu-group" role="group">
                            {/* The apps' Copy link: not for a chat that restricts saving, nor a video played from pieces. */}
                            <Show when={linkOffered(now().item) && !blocked()}>
                                <button class="menu-row" type="button" onClick={copy}>
                                    <Icon icon={Copy01Icon} size={22} />
                                    <span>
                                        {t('grid.copy_link')}
                                        <Show when={form() === 'tv'}><small>{t('grid.copy_link_detail')}</small></Show>
                                    </span>
                                </button>
                                <Show when={manual()}>
                                    {(text) => <input class="link-field" type="text" readonly dir="ltr" value={text()} aria-label={t('grid.copy_link')} onFocus={(e) => e.currentTarget.select()} />}
                                </Show>
                                {/* Share: the same link, to the device's share sheet where the browser has one (WP-59). */}
                                <Show when={canShare() && isTgLink(link()) && link()}>
                                    {(href) => (
                                        <button class="menu-row" type="button" onClick={() => share(href(), now().item.name)}>
                                            <Icon icon={Share08Icon} size={22} />
                                            <span>{t('common.share')}</span>
                                        </button>
                                    )}
                                </Show>
                                <Show when={isTgLink(link()) && link()}>
                                    {(href) => (
                                        <a class="menu-row" href={href()} target="_blank" rel="noopener noreferrer" onClick={close}>
                                            <Icon icon={TelegramIcon} size={22} />
                                            <span>{t('link.open_in_telegram')}</span>
                                        </a>
                                    )}
                                </Show>
                            </Show>
                            {/* Repairs, last as in the apps' menu: a wrong group split, and put back. */}
                            <Show when={apartNow()}>
                                <button class="menu-row" type="button" onClick={() => apart(false)}>
                                    <Icon icon={Link04Icon} size={22} />
                                    <span>{t('grid.same_video_again')}</span>
                                </button>
                            </Show>
                            <Show when={!apartNow() && now().versions > 1}>
                                <button class="menu-row" type="button" onClick={() => apart(true)}>
                                    <Icon icon={Unlink04Icon} size={22} />
                                    <span>
                                        {t('grid.not_same_video')}
                                        <Show when={form() === 'tv'}><small>{t('grid.not_same_video_detail')}</small></Show>
                                    </span>
                                </button>
                            </Show>
                            {/* Fix this video (the apps' one sheet): the name, the poster match (automatic, a TMDB title, none) and the title report. */}
                            <button class="menu-row" type="button" onClick={fix}>
                                <Icon icon={Edit02Icon} size={22} />
                                <span>
                                    {t('fix.title')}
                                    <Show when={form() === 'tv'}><small>{t('fix.detail')}</small></Show>
                                </span>
                            </button>
                        </div>
                        <Show when={now().history}>
                            <div class="menu-group" role="group">
                                <button class="menu-row" type="button" onClick={remove}>
                                    <Icon icon={Delete02Icon} size={22} />
                                    <span>
                                        {t('browse.remove_from_history')}
                                        <small>{t('browse.remove_from_history_detail')}</small>
                                    </span>
                                </button>
                            </div>
                        </Show>
                        {/* Named by its row: on a video's menu a bare "Remove" would read as removing the video (the TV app's TvMenu). */}
                        <Show when={row()}>
                            {(r) => (
                                <div class="menu-group" role="group">
                                    <button class="menu-row" type="button" onClick={removeFromHome}>
                                        <Icon icon={ViewOffSlashIcon} size={22} />
                                        <span dir="auto">{`${t('home.remove_row')}: ${r().title}`}</span>
                                    </button>
                                </div>
                            )}
                        </Show>
                        <div class="confirm-buttons">
                            <button class="link" type="button" onClick={close}>{t('common.cancel')}</button>
                        </div>
                    </>
                )}
            </Show>
        </dialog>
        <FixSheet />
        </>
    )
}
