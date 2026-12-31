// An episode's quality versions, chosen from its chip (issue #43; the apps' VersionsPicker): the same
// list the apps show, best first, the version playing marked. A bottom sheet on a phone width, a
// centred dialog on the desktop and TV layouts (versions.css). One modal `<dialog>`, so the browser's
// Back, Escape and the TV's Back close it, the remote stays inside it, and the focus goes back to the
// chip that opened it. The focus lands on the version playing the moment it opens. Choosing one
// remembers it for this browser (the same choice the copies list of a video's page keeps) and the row
// plays it from then on; choosing the one playing only closes.
import { linger } from '../../ui/linger'
import { createEffect, createSignal, For, Show } from 'solid-js'
import { Tick02Icon } from '@hugeicons/core-free-icons'
import { t } from '../../i18n'
import { Icon } from '../../ui/Icon'
import { arrowKeys } from '../../ui/arrows'
import { dot, factsLine } from '../../ui/dot'
import { form } from '../../form'
import { chooseCopyOf } from '../../copies'
import { shortLength, size } from '../VideoList'
import { TagsInfo } from '../../ui/TagsInfo'
import type { EpisodeRef, EpisodeVersionRef, VideoItem } from '../../tg/types'

/** Rows shown at once; More shows the next as many (a long list is never drawn whole). */
export const PICKER_PAGE = 50

/** What the picker is open for: the episode, the version its row plays now, the title, and whether the episode is watched. */
export interface PickerTarget {
    episode: Pick<EpisodeRef, 'versions' | 'code'>
    playing: VideoItem
    title: string
    watched: boolean
    /** Called with the version chosen, once, after it is remembered. */
    onPick?: (item: VideoItem) => void
}

const same = (a: VideoItem, b: VideoItem) => a.chatId === b.chatId && a.messageId === b.messageId

export function VersionsPicker(props: { target: PickerTarget | null; onClose: () => void }) {
    let dialog!: HTMLDialogElement
    let list: HTMLUListElement | undefined
    const [shown, setShown] = createSignal(PICKER_PAGE)

    createEffect(() => {
        const now = props.target
        if (now && !dialog.open) {
            setShown(PICKER_PAGE)
            // The version playing, at once: the options are drawn before this runs, and an open dialog takes the focus.
            dialog.showModal()
            // Once more for a browser that had not taken it, never over a focus the viewer has moved since.
            requestAnimationFrame(() => list?.contains(document.activeElement) || focusPlaying())
            focusPlaying()
        } else if (!now && dialog.open) dialog.close()
    })

    /** The version playing, or the first one, takes the focus. */
    const focusPlaying = () => {
        const options = list?.querySelectorAll<HTMLElement>('[role=option]')
        const mine = options ? [...options].find((o) => o.getAttribute('aria-selected') === 'true') : undefined
        ;(mine ?? options?.[0])?.focus()
    }

    // What the sheet shows, kept while the closed one fades.
    const view = linger(() => props.target)
    const count = () => view()?.episode.versions.length ?? 0
    const detail = (v: EpisodeVersionRef) => [size(v.item.size), shortLength(v.item.duration), view()?.watched ? t('series.watched_label') : ''].filter(Boolean).join(dot)
    const pick = (v: EpisodeVersionRef) => {
        const now = props.target
        if (!now) return
        if (!same(v.item, now.playing)) {
            // Remembered for this browser; the row plays it from now on.
            chooseCopyOf(v.item, now.episode.versions.map((x) => x.item))
            now.onPick?.(v.item)
        }
        props.onClose()
    }
    const more = () => {
        const from = shown()
        setShown(from + PICKER_PAGE)
        queueMicrotask(() => list?.querySelectorAll<HTMLElement>('[role=option]')[from]?.focus())
    }

    return (
        <dialog
            class="versions-picker"
            ref={dialog}
            aria-labelledby="versions-picker-title"
            onClose={() => props.target && props.onClose()}
            onCancel={() => props.onClose()}
            onClick={(e) => e.target === dialog && props.onClose()}
        >
            <Show when={view()}>
                {(now) => (
                    <>
                        <span class="versions-grip" aria-hidden="true" />
                        <header class="versions-head">
                            <h2 id="versions-picker-title">{now().title}</h2>
                            <p class="muted small">{[now().episode.code, t('detail.versions', { count: count() })].join(dot)}</p>
                        </header>
                        <ul class="versions-list" ref={list} role="listbox" aria-label={t('detail.copies_title')} onKeyDown={(e) => form() !== 'tv' && arrowKeys(e, e.currentTarget, '[role=option]', { vertical: true })}>
                            <For each={now().episode.versions.slice(0, shown())}>
                                {(v) => (
                                    <li role="presentation">
                                        <button type="button" role="option" class="versions-option" aria-selected={same(v.item, now().playing)} onClick={() => pick(v)}>
                                            <span class="versions-text">
                                                <span class="versions-label">{v.label}</span>
                                                <span class="muted small">{factsLine(detail(v))}</span>
                                            </span>
                                            <Show when={same(v.item, now().playing)}>
                                                <Icon icon={Tick02Icon} size={22} />
                                            </Show>
                                        </button>
                                    </li>
                                )}
                            </For>
                        </ul>
                        <Show when={count() > shown()}>
                            <button type="button" class="link versions-more" onClick={more}>
                                {`${t('common.more')}${dot}${count() - shown()}`}
                            </button>
                        </Show>
                        <div class="confirm-buttons">
                            <TagsInfo facts={now().episode.versions.slice(0, shown()).map((v) => v.facts ?? [])} />
                            <button type="button" class="link" onClick={() => props.onClose()}>
                                {t('common.close')}
                            </button>
                        </div>
                    </>
                )}
            </Show>
        </dialog>
    )
}
