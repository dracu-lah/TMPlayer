import { createSignal } from 'solid-js'
import { settings } from '../store'
import { isBlurred, revealKey, type Marked } from './sensitiveRules'

// The videos the viewer has shown this visit: memory only, so a reload blurs them again.
const [revealed, setRevealed] = createSignal<ReadonlySet<string>>(new Set())

/** Whether this video's pictures are blurred now (reactive: the setting and the reveals). */
export const blurredNow = (v: Marked | null | undefined) => isBlurred(v, settings().showSensitive, revealed())

/** Show this video's pictures until the page is reloaded. */
export const reveal = (v: Pick<Marked, 'chatId' | 'messageId'>) => setRevealed((s) => new Set(s).add(revealKey(v)))
