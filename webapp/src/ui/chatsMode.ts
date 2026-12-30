// What the Chats tab setting does for the open account (the setting is this browser's, the PIN the
// account's). The pad's code is Profiles' own chunk, fetched when it is first asked for.
import { activeProfile } from '../accounts'
import { chatsTabOf, chatsTabStored, chatsUnlocked, effective, unlockChats, wayTo } from './chatsTab'

export const chatsMode = () => effective(chatsTabOf(chatsTabStored()), !!activeProfile()?.pin)
export const chatsHidden = () => chatsMode() === 'hidden'
export const chatsWay = () => wayTo(chatsMode(), chatsUnlocked())

/** The PIN for a visit to Chats; true once it may open. */
export async function passChatsPin(signal: AbortSignal): Promise<boolean> {
    const ok = await (await import('./Profiles')).askChatsPin(signal)
    if (ok && !signal.aborted) unlockChats()
    return ok
}
