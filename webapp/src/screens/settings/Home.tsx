import { createMemo, createSignal, For, Show } from 'solid-js'
import { A } from '@solidjs/router'
import { ClapperboardIcon, Clock01Icon, Delete02Icon, Home03Icon, Image01Icon, LayersIcon, Message01Icon, Search01Icon, StarIcon, VideoReplayIcon, ViewOffIcon } from '@hugeicons/core-free-icons'
import { clearSearches, homeChatRows, namedLists, settings, setSetting, starredIds } from '../../store'
import { CAROUSEL, CONTINUE, editorRows, FOLDERS, FOLDERS_MIN, HINTS, MY_CHANNELS, parseOrder, parseRowNames, RECENT, RELEASES, UNWATCHED, WATCH_LATER, folderOf, type OrderEntry } from '../../ui/homeOrder'
import { splitName } from '../../ui/folderMark'
import { emptyFolders, homeFolderIds, shownFolders } from '../folderActions'
import { AddFolderDialog, ChannelsDialog, channelsTitle, isRowOn, keepReleases, OrderList, putOrder, setRowOn } from '../HomeEditing'
import { useChannels, useFolders } from '../FoldersRow'
import { t } from '../../i18n'
import { clearHistoryWithUndo } from '../../clearHistory'
import { form } from '../../form'
import type { IconData } from '../../ui/Icon'
import { ActionRow, Chevron, RowBody, TmdbCredit, ToggleRow } from '../../ui/SettingsParts'
import { rowDomId } from '../SettingsFind'
import { sizeLimits } from '../sizes'
import { chosenDetail } from './shared'
import { SizeLimits } from './SizeLimits'
import { chatsHidden } from '../../ui/chatsMode'

type Key = Parameters<typeof t>[0]

/** Home's four switches: the setting, its search row, icon and words. The page draws them as rows, the TV as panels. */
export const HOME_SWITCHES: { id: string; row: string; key: 'carousel' | 'homeContinue' | 'homeRecent' | 'homeStarred' | 'homeHideWatched' | 'cardsLandscape'; icon: IconData; title: Key; on: Key; off: Key }[] = [
    { id: 'carousel', row: 'home_carousel', key: 'carousel', icon: Home03Icon, title: 'settings.home_carousel', on: 'settings.home_carousel_on', off: 'settings.home_carousel_off' },
    { id: 'home-continue', row: 'home_continue', key: 'homeContinue', icon: VideoReplayIcon, title: 'settings.home_continue', on: 'settings.home_continue_on', off: 'settings.home_continue_off' },
    { id: 'home-recent', row: 'home_recent', key: 'homeRecent', icon: Clock01Icon, title: 'settings.home_recent', on: 'settings.home_recent_on', off: 'settings.home_recent_off' },
    { id: 'home-starred', row: 'home_starred_rows', key: 'homeStarred', icon: StarIcon, title: 'settings.home_starred_rows', on: 'settings.home_starred_rows_on', off: 'settings.home_starred_rows_off' },
    { id: 'home-hide-watched', row: 'home_hide_watched', key: 'homeHideWatched', icon: ViewOffIcon, title: 'settings.home_hide_watched', on: 'settings.home_hide_watched_on', off: 'settings.home_hide_watched_off' },
    { id: 'card-shape', row: 'card_shape', key: 'cardsLandscape', icon: Image01Icon, title: 'settings.card_shape', on: 'settings.card_shape_landscape', off: 'settings.card_shape_portrait' },
]

/**
 * Settings > Home (the apps' Home page, 8f55cf2): a switch for each of Home's rows, and a note that
 * Recently added (and the carousel drawn from it) follows the chats added in Add chats. Its own
 * "Chosen chats" picker repeated Add chats and is gone (2026-11-01).
 */
