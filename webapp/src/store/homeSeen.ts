import { createSignal } from 'solid-js'
import type { HomePage } from '../tg/types'

/** Home as last drawn: Home paints from it on coming back, and the end screen of the player reads its Recently added row (HX107). */
export const [lastHome, setLastHome] = createSignal<HomePage | null>(null)
