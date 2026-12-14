import { createEffect, createSignal } from 'solid-js'
import { settings } from '../store'
import { api } from '../tg/rpc'
import { isBlurred, revealKey, showAll, type AccountContent, type Marked } from './sensitiveRules'

// The videos the viewer has shown this visit: memory only, so a reload blurs them again.
const [revealed, setRevealed] = createSignal<ReadonlySet<string>>(new Set())

// The account's own 18+ choice, asked once a session and only once the app's setting is on; read only
// (this app never sets it). Null until it answers, and after a failure: both leave the pictures blurred.
const [account, setAccount] = createSignal<AccountContent | null>(null)
let asked = false
createEffect(() => {
    if (!settings().showSensitive || asked) return
    asked = true
    api.contentSettings().then(setAccount, () => {
        setAccount(null)
        asked = false
    })
})

/** What the account says, for the setting's line; null while unknown. */
export const accountContent = account

/** Whether this video's pictures are blurred now (reactive: the setting, the account and the reveals). */
export const blurredNow = (v: Marked | null | undefined) => isBlurred(v, showAll(settings().showSensitive, account()), revealed())

/** Show this video's pictures until the page is reloaded. */
export const reveal = (v: Pick<Marked, 'chatId' | 'messageId'>) => setRevealed((s) => new Set(s).add(revealKey(v)))
