// The "Chats tab" setting (core ChatsTab.kt, mirrored here; chatsTab.test.ts reads the Kotlin names):
// whether the Chats page is in the bar, asks for the PIN or is left out. Not a lock on the chats:
// Home, search and links still open them. Pure, plus the one unlock a visit to Chats holds, which is
// kept in memory only.
import { createSignal } from 'solid-js'

export const CHATS_TAB_KEY = 'chats_tab'
export type ChatsTab = 'shown' | 'pin' | 'hidden'
/** What is kept under [CHATS_TAB_KEY]; nothing kept is shown. */
export const STORED: Record<ChatsTab, string | undefined> = { shown: undefined, pin: 'pin', hidden: 'hidden' }

/** Nothing kept, a damaged value or a later version's is shown. */
export const chatsTabOf = (stored: unknown): ChatsTab => (stored === STORED.pin ? 'pin' : stored === STORED.hidden ? 'hidden' : 'shown')

/** What the choice does now: with no PIN there is nothing to ask for. */
export const effective = (chosen: ChatsTab, pinSet: boolean): ChatsTab => (chosen === 'pin' && !pinSet ? 'shown' : chosen)

/** What a door to the Chats page does: opens it, asks for the PIN first, or goes elsewhere. */
export type ChatsWay = 'open' | 'ask' | 'away'
export const wayTo = (mode: ChatsTab, unlocked: boolean): ChatsWay => (mode === 'hidden' ? 'away' : mode === 'pin' && !unlocked ? 'ask' : 'open')

/** The pages a visit to Chats lasts through: the page, Choose chats, and a chat opened from it with its videos. */
export const inVisit = (path: string) => path === '/chats' || path === '/added-chats' || /^\/(chat|video|watch)\//.test(path)

const [unlocked, setUnlocked] = createSignal(false)
export const chatsUnlocked = unlocked
export const unlockChats = () => void setUnlocked(true)
/** The visit ended: the next one asks again. */
export const lockChats = () => void setUnlocked(false)
