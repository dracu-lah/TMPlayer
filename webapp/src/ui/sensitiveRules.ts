// 18+ pictures (LG8). A video Telegram marks 18+ shows its pictures blurred until the viewer shows
// them: for good with the setting "Show sensitive media without blur", else for that video until the
// page is reloaded (the apps' reveal, kept in memory only).

export interface Marked {
    chatId: number
    messageId: number
    sensitive?: boolean
}

/** What Telegram says of the account's own 18+ choice (account.getContentSettings). */
export interface AccountContent {
    enabled: boolean
    canChange: boolean
}

/**
 * Whether 18+ pictures may show unblurred: only with the app's setting on AND the Telegram account
 * allowing sensitive content. No answer (not asked yet, or it failed) is a no: blurred.
 */
export const showAll = (setting: boolean, account: AccountContent | null | undefined): boolean => setting === true && account?.enabled === true

/** The key one video is revealed under. */
export const revealKey = (v: Pick<Marked, 'chatId' | 'messageId'>) => `${v.chatId}:${v.messageId}`

/** Whether `v`'s pictures are blurred now. Anything not marked 18+ never is. */
export function isBlurred(v: Marked | null | undefined, showAll: boolean, revealed: ReadonlySet<string>): boolean {
    if (!v || v.sensitive !== true || showAll) return false
    return !revealed.has(revealKey(v))
}
