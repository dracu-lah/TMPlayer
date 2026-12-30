// What a link to a chat brings along, so its page has a name and a picture before its videos are read (UX T3).
// It comes back from `history.state`, which anything may have written: text of a sane length, else nothing.

const MAX_TEXT = 300

export interface KnownChat {
    title: string
    photo: string | null
    self: boolean
}

export function knownChat(state: unknown): KnownChat | null {
    const chat = (state as { chat?: unknown } | null | undefined)?.chat
    if (!chat || typeof chat !== 'object') return null
    const { title, photo, self } = chat as Record<string, unknown>
    if (typeof title !== 'string' || !title) return null
    return { title: title.slice(0, MAX_TEXT), photo: typeof photo === 'string' && photo.length <= MAX_TEXT ? photo : null, self: self === true }
}
