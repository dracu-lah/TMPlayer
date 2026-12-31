// Edit Home (the apps' HomeEditing.kt and HomeOrderEditor.kt): the rows' switches by key, the menu a held heading or
// channel tile opens, the list that orders, shows and hides, and My channels' own editor.
import { createEffect, createMemo, createSignal, For, on, Show } from 'solid-js'
import { useNavigate } from '@solidjs/router'
import { ArrowDown01Icon, ArrowUp01Icon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { setSetting, settings } from '../store'
import { Icon } from '../ui/Icon'
import { showToast } from '../ui/Toast'
import { linger } from '../ui/linger'
import { growFrom } from '../ui/motion'
import { form } from '../form'
import { CAROUSEL, chatKey, CONTINUE, encodeOrder, folderOf, FOLDERS, HINTS, mergeOrder, moveKey, MY_CHANNELS, NAME_MAX, OPTIONAL, orderedChannels, parseOrder, parseRowNames, RECENT, RELEASES, releasesOn, rowName } from '../ui/homeOrder'
import { splitName } from '../ui/folderMark'
import { emptyFolders, hiddenFolders, onHome, setHomeFolder, setRowName, shownFolders, unhideFolder } from './folderActions'
import type { ChatFolder } from '../tg/folders'
import type { ChatItem } from '../tg/types'

/** My channels' name: the viewer's own, or the app's. */
export const channelsTitle = () => rowName(settings().homeChannelsName) || t('home.row_my_channels')

/** Whether the row, carousel or cards named `key` are switched on (HomeLayout.isOn). */
export function isRowOn(key: string): boolean {
    const s = settings()
    if (key === CAROUSEL) return s.carousel
    if (key === CONTINUE) return s.homeContinue
    if (key === RECENT) return s.homeRecent
    if (key === RELEASES) return releasesOn(s.homeReleases, s.homeOrder, s.homeRecent)
    if (OPTIONAL.includes(key)) return parseOrder(s.homeAdded).includes(key)
    const listed = !parseOrder(s.homeOff).includes(key)
    return key.startsWith('chat-') ? s.homeStarred && listed : listed
}

/** Switches one row by its key. `chatRows`: a chat asked back while every starred row is off keeps the others off. */
export function setRowOn(key: string, on: boolean, chatRows: readonly string[] = []) {
    if (key === CAROUSEL) return setSetting('carousel', on)
    if (key === CONTINUE) return setSetting('homeContinue', on)
    if (key === RECENT) return (keepReleases(), setSetting('homeRecent', on))
    if (key === RELEASES) return setSetting('homeReleases', on ? 'on' : 'off')
    if (OPTIONAL.includes(key)) {
        const added = new Set(parseOrder(settings().homeAdded))
        if (on) added.add(key)
        else added.delete(key)
        return setSetting('homeAdded', encodeOrder([...added]))
    }
    const off = new Set(parseOrder(settings().homeOff))
    if (on) off.delete(key)
    else off.add(key)
    if (on && key.startsWith('chat-') && !settings().homeStarred) {
        for (const other of chatRows) if (other !== key) off.add(other)
        setSetting('homeStarred', true)
    }
    setSetting('homeOff', encodeOrder([...off]))
}

/** Writes New releases' present state where the viewer never said, before the order or Recently added changes. */
export function keepReleases() {
    if (!settings().homeReleases) setSetting('homeReleases', isRowOn(RELEASES) ? 'on' : 'off')
}

/** Stores a new order of rows; an empty one gives it up. Keys it does not name are kept. */
export const putOrder = (keys: string[]) => (keepReleases(), setSetting('homeOrder', keys.length ? encodeOrder(mergeOrder(parseOrder(settings().homeOrder), keys)) : ''))

interface RowTarget {
    key: string
    title: string
    /** A folder's tile was held: its Change icon stands first in the menu. */
    icon?: () => void
}

const [menu, setMenu] = createSignal<RowTarget | null>(null)
const [channelsOpen, setChannelsOpen] = createSignal(false)
const [adding, setAdding] = createSignal(false)
const [renaming, setRenaming] = createSignal<string | null>(null)

/** The heading that was held, which the menu grows out of. */
let held: Element | null = null
export const openRowMenu = (key: string, title: string, from?: Element, icon?: () => void) => {
    held = from ?? null
    setMenu({ key, title, icon })
}

export function removeRow(row: RowTarget) {
    setRowOn(row.key, false)
    showToast({ kind: 'success', text: t('home.row_removed', { name: row.title }), action: { label: t('browse.undo'), run: () => setRowOn(row.key, true) } })
}

/** The menu of a row on Home, and My channels' editor it opens. */
export function HomeRowMenu(props: { channels: ChatItem[]; folders: ChatFolder[] }) {
    let dialog!: HTMLDialogElement
    const navigate = useNavigate()
    createEffect(() => {
        if (menu() && !dialog.open) {
            dialog.showModal()
            growFrom(dialog, held)
        }
        else if (!menu() && dialog.open) dialog.close()
    })
    const view = linger(menu)
    const close = () => setMenu(null)
    const editChannels = () => {
        close()
        setChannelsOpen(true)
    }
    return (
        <>
            <dialog class="confirm card-menu home-row-menu" ref={dialog} aria-label={view()?.title} onClose={close} onClick={(e) => e.target === dialog && close()}>
                <Show when={view()}>
                    {(row) => (
                        <>
                            <h2 dir="auto">{row().title}</h2>
                            <Show when={row().icon}>
                                <button type="button" class="menu-row" onClick={() => (close(), row().icon!())}>{t('folders.change_icon')}</button>
                            </Show>
                            <button type="button" class="menu-row" onClick={() => (close(), removeRow(row()))}>{t('home.remove_row')}</button>
                            <Show when={row().key === MY_CHANNELS}>
                                <button type="button" class="menu-row" onClick={editChannels}>{t('home.choose_channels')}</button>
                                <button type="button" class="menu-row" onClick={editChannels}>{t('home.rename_row')}</button>
                            </Show>
                            <Show when={row().key === FOLDERS}>
                                <button type="button" class="menu-row" onClick={() => (close(), setAdding(true))}>{t('home.add_folder')}</button>
                            </Show>
                            <Show when={folderOf(row().key) !== null}>
                                <button type="button" class="menu-row" onClick={() => (close(), setRenaming(row().key))}>{t('home.rename_row')}</button>
                            </Show>
                            <button type="button" class="menu-row" onClick={() => (close(), navigate('/settings/home'))}>{t('home.edit')}</button>
                            <div class="confirm-buttons">
                                <button type="button" class="link" onClick={close}>{t('common.cancel')}</button>
                            </div>
                        </>
                    )}
                </Show>
            </dialog>
            <ChannelsDialog channels={props.channels} open={channelsOpen()} onClose={() => setChannelsOpen(false)} />
            <AddFolderDialog folders={props.folders} open={adding()} onClose={() => setAdding(false)} />
            <RenameRowDialog folders={props.folders} target={renaming()} onClose={() => setRenaming(null)} />
        </>
    )
}

/** "Add a folder": every folder with a switch for its video row on Home, and the folders hidden here at the foot, with Show. */
export function AddFolderDialog(props: { folders: ChatFolder[]; open: boolean; onClose: () => void }) {
    let dialog!: HTMLDialogElement
    createEffect(() => {
        if (props.open && !dialog.open) dialog.showModal()
        else if (!props.open && dialog.open) dialog.close()
    })
    const rows = createMemo(() => {
        const names = parseRowNames(settings().homeRowNames)
        const row = (folder: ChatFolder, on: boolean) => ({ key: `folder-${folder.id}`, title: names.get(`folder-${folder.id}`) ?? splitName(folder.title).name, on, movable: false, note: emptyFolders().has(folder.id) ? t('folders.no_videos') : undefined })
        return [...shownFolders(props.folders).map((f) => row(f, onHome(f.id))), ...hiddenFolders(props.folders).map((f) => row(f, false))]
    })
    const toggle = (key: string, on: boolean) => {
        const id = folderOf(key)!
        // A hidden folder is shown again, not added.
        if (hiddenFolders(props.folders).some((f) => f.id === id)) unhideFolder(id)
        else setHomeFolder(id, on)
    }
    return (
        <dialog class="confirm home-channels home-add-folder" ref={dialog} aria-label={t('home.add_folder')} onClose={props.onClose}>
            <h2>{t('home.add_folder')}</h2>
            <Show when={props.open}>
                <OrderList rows={rows()} onOrder={() => {}} onToggle={toggle} />
            </Show>
            <div class="confirm-buttons">
                <button type="button" class="primary" data-tv-first onClick={() => dialog.close()}>{t('common.done')}</button>
            </div>
        </dialog>
    )
}

/** A folder row's name; "Default" gives Telegram's back, closing any other way keeps what was there. */
function RenameRowDialog(props: { folders: ChatFolder[]; target: string | null; onClose: () => void }) {
    let dialog!: HTMLDialogElement
    let name!: HTMLInputElement
    const folder = () => props.folders.find((f) => `folder-${f.id}` === props.target)
    const original = () => splitName(folder()?.title ?? '').name
    createEffect(() => {
        if (props.target && !dialog.open) {
            name.value = parseRowNames(settings().homeRowNames).get(props.target) ?? ''
            dialog.showModal()
        } else if (!props.target && dialog.open) dialog.close()
    })
    const keep = (typed: string) => {
        if (props.target) setRowName(props.target, typed)
        dialog.close()
    }
    return (
        <dialog class="confirm home-channels home-rename" ref={dialog} aria-label={t('home.rename_row')} onClose={props.onClose}>
            <form
                onSubmit={(e) => {
                    e.preventDefault()
                    keep(name.value)
                }}
            >
                <h2>{t('home.rename_row')}</h2>
                <label class="search-field">
                    <input ref={name} type="text" maxLength={NAME_MAX} placeholder={original()} aria-label={t('home.row_name')} />
                </label>
                <p class="muted small" dir="auto">{t('home.folder_in_telegram', { name: original() })}</p>
                <div class="confirm-buttons">
                    <button type="button" class="link" onClick={() => keep('')}>{t('home.row_default')}</button>
                    <button type="submit" class="primary">{t('common.done')}</button>
                </div>
            </form>
        </dialog>
    )
}

/** My channels, edited: the row's name, and which channels it shows in what order. "Default" gives all three up. */
export function ChannelsDialog(props: { channels: ChatItem[]; open: boolean; onClose: () => void }) {
    let dialog!: HTMLDialogElement
    let name!: HTMLInputElement
    createEffect(() => {
        if (props.open && !dialog.open) {
            name.value = settings().homeChannelsName
            dialog.showModal()
        } else if (!props.open && dialog.open) dialog.close()
    })
    const rows = createMemo(() => {
        const off = new Set(parseOrder(settings().homeChannelsOff))
        return orderedChannels(props.channels, parseOrder(settings().homeChannelOrder)).map((c) => ({ key: chatKey(c.id), title: c.title, on: !off.has(chatKey(c.id)) }))
    })
    const toggle = (key: string, on: boolean) => {
        const off = new Set(parseOrder(settings().homeChannelsOff))
        if (on) off.delete(key)
        else off.add(key)
        setSetting('homeChannelsOff', encodeOrder([...off]))
    }
    const close = () => {
        setSetting('homeChannelsName', rowName(name.value))
        props.onClose()
    }
    const reset = () => {
        name.value = ''
        setSetting('homeChannelsName', '')
        setSetting('homeChannelOrder', '')
        setSetting('homeChannelsOff', '')
    }
    return (
        <dialog class="confirm home-channels" ref={dialog} aria-label={t('home.choose_channels')} onClose={close}>
            <h2>{t('home.choose_channels')}</h2>
            <label class="search-field">
                <input ref={name} type="text" maxLength={NAME_MAX} placeholder={t('home.row_my_channels')} aria-label={t('home.row_name')} />
            </label>
            <Show when={props.open}>
                <OrderList rows={rows()} onOrder={(keys) => setSetting('homeChannelOrder', encodeOrder(mergeOrder(parseOrder(settings().homeChannelOrder), keys)))} onToggle={toggle} />
            </Show>
            <div class="confirm-buttons">
                <button type="button" class="link" onClick={reset}>{t('home.row_default')}</button>
                <button type="button" class="primary" onClick={() => dialog.close()}>{t('common.done')}</button>
            </div>
        </dialog>
    )
}

export interface OrderRow {
    key: string
    title: string
    on: boolean
    /** False for a row that stays at the foot of the list: shown or hidden only. */
    movable?: boolean
    /** A line under a row that is on. */
    note?: string
}

/**
 * Rows to order, show and hide: Move up and Move down on every row, and a row can be dragged by a mouse. On a TV the
 * buttons are what the remote reaches (OK presses one).
 */
export function OrderList(props: { rows: OrderRow[]; onOrder: (keys: string[]) => void; onToggle: (key: string, on: boolean) => void }) {
    const [dragging, setDragging] = createSignal<string | null>(null)
    const byKey = createMemo(() => new Map(props.rows.map((r) => [r.key, r])))
    const keys = () => props.rows.map((r) => r.key)
    const movable = () => props.rows.filter((r) => r.movable !== false).length
    // The rows are drawn again after a move: the keyboard follows the row (its same button, or the other where this one has reached the end).
    let list!: HTMLOListElement
    let follow: { key: string; by: number } | null = null
    createEffect(
        on(
            () => keys().join(),
            () => {
                const f = follow
                follow = null
                if (!f) return
                queueMicrotask(() => {
                    const buttons = [...list.querySelectorAll<HTMLButtonElement>(`[data-key="${CSS.escape(f.key)}"] .order-move`)]
                    const same = buttons[f.by > 0 ? 1 : 0]
                    ;(same?.disabled ? buttons[f.by > 0 ? 0 : 1] : same)?.focus()
                })
            },
            { defer: true },
        ),
    )
    const move = (key: string, by: number) => {
        follow = { key, by }
        props.onOrder(moveKey(keys(), key, by))
    }
    // A row dropped on another takes that row's place.
    const drop = (onto: string) => {
        const from = dragging()
        setDragging(null)
        if (!from || from === onto) return
        props.onOrder(moveKey(keys(), from, keys().indexOf(onto) - keys().indexOf(from)))
    }
    return (
        <ol class="order-list" ref={list}>
            <For each={keys()}>
                {(key, i) => {
                    let kept: OrderRow
                    const row = () => (kept = byKey().get(key) ?? kept)
                    const label = (verb: string) => `${verb}: ${row().title}`
                    return (
                        <li
                            class="order-row"
                            data-key={key}
                            classList={{ 'order-dragging': dragging() === key }}
                            draggable={form() === 'desktop' && row().movable !== false}
                            onDragStart={() => setDragging(key)}
                            onDragEnd={() => setDragging(null)}
                            onDragOver={(e) => dragging() && row().movable !== false && e.preventDefault()}
                            onDrop={(e) => {
                                e.preventDefault()
                                drop(key)
                            }}
                        >
                            <span class="set-text">
                                <span class="set-title" dir="auto">{row().title}</span>
                                <Show when={!row().on || row().note}>
                                    <span class="set-sub">{row().on ? row().note : t('common.off')}</span>
                                </Show>
                            </span>
                            <Show when={row().movable !== false}>
                                <button type="button" class="order-move" aria-label={label(t('settings.home_order_up'))} title={label(t('settings.home_order_up'))} disabled={i() === 0} onClick={() => move(key, -1)}>
                                    <Icon icon={ArrowUp01Icon} size={20} />
                                </button>
                                <button type="button" class="order-move" aria-label={label(t('settings.home_order_down'))} title={label(t('settings.home_order_down'))} disabled={i() >= movable() - 1} onClick={() => move(key, 1)}>
                                    <Icon icon={ArrowDown01Icon} size={20} />
                                </button>
                            </Show>
                            <button type="button" class="link order-toggle" aria-label={label(row().on ? t('home.row_hide') : t('home.row_show'))} onClick={() => props.onToggle(key, !row().on)}>
                                {row().on ? t('home.row_hide') : t('home.row_show')}
                            </button>
                        </li>
                    )
                }}
            </For>
        </ol>
    )
}
