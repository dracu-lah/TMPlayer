// A folder's mark on its tile: what stands in it and on what ground. One place, for the coloured marks to come.
import { BubbleChatNotificationIcon, Folder01Icon, Megaphone01Icon, StarIcon, UserGroupIcon, UserIcon } from '@hugeicons/core-free-icons'
import type { ChatFolder } from '../tg/folders'

/** The longest emoji taken: a family is eleven UTF-16 units; past this it is a name of emoji. */
const MARK_MAX = 16

const EMOJI = '(?:\\p{Regional_Indicator}{2}|\\p{Extended_Pictographic}[\\uFE0F\\u20E3]*\\p{Emoji_Modifier}?[\\uFE0F]?)'
// Joined ones: a family, a profession.
const LEADING = new RegExp(`^${EMOJI}(?:\\u200D${EMOJI})*`, 'u')

/**
 * The leading emoji of a folder's name, or null, and the name under it: the rest, or the whole name
 * where nothing but the emoji is there (core's FolderNames.split). The name is outside data.
 */
export function splitName(title: string): { emoji: string | null; name: string } {
    const emoji = LEADING.exec(title)?.[0]
    if (!emoji || emoji.length > MARK_MAX) return { emoji: null, name: title }
    return { emoji, name: title.slice(emoji.length).trim() || title }
}

/** The four icon names Telegram suggests for its own folders, and Favorite; every other name is a folder (the apps' folderIcon). */
const ICONS = new Map([
    ['\u2705', BubbleChatNotificationIcon],
    ['\u{1F4E2}', Megaphone01Icon],
    ['\u{1F465}', UserGroupIcon],
    ['\u{1F464}', UserIcon],
    ['\u2B50', StarIcon],
])

/** A folder's glyph (its own emoji, else its icon's) over its ground, and the name under them. */
export function folderMark(folder: ChatFolder) {
    const { emoji, name } = splitName(folder.title)
    const icon = ICONS.get(folder.icon.replace('\uFE0F', '')) ?? Folder01Icon
    return { emoji, icon, ground: 'var(--surface)', name }
}
