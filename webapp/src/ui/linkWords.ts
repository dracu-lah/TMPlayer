// What may be a Telegram link, before the worker is asked to read it with core's TelegramLinks: a cheap gate, not a parser.
const MAYBE = /t\.me\/|telegram\.(me|dog)\/|tg:/i

/** As much as is handed to the parser from what another app shared or an address carried. */
const MAX = 8_000

export const mayBeLink = (text: string) => text.length <= MAX && MAYBE.test(text)

/** A shared link's words from the address (`/open?url=&text=&title=`, the manifest's share_target): one text for the parser. */
export const sharedWords = (params: Record<string, string | string[] | undefined>) =>
    [params.url, params.text, params.title].flat().filter(Boolean).join(' ').slice(0, MAX)
