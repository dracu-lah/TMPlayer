// The web half of core's Effects.kt: Full, Subtle or Off, behind one switch, "Reduce animations". The
// system's animations off (prefers-reduced-motion) wins, through CSS and ui/motion.ts.

export type Effects = 'full' | 'subtle' | 'off'

/** The choice in force. '' is never chosen: the older Reduce motion's On, which was a press, is Off; all else is Full. */
export const effectsOf = (s: { effects?: string; reduceMotion?: string }): Effects => {
    if (s.effects === 'subtle' || s.effects === 'off' || s.effects === 'full') return s.effects
    return !s.effects && s.reduceMotion === 'on' ? 'off' : 'full'
}

/** What the switch "Reduce animations" writes. 'off' is only ever read, from a choice saved earlier. */
export const reducing = (on: boolean): Effects => (on ? 'subtle' : 'full')

/** What `html[data-motion]` says for [level]; absent at Full, where the system's own query decides. */
export const motionMark = (level: Effects): 'subtle' | 'reduce' | undefined => (level === 'full' ? undefined : level === 'off' ? 'reduce' : 'subtle')

/** Whether Home offers the recommended settings: a weak device with everything on by default and moving. */
export const showEffectsCard = (s: { chosen: boolean; dismissed: boolean; memoryGb: number | undefined; systemStill: boolean }): boolean =>
    !s.chosen && !s.dismissed && !s.systemStill && s.memoryGb !== undefined && s.memoryGb <= 2
