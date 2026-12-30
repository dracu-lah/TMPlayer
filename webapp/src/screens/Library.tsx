// The viewer's own lists behind the "You" menu: Favourites (the starred chats) and History, with
// the app's tabs (Recent, Continue, Watch later, Watched), each day under its own heading.
import { onGlobal } from '../ui/globalInput'
import { createEffect, createMemo, createResource, createSignal, For, Match, on, onCleanup, onMount, Show, Switch, type JSX } from 'solid-js'
import { A, useNavigate, useParams } from '@solidjs/router'
import { CheckmarkCircle02Icon, Clock01Icon, History, LeftToRightListBulletIcon, MoreVerticalIcon, PlayIcon, StarIcon, Tick02Icon } from '@hugeicons/core-free-icons'
import { api, call, errorText } from '../tg/rpc'
import { onBackOnline } from '../net'
import { formatDate, t } from '../i18n'
import { laterIds, laterKey, laterList, resumes, starredIds, watchedIds, watchedList, watchedTick } from '../store'
import { openVideoMenu } from '../ui/CardMenu'
import { Icon, type IconData } from '../ui/Icon'
import { EmptyState } from '../ui/EmptyState'
import { useObservedCovers } from './promo'
import { Card, ContinueCard, stableCards, useLeft, useProgress, videoCard, type CardData } from './VideoList'
import { sameKeys } from './stableCards'
import { ChatRow } from './Chats'
import { form } from '../form'
import { clearHistoryWithUndo } from '../clearHistory'
import { historyId, removeLaterWithUndo, removeWithUndo } from '../historyEdits'
import { prune, range, toggleAll } from '../ui/selection'
import { askConfirm, confirmOpen } from '../ui/Confirm'
import { chatGone, forgetGone } from '../goneVideos'
import { showToast } from '../ui/Toast'
import { randomScope } from '../ui/videoFilter'
import { playRandomOf } from './randomPlay'
import type { VideoItem } from '../tg/types'
import { couldNotCheck, tabList } from '../ui/finalWords'
import { chatsHidden } from '../ui/chatsMode'

/** How many videos a tab asks Telegram about at most: the ones further back wait for their own page. */
const ASK_AT_MOST = 60

/** Favourites: the starred chats, in the order they were starred. */
export function Favourites() {
    const [chats, { refetch }] = createResource(() => call('chats', [false]))
    onBackOnline(() => chats.error && refetch())
    const starred = () => (chats() ?? []).filter((c) => starredIds().has(c.id))
    return (
        <>
            <PageHead title={t('browse.tab_favourites_heading')} blurb={t('browse.tab_favourites_blurb')} />
            <Switch>
                <Match when={chats.loading && !starredIds().size}>
                    <p class="muted">{t('browse.loading_chats')}</p>
                </Match>
                <Match when={starredIds().size && chats.error}>
                    <div class="notice error-notice">
                        <p class="error" role="alert">{errorText(chats.error)}</p>
                        <button class="link" type="button" onClick={() => void refetch()}>{t('common.try_again')}</button>
                    </div>
                </Match>
                <Match when={!starredIds().size || (chats() && !starred().length)}>
                    <EmptyState icon={StarIcon} title={t('browse.empty_favourites_touch')} />
                </Match>
                <Match when={chats()}>
                    <ul class="chats favourites-list">
                        <For each={starred()}>
                            {(c) => (
                                <li>
                                    <ChatRow chat={c} />
                                </li>
                            )}
                        </For>
                    </ul>
                </Match>
            </Switch>
        </>
    )
}

type Tab = 'recent' | 'continue' | 'later' | 'watched'
const TABS: { tab: Tab; href: string; icon: IconData; label: () => string; blurb: () => string; empty: () => string }[] = [
    { tab: 'recent', href: '/history', icon: History, label: () => t('browse.tab_history'), blurb: () => t('browse.tab_history_blurb'), empty: () => t('browse.empty_continue') },
    { tab: 'continue', href: '/history/continue', icon: PlayIcon, label: () => t('browse.tab_continue'), blurb: () => t('browse.tab_continue_blurb'), empty: () => t('browse.empty_continue') },
    { tab: 'later', href: '/history/later', icon: Clock01Icon, label: () => t('browse.tab_watch_later'), blurb: () => t('browse.tab_watch_later_blurb'), empty: () => t('browse.empty_watch_later') },
    { tab: 'watched', href: '/history/watched', icon: Tick02Icon, label: () => t('browse.tab_watched'), blurb: () => t('browse.tab_watched_blurb'), empty: () => t('browse.empty_watched') },
]

