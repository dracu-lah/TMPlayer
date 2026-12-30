// What the Reload button does (install.ts applyUpdate), apart so node can test it.

interface Box {
    addEventListener(type: 'controlling', listener: () => void): void
    messageSkipWaiting(): void
}

/** A waiting worker takes over and then the page reloads; with none waiting (it took over by itself) the page just reloads. */
export function applyWaiting(wb: Box | null, registration: { waiting: unknown } | undefined, reload: () => void) {
    if (!wb || !registration?.waiting) return reload()
    wb.addEventListener('controlling', () => reload())
    wb.messageSkipWaiting()
}
