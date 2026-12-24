// Home's offer of another device's chats (the apps' ResumeSync.takeChats). Pure, so it is tested alone.
import type { SyncChats } from './format'

export interface Picked {
    chatId: number
    title: string
}

/**
 * The choice to write for `offer`: its chats beside what was picked here. Null when this account's
 * list (`here`) lacks one of them: the present choice is kept, never a part of the offer in silence.
 */
export function offeredPick(offer: SyncChats, here: readonly { id: number; title: string }[], chosen: readonly Picked[], picked: boolean): Picked[] | null {
    const titles = new Map(here.map((c) => [c.id, c.title]))
    if (offer.ids.some((id) => !titles.has(id))) return null
    const next = new Map((picked ? chosen : []).map((c) => [c.chatId, c.title]))
    for (const id of offer.ids) next.set(id, titles.get(id)!)
    return [...next].map(([chatId, title]) => ({ chatId, title }))
}

/** Whether every offered folder is now followed (`on`): else none is taken, so none leaves the offer for good. */
export const foldersTaken = (offer: SyncChats, on: readonly number[]): boolean => offer.folders.every((f) => on.includes(f.id))
