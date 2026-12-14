/**
 * How much of a page's dwell is left. A pause keeps it (the bar is frozen in place, so the timer
 * resumes where the bar stopped); a new page, or the bar being taken off (stopped, reduced motion,
 * idle sleep), restarts it whole, as the bar restarts empty then.
 */
export function createDwell(full: number) {
    let page = -1
    let left = full
    return {
        left: () => left,
        /** The page up; a different page than before starts its dwell whole. */
        at(next: number) {
            if (next !== page) {
                page = next
                left = full
            }
        },
        /** The bar went off: the dwell starts whole when it comes back. */
        reset() {
            left = full
        },
        /** The clock ran for [ms] before stopping. */
        spend(ms: number) {
            left = Math.max(0, left - ms)
        },
    }
}
