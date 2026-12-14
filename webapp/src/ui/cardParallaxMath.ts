// The pure figures of the card parallax (cardParallax.ts), apart so a node test can read them.

/** Where a card's centre sits against the middle of the screen on one axis: -1 at the start edge, 1 at the end, held inside. */
export function parallaxTravel(centre: number, viewport: number): number {
    if (!Number.isFinite(centre) || !Number.isFinite(viewport) || viewport <= 0) return 0
    return Math.max(-1, Math.min(1, (centre - viewport / 2) / (viewport / 2)))
}

/** How far the picture slides, in px, for a card `extent` px across at `travel`: against the card's own movement, never past the room `scale` leaves. */
export function parallaxShift(travel: number, extent: number, scale: number): number {
    if (!Number.isFinite(travel) || !Number.isFinite(extent) || !Number.isFinite(scale)) return 0
    const room = ((scale - 1) / 2) * extent
    return 0 - Math.max(-1, Math.min(1, travel)) * room
}
