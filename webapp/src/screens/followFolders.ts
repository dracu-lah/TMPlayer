// Folders added whole, as the page keeps them up to date: read again when the folders are, one ask at a time,
// so a folder that stopped being followed is told once.
import { call } from '../tg/rpc'
import { t } from '../i18n'
import { me } from '../session'
import { follows, setFollows } from '../store'
import { showToast } from '../ui/Toast'
import type { FollowEdit } from '../tg/follow'

let turn: Promise<unknown> = Promise.resolve()

/** Settles the follows, with `edit` when the viewer just changed them. False when Telegram could not be read for it. */
export function followFolders(edit: FollowEdit = {}): Promise<boolean> {
    const run = turn.then(async () => {
        const user = me()
        const changes = edit.add || edit.drop || edit.ticked?.length || edit.unticked?.length
        // Nobody follows anything: Telegram is asked nothing.
        if (!follows().stored && !edit.add) return true
        if (!user) return !changes
        try {
            const got = await call('followFolders', [{ ...follows(), me: user.id, edit }])
            if (!got || me()?.id !== user.id) return !changes
            const { stopped, ...next } = got
            setFollows(next)
            for (const name of stopped) showToast({ text: t('folders.stopped_following', { name }) })
            return true
        } catch {
            return false
        }
    })
    turn = run.catch(() => {})
    return run
}

/** The picker unticked these: they leave the gate at once, before Telegram is read again. */
export function leaveOut(chats: ReadonlySet<number>) {
    const now = follows()
    if (now.through.some((id) => chats.has(id))) setFollows({ ...now, through: now.through.filter((id) => !chats.has(id)) })
}
