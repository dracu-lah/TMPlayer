// "Reduce blur" in this browser: the choice (this device only, never synced), what the system says
// (prefers-reduced-transparency, where a browser has it), and `html[data-noblur]`, which the
// stylesheet reads. An 18+ picture's blur never asks this.
import { createSignal, untrack } from 'solid-js'
import { blurChoiceOf, noBlur, type BlurChoice } from './blur.ts'
import { readKey, writeKey } from './fastState.ts'

const KEY = 'tmplayer-blur'

const query = typeof matchMedia === 'function' ? matchMedia('(prefers-reduced-transparency: reduce)') : null

const [choice, setChoice] = createSignal<BlurChoice>(blurChoiceOf(readKey(KEY)))
const [deviceOff, setDeviceOff] = createSignal(!!query?.matches)

export const blurChoice = choice
export const blurDeviceOff = deviceOff

function mark() {
    if (typeof document === 'undefined') return
    if (noBlur(untrack(choice), untrack(deviceOff))) document.documentElement.setAttribute('data-noblur', '')
    else document.documentElement.removeAttribute('data-noblur')
}

export function chooseBlur(next: BlurChoice) {
    setChoice(next)
    writeKey(KEY, next)
    mark()
}

query?.addEventListener?.('change', (e) => {
    setDeviceOff(e.matches)
    mark()
})
mark()