interface Entry {
    item: VideoItem
    time: number
    /** What a tick names: the video's history id, or on Watch later the line's own key (a whole show has one). */
    key: string
}

/**
 * Telegram's answer for each id. One gone from its chat for good (no message, or its chat closed
 * to this account) leaves the lists, said once (HX21); one that only failed to answer is left out
 * of this showing and kept for the next.
 */
async function lookUp(list: { chatId: number; messageId: number; time: number }[]): Promise<{ entries: Entry[]; failures: unknown[] }> {
    const failures: unknown[] = []
    const gone: { chatId: number; messageId: number }[] = []
    const found = await Promise.all(
        list.slice(0, ASK_AT_MOST).map(async (r) => {
            const item = await api.video(r.chatId, r.messageId).then(
                (v) => (v === null && gone.push(r), v),
                (e) => (chatGone(e) ? gone.push(r) : failures.push(e), null),
            )
            return { item, time: r.time, key: historyId(r) }
        }),
    )
    if (gone.length) void forgetGone(gone)
    return { entries: found.filter((e): e is Entry => !!e.item), failures }
}

/** History, at `/history[/continue|/later|/watched]`. */
export function HistoryPage() {
    const params = useParams<{ tab?: string }>()
    const navigate = useNavigate()
    const tab = (): Tab => (['continue', 'later', 'watched'].includes(params.tab ?? '') ? (params.tab as Tab) : 'recent')
    const meta = () => TABS.find((x) => x.tab === tab())!
    const [entries, { refetch }] = createResource(
        () => ({ tab: tab(), later: laterIds().size, watched: watchedTick() }),
        async ({ tab }): Promise<{ tab: Tab; list: Entry[] }> => {
            const left = async () => lookUp((await resumes()).map((r) => ({ chatId: r.chatId, messageId: r.messageId, time: r.time })))
            const done = async () => lookUp(await watchedList())
            if (tab === 'later') return { tab, list: (await laterList()).map((l) => ({ item: l.item, time: l.time, key: laterKey(l) })) }
            const asked = tab === 'continue' ? [await left()] : tab === 'watched' ? [await done()] : [await left(), await done()]
            const failures = asked.flatMap((a) => a.failures)
            // A video can be in both lists (finished once, left part way since): one card, the newer.
            const seen = new Set<string>()
            const list = asked.flatMap((a) => a.entries).sort((a, b) => b.time - a.time).filter((e) => !seen.has(e.key) && !!seen.add(e.key))
            // Telegram answered for none of them: "could not check" with Try again, not an empty list.
            if (couldNotCheck(list.length, failures)) throw failures[0]
            return { tab, list }
        },
    )
    onBackOnline(() => entries.error && refetch())
    const read = () => (entries.error ? undefined : entries.latest)
    // Another tab's cards, still held while this tab loads, are not shown under it.
    const listed = (): Entry[] => (read()?.tab === tab() ? read()!.list : [])
    const state = () => tabList({ loading: entries.loading, failed: !!entries.error, answeredFor: read()?.tab ?? null, tab: tab(), count: listed().length })
    // What the account menu used to count in its strip (watching, watched, starred) is said here, once, under the heading.
    const [tallies] = createResource(
        () => watchedTick(),
        async () => ({ watching: (await resumes()).length, watched: (await watchedList()).length }),
    )
    const tally = () => (tallies() ? t('profile.summary', { ...tallies()!, starred: starredIds().size }) : '')
    const progress = useProgress()
    const leftOf = useLeft()
    const days = createMemo(() => byDay(listed()))
    const dayLabels = createMemo(() => days().map((d) => d.label), [] as string[], { equals: sameKeys })
    const dayByLabel = createMemo(() => new Map(days().map((d) => [d.label, d])))
    const toCards = stableCards<Entry, CardData>((e) => ({ ...videoCard(e.item), key: e.key }))
    const historyCards = createMemo(() => toCards(listed()))
    const cardByKey = createMemo(() => new Map(historyCards().map((c) => [c.key, c])))
    const entryByKey = createMemo(() => new Map((listed()).map((e) => [e.key, e])))
    useObservedCovers(() => (listed()).map((e) => e.item))

    // Select mode: ticks, Select all, Remove (n). On Watch later the ticked lines leave Watch later
    // alone; elsewhere they leave Continue watching and Watched together.
    const [selecting, setSelecting] = createSignal(false)
    const [picked, setPicked] = createSignal<ReadonlySet<string>>(new Set())
    let anchor: string | null = null
    const order = createMemo(() => (listed()).map((e) => e.key))
    const tv = () => form() === 'tv'
    // Continue watching's own wide cards on a phone, tablet and desktop; every other tab is the space-saving list.
    const continueGrid = () => tab() === 'continue' && form() !== 'tv'
    const desktop = () => form() === 'desktop'
    const later = () => tab() === 'later'
    // The selection follows what is on the page: an item that vanished (removed, undone away, a tab change) is dropped.
    createEffect(on(order, (ids) => setPicked((p) => (p.size ? prune(p, ids) : p))))
    createEffect(on(tab, () => leave(), { defer: true }))
    const leave = () => {
        setSelecting(false)
        setPicked(new Set<string>())
        anchor = null
    }
    const tick = (id: string, shift: boolean) => {
        const ids = shift ? range(order(), anchor, id) : [id]
        const on = !picked().has(id)
        setPicked((p) => {
            const next = new Set(p)
            for (const x of ids) (on ? next.add(x) : next.delete(x))
            return next
        })
        anchor = id
    }
    const doRemove = async () => {
        const ids = [...picked()]
        if (!ids.length) return
        leave()
        if (later()) await removeLaterWithUndo(ids, !tv())
        else await removeWithUndo(ids, !tv())
    }
    // A Ctrl (Cmd) or Shift click on a card, or its tick box shown on hover, starts select mode
    // with that card ticked, as the desktop app's History does (8470ce8).
    const startWith = (id: string, shift: boolean) => {
        if (!selecting()) setSelecting(true)
        tick(id, shift)
    }
    // A TV remote cannot reach the toast's Undo, so it is asked first; the phone and the desktop remove at once.
    const remove = () => (tv() ? void askRemove() : void doRemove())
    const askRemove = async () => {
        const count = picked().size
        const yes = await askConfirm({
            title: t('browse.remove_selected_title', { count }),
            message: later() ? t('browse.remove_selected_later_message', { count }) : t('browse.remove_selected_message', { count }),
            detail: t('browse.remove_selected_detail'),
            confirm: t('browse.remove_count', { count }),
            // Nothing ticked any more (the cards went, the tab changed): the question has no subject.
            closeWhen: () => picked().size === 0,
        })
        if (yes) void doRemove()
    }
    // Clear Watch later takes the whole list, so it asks first (HX59); Undo still follows.
    const clearLater = async () => {
        const count = laterIds().size
        if (!count) return
        const yes = await askConfirm({
            title: t('browse.clear_watch_later_title'),
            message: t('browse.clear_watch_later_message', { count }),
            detail: t('browse.clear_watch_later_detail'),
            confirm: t('browse.clear_watch_later'),
            closeWhen: () => laterIds().size === 0,
        })
        if (yes) void removeLaterWithUndo(null)
    }
    const playRandom = async () => {
        const items = (listed()).map((e) => e.item)
        if (!items.length) return
        const done = await watchedIds().catch(() => [] as string[])
        await playRandomOf({ scope: randomScope('later', 'all'), items, watched: done, verify: true, open: (path, item) => navigate(path, { state: { video: item } }) }).catch((e) => showToast({ kind: 'error', text: errorText(e) }))
    }
    onMount(() => {
        const keys = (e: KeyboardEvent) => {
            if (form() !== 'desktop') return
            const inField = e.target instanceof HTMLElement && /^(INPUT|TEXTAREA|SELECT)$/.test(e.target.tagName) && (e.target as HTMLInputElement).type !== 'checkbox'
            if (inField || confirmOpen()) return
            // Ctrl+A ticks every card, starting select mode when it is not on yet; the rest only act in it.
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'a') {
                if (!order().length) return
                e.preventDefault()
                setSelecting(true)
                setPicked(new Set(order()))
                return
            }
            if (!selecting()) return
            if ((e.key === 'Delete' || e.key === 'Backspace') && picked().size) {
                e.preventDefault()
                remove()
            } else if (e.key === 'Escape') leave()
        }
        onCleanup(onGlobal(window, 'keydown', keys))
    })
    return (
        <>
            <PageHead title={t('browse.tab_history_heading')} blurb={meta().blurb()} note={tally()} />
            {/* A question first (HX59), then the toast offers Undo for 8 s: Clear history takes Continue watching and Watched and keeps Watch later; on Watch later, Clear Watch later takes that list alone. */}
            <Show when={days().length}>
                <div class="history-actions">
                    <button class="link" type="button" onClick={() => (selecting() ? leave() : setSelecting(true))}>
                        {selecting() ? t('common.cancel') : t('browse.select')}
                    </button>
                    {/* Play random over Watch later (U16): unwatched first, never the one it played last; a video gone from its chat is let go and another rolled. */}
                    <Show when={later() && !selecting()}>
                        <button class="link" type="button" onClick={() => void playRandom()}>
                            {t('grid.play_random')}
                        </button>
                    </Show>
                    <Show when={!selecting()}>
                        <Show
                            when={later()}
                            fallback={
                                <button class="link" type="button" onClick={() => void clearHistoryWithUndo()}>
                                    {t('browse.clear_history')}
                                </button>
                            }
                        >
                            <button class="link" type="button" onClick={() => void clearLater()}>
                                {t('browse.clear_watch_later')}
                            </button>
                        </Show>
                    </Show>
                </div>
            </Show>
            <nav class="history-tabs" aria-label={t('browse.tab_history')}>
                <For each={TABS}>
                    {(x) => (
                        <A class="history-tab" href={x.href} end aria-current={tab() === x.tab ? 'page' : undefined}>
                            <Icon icon={x.tab === 'watched' && tab() === 'watched' ? CheckmarkCircle02Icon : x.icon} size={16} />
                            {x.tab === 'recent' ? t('browse.sort_recent') : x.label()}
                        </A>
                    )}
                </For>
                {/* The named lists (HX43), beside History's own lists. */}
                <A class="history-tab" href="/lists">
                    <Icon icon={LeftToRightListBulletIcon} size={16} />
                    {t('lists.open')}
                </A>
            </nav>
            <Switch>
                <Match when={state() === 'loading'}>
                    <p class="muted">{t('common.loading')}</p>
                </Match>
                <Match when={state() === 'failed'}>
                    <div class="notice error-notice">
                        <p class="error" role="alert">{errorText(entries.error)}</p>
                        <button class="link" type="button" onClick={() => void refetch()}>{t('common.try_again')}</button>
                    </div>
                </Match>
                <Match when={state() === 'empty'}>
                    <EmptyState icon={meta().icon} title={meta().empty()}>
                        <Show when={!chatsHidden()} fallback={<A class="outline-button" href="/added-chats">{t('picker.choose_chats')}</A>}>
                            <A class="outline-button" href="/chats">{t('browse.go_to_chats')}</A>
                        </Show>
                    </EmptyState>
                </Match>
                <Match when={days().length}>
                    <For each={dayLabels()}>
                        {(label) => {
                            const dayKeys = createMemo(() => dayByLabel().get(label)?.entries.map((e) => e.key) ?? [], [] as string[], { equals: sameKeys })
                            return (
                                <section class="history-day">
                                    <h2 class="history-day-title">{label}</h2>
                                    <div class="cards" classList={{ 'continue-cards': continueGrid(), 'compact-list': !continueGrid() }}>
                                        <For each={dayKeys()}>
                                            {(id) => {
                                                let keptEntry: Entry
                                                let keptCard: CardData
                                                const entry = () => (keptEntry = entryByKey().get(id) ?? keptEntry)
                                                const cardData = () => (keptCard = cardByKey().get(id) ?? keptCard)
                                                const card = (
                                                    <Show when={tab() === 'continue' && form() !== 'tv'} fallback={
                                                        <div class="list-card">
                                                            <Card card={cardData()} progress={progress(cardData().item)} direct={tab() === 'continue'} history={tab() !== 'later' && !tv()} row />
                                                            {/* More: the card's own menu (Play, Details, Remove from History and the rest), for whoever does not long press or right click. */}
                                                            <button class="row-more-button" type="button" aria-label={t('common.more_options')} data-tip={t('common.more_options')} onClick={() => openVideoMenu(entry().item, tab() !== 'later' && !tv())}>
                                                                <Icon icon={MoreVerticalIcon} size={22} />
                                                            </button>
                                                        </div>
                                                    }>
                                                        <ContinueCard item={entry().item} left={leftOf(entry().item)} />
                                                    </Show>
                                                )
                                                return (
                                                    <Show
                                                        when={selecting()}
                                                        fallback={
                                                            <Show when={desktop()} fallback={card}>
                                                                <div
                                                                    class="hist-cell"
                                                                    ref={(el) =>
                                                                        // Caught on the way down, before the card's own link or menu sees the click.
                                                                        el.addEventListener(
                                                                            'click',
                                                                            (ev) => {
                                                                                if (!(ev.ctrlKey || ev.metaKey || ev.shiftKey)) return
                                                                                ev.preventDefault()
                                                                                ev.stopPropagation()
                                                                                startWith(id, ev.shiftKey)
                                                                            },
                                                                            true,
                                                                        )
                                                                    }
                                                                >
                                                                    {card}
                                                                    <button class="hover-tick pick-box" type="button" aria-label={`${t('browse.select')}: ${entry().item.name}`} title={`${t('browse.select')}: ${entry().item.name}`} onClick={() => startWith(id, false)}>
                                                                        <Icon icon={Tick02Icon} size={16} />
                                                                    </button>
                                                                </div>
                                                            </Show>
                                                        }
                                                    >
                                                        <label class="pick" classList={{ on: picked().has(id) }}>
                                                            <input type="checkbox" checked={picked().has(id)} onClick={(ev) => tick(id, ev.shiftKey)} onChange={(ev) => (ev.currentTarget.checked = picked().has(id))} aria-label={entry().item.name} />
                                                            <span class="pick-box" aria-hidden="true"><Icon icon={Tick02Icon} size={16} /></span>
                                                            <div class="pick-card" inert>{card}</div>
                                                        </label>
                                                    </Show>
                                                )
                                            }}
                                        </For>
                                    </div>
                                </section>
                            )
                        }}
                    </For>
                </Match>
            </Switch>
            <Show when={selecting()}>
                <div class="select-bar" role="toolbar" aria-label={t('browse.select')}>
                    <span class="select-count" aria-live="polite">{t('browse.selected_count', { count: picked().size })}</span>
                    <button class="link" type="button" onClick={() => setPicked(toggleAll(picked(), order()))}>
                        {order().length > 0 && picked().size === order().length ? t('browse.select_none') : t('browse.select_all')}
                    </button>
                    <button class="primary danger" type="button" disabled={!picked().size} onClick={remove}>
                        {t('browse.remove_count', { count: picked().size })}
                    </button>
                </div>
            </Show>
        </>
    )
}

/** The entries under Today, Yesterday and then their dates, as the app groups History. */
function byDay(entries: Entry[]): { label: string; entries: Entry[] }[] {
    const out: { label: string; entries: Entry[] }[] = []
    const today = new Date()
    today.setHours(0, 0, 0, 0)
    for (const e of entries) {
        const day = new Date(e.time)
        day.setHours(0, 0, 0, 0)
        const ago = Math.round((today.getTime() - day.getTime()) / 86_400_000)
        const label = !e.time ? '' : ago <= 0 ? t('watched.today') : ago === 1 ? t('watched.yesterday') : formatDate(day, { day: 'numeric', month: 'long' })
        const last = out[out.length - 1]
        if (last && last.label === label) last.entries.push(e)
        else out.push({ label, entries: [e] })
    }
    return out
}

function PageHead(props: { title: string; blurb: string; note?: string }) {
    return (
        <header class="library-head">
            <h1 class="page-title">{props.title}</h1>
            <p class="muted">{props.blurb}</p>
            <Show when={props.note}>
                <p class="muted small history-tally" data-history-tally>{props.note}</p>
            </Show>
        </header>
    )
}

