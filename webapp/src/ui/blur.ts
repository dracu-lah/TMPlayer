// The web half of core's ReduceBlur.kt (change both sides together). Pure, so it runs under `node --test`.

export type BlurChoice = 'automatic' | 'on' | 'off'

/** The stored word; anything else reads as Automatic. */
export const blurChoiceOf = (stored: unknown): BlurChoice => (stored === 'on' || stored === 'off' ? stored : 'automatic')

/** Whether decorative blur is left out. A choice made by hand beats the device. */
export const noBlur = (choice: BlurChoice, deviceOff: boolean): boolean => choice === 'on' || (choice === 'automatic' && deviceOff)
