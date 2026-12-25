// A basic group upgraded to a supergroup gets a new chat id (the apps' ChatUpgrades). The link is Telegram's own
// `chat.migratedTo` on the raw chats the lists already bring: no name is compared and nothing more is asked.
// A link counts only once the supergroup is listed too, so one the viewer cannot open is ignored. Worker only.

/** The old chat's id and the new one's, as the app knows chats. */
export type Link = [old: number, next: number]

const CHANNEL_ZERO = -1_000_000_000_000
const isChannelId = (n: unknown): n is number => Number.isSafeInteger(n) && (n as number) > 0 && (n as number) < -CHANNEL_ZERO

export function upgradeLinks() {
    const links = new Map<number, number>()
    const open = new Set<number>()
    return {
        /** Takes what one listed peer says; anything that is not as expected says nothing. */
        note(peer: unknown) {
            const { id, raw } = (peer ?? {}) as { id?: unknown; raw?: { _?: unknown; left?: unknown; migratedTo?: { _?: unknown; channelId?: unknown } } }
            if (!Number.isSafeInteger(id) || !raw) return
            if (raw._ === 'channel' && !raw.left) open.add(id as number)
            const to = raw.migratedTo
            if (raw._ === 'chat' && (id as number) < 0 && to?._ === 'inputChannel' && isChannelId(to.channelId)) links.set(id as number, CHANNEL_ZERO - to.channelId)
        },
        links: (): Link[] => [...links].filter(([, next]) => open.has(next)),
        clear() {
            links.clear()
            open.clear()
        },
    }
}
