// 18+ pictures (LG8). A video Telegram marks 18+ shows its pictures blurred until the viewer shows
// them: for good with the setting "Show sensitive media without blur", else for that video until the
// page is reloaded (the apps' reveal, kept in memory only).

export interface Marked {
    chatId: number
    messageId: number
    sensitive?: boolean
}

/** The key one video is revealed under. */
export const revealKey = (v: Pick<Marked, 'chatId' | 'messageId'>) => `${v.chatId}:${v.messageId}`

/** Whether `v`'s pictures are blurred now. Anything not marked 18+ never is. */
export function isBlurred(v: Marked | null | undefined, showAll: boolean, revealed: ReadonlySet<string>): boolean {
    if (!v || v.sensitive !== true || showAll) return false
    return !revealed.has(revealKey(v))
}
