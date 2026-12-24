// Folders added whole, as the page keeps them up to date: read again when the folders are, one ask at a time,
// so a folder that stopped being followed is told once.
import { call } from '../tg/rpc'
import { t } from '../i18n'
import { me } from '../session'
import { follows, rereadFollows, setFollows } from '../store'
import { showToast } from '../ui/Toast'
import { applyPicks, overStored } from '../ui/follows'
import type { FollowEdit } from '../tg/follow'

let turn: Promise<unknown> = Promise.resolve()
/** Counts the picker's Dones: an earlier one's ticks must not undo a later one's. */
let picks = 0

/** Settles the follows, with `edit` when the viewer just changed them. False when Telegram could not be read for it. */
export function followFolders(edit: FollowEdit = {}): Promise<boolean> {
    const mine = picks
    const run = turn.then(async () => {
        const changes = edit.add || edit.drop || edit.ticked?.length || edit.unticked?.length
        try {
            const { ok, got } = await overStored(rereadFollows, async (now) => {
                const user = me()
                // Nobody follows anything: Telegram is asked nothing.
                if (!now.stored && !edit.add) return { ok: true }
                if (!user) return { ok: !changes }
                const sent = mine === picks ? edit : { add: edit.add, drop: edit.drop }
                const got = await call('followFolders', [{ ...now, me: user.id, edit: sent }])
                return !got || me()?.id !== user.id ? { ok: !changes } : { ok: true, got }
            })
            if (got) {
                const { stopped, ...next } = got
                setFollows(next)
                for (const name of stopped) showToast({ text: t('folders.stopped_following', { name }) })
            }
            return ok
        } catch {
            return false
        }
    })
    turn = run.catch(() => {})
    return run
}

/** The picker's Done: saved at once, so a reload, a failed read or a pass in flight keeps an unticked chat out. */
export function leaveOut(ticked: ReadonlySet<number>, unticked: ReadonlySet<number>) {
    picks++
    setFollows(applyPicks(follows(), ticked, unticked))
}