export function HomePage() {
    return (
        <>
            <h3 class="set-group-title">{t('settings.home_rows')}</h3>
            <div class="set-card">
                <For each={HOME_SWITCHES}>
                    {(s) => (
                        <ToggleRow
                            id={s.row}
                            icon={s.icon}
                            title={t(s.title)}
                            subtitle={settings()[s.key] ? t(s.on) : t(s.off)}
                            on={settings()[s.key]}
                            onChange={(on) => (s.key === 'homeRecent' && keepReleases(), setSetting(s.key, on))}
                        />
                    )}
                </For>
            </div>
            <div class="set-card">
                <ToggleRow
                    id="remember_searches"
                    icon={Search01Icon}
                    title={t('settings.remember_searches')}
                    subtitle={settings().rememberSearches ? t('settings.remember_searches_on') : t('settings.remember_searches_off')}
                    on={settings().rememberSearches}
                    onChange={(on) => {
                        setSetting('rememberSearches', on)
                        // Off means nothing kept: the list goes too, as the apps' switch does.
                        if (!on) clearSearches()
                    }}
                />
            </div>
            <p class="muted small">{t('settings.home_follows_added')}</p>
            <HomeOrder />
        </>
    )
}

/** A settings row's words for a row of Home, by its key. */
function homeOrderTitle(row: OrderEntry): string {
    if (row.key === CAROUSEL) return t('settings.home_carousel')
    if (row.key === CONTINUE) return t('settings.home_continue')
    if (row.key === RECENT) return t('settings.home_recent')
    if (row.key === RELEASES) return t('home.row_new_releases')
    if (row.key === MY_CHANNELS) return channelsTitle()
    if (row.key === FOLDERS) return t('home.row_folders')
    if (row.key === HINTS) return t('home.row_hints')
    if (row.key === UNWATCHED) return t('home.row_unwatched')
    if (row.key === WATCH_LATER) return t('home.row_watch_later')
    if (row.folderName !== undefined) return parseRowNames(settings().homeRowNames).get(row.key) ?? splitName(row.folderName).name
    return row.listName ?? row.chatTitle ?? row.key
}

/**
 * Settings > Home, Order of rows (Edit Home, EG-F7, EG-F23): every row Home can draw, in its order, to move and to show
 * or hide, and My channels' own editor. The order is stored as the apps' HomeOrder text.
 */
export function HomeOrder() {
    const { folders } = useFolders()
    const { channels } = useChannels()
    const [choosing, setChoosing] = createSignal(false)
    const [adding, setAdding] = createSignal(false)
    const entries = createMemo(() => {
        const chats = homeChatRows().filter((c) => starredIds().has(c.chatId))
        const lists = namedLists().filter((l) => l.info.home && l.lines.length).map((l) => ({ id: l.info.id, name: l.info.name }))
        const shown = shownFolders(folders())
        const added = homeFolderIds().flatMap((id) => shown.find((f) => f.id === id) ?? [])
        return editorRows(chats, parseOrder(settings().homeOrder), lists, shown.length >= FOLDERS_MIN, added)
    })
    const rows = createMemo(() => entries().map((e) => ({ key: e.key, title: homeOrderTitle(e), on: isRowOn(e.key), movable: e.key !== HINTS, note: emptyFolders().has(folderOf(e.key) ?? 0) ? t('folders.no_videos') : undefined })))
    const chatRows = () => entries().filter((e) => e.chatTitle !== null).map((e) => e.key)
    return (
        <>
            <h3 class="set-group-title">{t('settings.home_order')}</h3>
            <div class="set-card" id={rowDomId('home_order')}>
                <OrderList rows={rows()} onOrder={putOrder} onToggle={(key, on) => setRowOn(key, on, chatRows())} />
                <div class="set-block">
                    <p class="muted small order-hint">{form() === 'desktop' ? t('settings.home_order_hint_web') : t('settings.home_order_hint_buttons')}</p>
                    <Show when={folders().length}>
                        <button class="outline-button order-reset" type="button" onClick={() => setAdding(true)}>
                            {t('home.add_folder')}
                        </button>
                    </Show>
                </div>
                {/* "Open on": the folder menu's "Open TMPlayer here" sets it; here it is changed or taken back. */}
                <Show when={shownFolders(folders()).length}>
                    <label class="set-row" id={rowDomId('open_on')} for="open-on">
                        <RowBody icon={Home03Icon} bare title={t('settings.open_on')} />
                        <select id="open-on" class="size-select" onChange={(e) => setSetting('openOn', Number(e.currentTarget.value))}>
                            <option value="0">{t('browse.tab_home')}</option>
                            <Show when={!chatsHidden()}>
                                <option value="-1" selected={settings().openOn === -1}>{t('nav.chats')}</option>
                            </Show>
                            <For each={shownFolders(folders())}>{(f) => <option value={f.id} selected={settings().openOn === f.id}>{splitName(f.title).name}</option>}</For>
                        </select>
                    </label>
                </Show>
                <Show when={channels().length || settings().homeOrder !== ''}>
                    <div class="set-block">
                        <Show when={channels().length}>
                            <button class="outline-button order-reset" type="button" onClick={() => setChoosing(true)}>
                                {t('home.choose_channels')}
                            </button>
                        </Show>
                        <Show when={settings().homeOrder !== ''}>
                            <button class="outline-button order-reset" type="button" onClick={() => putOrder([])}>
                                {t('settings.home_order_reset')}
                            </button>
                        </Show>
                    </div>
                </Show>
            </div>
            {/* Outside the card: a card's children are positioned, which would take a dialog off its top layer. */}
            <AddFolderDialog folders={folders()} open={adding()} onClose={() => setAdding(false)} />
            <ChannelsDialog channels={channels()} open={choosing()} onClose={() => setChoosing(false)} />
        </>
    )
}

