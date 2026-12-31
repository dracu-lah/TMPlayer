// Reads everything the page keeps into its signals at start (settings, stars, Watch later, the
// added chats, lists, recent searches, picks, renames, copies) and puts the theme and look on the page.
import { cleanHomeChats, cleanSettings, readAddedMode } from '../ui/stored'
import { read, write } from './kv'
import { applyLook, applyTheme, DEFAULTS, resolveInitialTheme, setSettings, settings } from './settings'
import { laterId, laterList, setLaterIds } from './later'
import { ADDED_FOLDERS, ADDED_MODE, addedChats, FOLDER_BOOK, readFollows, setFollowsSignal, HOME_CHATS, setAddedIdsSignal, setAddedModeSignal, setHomeChatRows, setStarredIds, starred } from './chats'
import { loadLists } from './lists'
import { loadRecents } from './recents'
import { loadPicks } from './picks'
import { loadOwnPosters } from './ownPoster'
import { loadTitles } from './titles'
import { loadCopies } from './copies'

export async function loadSettings() {
    const [saved, stars, later, added, mode, chatRows, followed, book] = await Promise.all([
        read<unknown>('settings'),
        starred(),
        laterList(),
        addedChats(),
        read<unknown>(ADDED_MODE),
        read<unknown>(HOME_CHATS),
        read<unknown>(ADDED_FOLDERS),
        read<unknown>(FOLDER_BOOK),
    ])
    const cleanedRows = cleanHomeChats(chatRows)
    setHomeChatRows(cleanedRows)
    // Keys of settings since removed (`rows`, the As rows layout) and values that do not hold up are not read (ui/stored.ts): the defaults stand.
    const known = cleanSettings(saved)
    const hasStoredData =
        (saved !== undefined && saved !== null) ||
        stars.length > 0 ||
        later.length > 0 ||
        added.length > 0 ||
        (mode !== undefined && mode !== null) ||
        cleanedRows.length > 0
    const theme = resolveInitialTheme(known.theme, hasStoredData)
    const next = { ...DEFAULTS, ...known, theme }
    setSettings(next)
    // A first visit's Dark is written too: once its chats are stored it would read as a visitor from before Dark, and follow the system.
    if (known.theme === undefined) write('settings', { ...known, theme })
    setFollowsSignal(readFollows(followed, book))
    setAddedIdsSignal(new Set(added.map((a) => a.chatId)))
    setAddedModeSignal(readAddedMode(mode))
    setStarredIds(new Set(stars))
    setLaterIds(new Set(later.map(laterId)))
    await loadLists()
    await loadRecents()
    await loadPicks()
    await loadOwnPosters()
    await loadTitles()
    await loadCopies()
    applyTheme(settings().theme)
    applyLook(settings())
}
