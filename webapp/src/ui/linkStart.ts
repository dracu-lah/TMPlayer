// The start time a Telegram link named (`?t=`), from the video's page to the player: armed by the press on Play,
// taken once by the player, so a later visit resumes where the viewer left off as always.
let armed: { key: string; sec: number } | null = null

export function armStart(chatId: number, messageId: number, sec: number) {
    armed = sec > 0 ? { key: `${chatId}:${messageId}`, sec } : null
}

export function takeStart(chatId: number, messageId: number): number {
    const sec = armed?.key === `${chatId}:${messageId}` ? armed.sec : 0
    armed = null
    return sec
}