/** The library's rows, under Home's on the one Home and library page. */
export function Library() {
    return (
        <>
            <SizeLimits />
            <div class="set-card">
                <A class="set-row" id={rowDomId('chosen_chats')} href="/added-chats">
                    <RowBody icon={Message01Icon} tile="page" title={t('picker.row_title')} subtitle={chosenDetail()} />
                    <Chevron />
                </A>
            </div>
            <div class="set-card">
                <ToggleRow
                    id="posters"
                    icon={Image01Icon}
                    title={t('web.posters_title')}
                    subtitle={settings().posters ? t('web.posters_on_detail') : t('metadata.toggle_off')}
                    on={settings().posters}
                    onChange={(on) => setSetting('posters', on)}
                />
                <ToggleRow
                    id="trailers_in_app"
                    icon={ClapperboardIcon}
                    service="youtube"
                    title={t('metadata.trailers_in_app')}
                    subtitle={t('metadata.trailers_in_app_detail')}
                    on={settings().trailersInApp}
                    onChange={(on) => setSetting('trailersInApp', on)}
                />
                <ToggleRow
                    id="group_versions"
                    icon={LayersIcon}
                    title={t('settings.home_group_versions')}
                    subtitle={settings().groupVersions ? t('settings.home_group_versions_on') : t('settings.home_group_versions_off')}
                    on={settings().groupVersions}
                    onChange={(on) => setSetting('groupVersions', on)}
                />
                <ToggleRow
                    id="search_only_mine"
                    icon={Search01Icon}
                    title={t('metadata.search_only_mine')}
                    subtitle={settings().searchOnlyMine ? t('metadata.search_only_mine_on') : t('metadata.search_only_mine_off')}
                    on={settings().searchOnlyMine}
                    onChange={(on) => setSetting('searchOnlyMine', on)}
                />
                <div class="set-block set-credit">
                    <TmdbCredit />
                </div>
            </div>
            <div class="set-card">
                {/* One row for Continue watching and Watched together; Watch later is kept. Done at once, with Undo. */}
                <ActionRow row="clear_history" icon={Delete02Icon} destructive title={t('browse.clear_history')} subtitle={t('browse.clear_history_detail')} onClick={() => void clearHistoryWithUndo()} />
            </div>
        </>
    )
}
