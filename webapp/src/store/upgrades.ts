// ui/upgrades.ts over what the page keeps: the worker's links (tg/upgrades.ts) are carried one batch at a time,
// and the lists' signals told, so Home, the chats and the picker show the supergroup at once.
import { createSignal } from 'solid-js'
import { carryUpgrades, type UpgradeIo } from '../ui/upgrades'
import { readStored, writeKept } from './kv'
import { setSettings, settings } from './settings'
import { addedIds, follows, setAddedIdsSignal, setFollows, setStarredIds, starredIds } from './chats'

/** The added chats carried this session, new id by old, for a picker whose ticks were seeded before. */
const [carriedAdded, setCarriedAdded] = createSignal<ReadonlyMap<number, number>>(new Map())
export { carriedAdded }

let turn: Promise<unknown> = Promise.resolve()

export function followUpgrades(links: readonly (readonly [number, number])[], me: number): Promise<unknown> {
    const io: UpgradeIo = {
        read: readStored,
        write: writeKept,
        settings: () => settings() as unknown as Record<string, unknown>,
        saveSettings: (patch) => {
            const next = { ...settings(), ...patch }
            setSettings(next)
            return writeKept('settings', next)
        },
        added: (next) => {
            const old = links.find((l) => l[1] === next)?.[0]
            if (old !== undefined) setCarriedAdded(new Map([...carriedAdded(), [old, next]]))
            setAddedIdsSignal(new Set([...(addedIds() ?? []), next]))
        },
        starred: (next) => setStarredIds(new Set([...starredIds(), next])),
        leftOut: (next, stored) => setFollows({ ...follows(), stored, through: follows().through.filter((id) => id !== next) }),
    }
    return (turn = turn.then(() => carryUpgrades(links, me, io)))
}
