// The sheets behind the player's menu that are more than a list of choices: bookmarks (the app's
// PlayerBookmarkSheets) and subtitle style and timing (the "Subtitle style and timing" page). The
// "?" key sheet is sheets.tsx's (ShortcutsSheet), as are the picker, menu and sheet frames.
import { createSignal, For, Show } from 'solid-js'
import { Add01Icon, Delete02Icon, MinusSignIcon, PencilEdit02Icon } from '@hugeicons/core-free-icons'
import { Icon } from '../ui/Icon'
import { formatNumber, t } from '../i18n'
import { PhoneSheet } from './sheets'
import { DEFAULT_LOOK, MAX_NOTE, type Bookmark, type SubtitleLook } from './keep'
import { LookPreview, LookSliders } from '../ui/LookControls'

/** SeekMath.clock, passed in so this file does not import the controls that import it. */
type Clock = (seconds: number) => string

export function BookmarksSheet(props: {
    list: () => Bookmark[]
    clock: Clock
    onHere: () => void
    onPlay: (b: Bookmark) => void
    onNote: (b: Bookmark, note: string) => void
    onDelete: (b: Bookmark) => void
    onClose: () => void
}) {
    const [editing, setEditing] = createSignal<number | null>(null)
    let input: HTMLInputElement | undefined
    const save = (b: Bookmark) => {
        props.onNote(b, input?.value ?? '')
        setEditing(null)
    }
    return (
        <PhoneSheet title={t('player.bookmarks')} note={t('player.bookmarks_count', { count: props.list().length })} onClose={props.onClose} class="bookmarks">
            <button type="button" class="pc-choice" onClick={props.onHere}>
                <span class="pc-choice-icon"><Icon icon={Add01Icon} size={22} /></span>
                <span>{t('player.add_bookmark')}</span>
            </button>
            <Show when={props.list().length} fallback={<p class="pc-empty">{t('player.bookmarks_empty')}</p>}>
                <ul class="pc-bookmarks">
                    <For each={props.list()}>
                        {(b) => (
                            <li>
                                <Show
                                    when={editing() === b.id}
                                    fallback={
                                        <>
                                            <button type="button" class="pc-bookmark" onClick={() => props.onPlay(b)} aria-label={`${t('player.bookmark_play')}: ${props.clock(b.at)}`}>
                                                <strong>{props.clock(b.at)}</strong>
                                                <span>{b.note || t('player.bookmark_add_note')}</span>
                                            </button>
                                            <button type="button" class="pc-round small" aria-label={b.note ? t('player.bookmark_edit_note') : t('player.bookmark_add_note')} title={b.note ? t('player.bookmark_edit_note') : t('player.bookmark_add_note')} onClick={() => setEditing(b.id)}>
                                                <Icon icon={PencilEdit02Icon} size={20} />
                                            </button>
                                            <button type="button" class="pc-round small" aria-label={t('player.bookmark_delete')} title={t('player.bookmark_delete')} onClick={() => props.onDelete(b)}>
                                                <Icon icon={Delete02Icon} size={20} />
                                            </button>
                                        </>
                                    }
                                >
                                    <form
                                        class="pc-note-edit"
                                        onSubmit={(e) => {
                                            e.preventDefault()
                                            save(b)
                                        }}
                                    >
                                        <label>
                                            <span>{t('player.bookmark_note_title', { time: props.clock(b.at) })}</span>
                                            <input ref={(el) => (input = el, queueMicrotask(() => el.focus()))} type="text" maxLength={MAX_NOTE} value={b.note} placeholder={t('player.bookmark_note_hint')} />
                                        </label>
                                        <button type="submit" class="pc-sheet-button primary">{t('player.bookmark_save_note')}</button>
                                    </form>
                                </Show>
                            </li>
                        )}
                    </For>
                </ul>
            </Show>
        </PhoneSheet>
    )
}

const SIZES: SubtitleLook['size'][] = ['small', 'medium', 'large', 'extra_large']
const COLOURS: SubtitleLook['colour'][] = ['white', 'yellow', 'cyan', 'green', 'pink']
const EDGES: SubtitleLook['edge'][] = ['outline', 'shadow', 'none']
const BOXES: SubtitleLook['box'][] = [0, 35, 60, 80, 100]
const POSITIONS: SubtitleLook['position'][] = ['bottom', 'raised', 'high']
export { SIZES }

/** "+0.3 s", "-1.2 s". */
export const delayText = (d: number) => `${d > 0 ? '+' : ''}${t('format.seconds_short', { seconds: formatNumber(d, { minimumFractionDigits: 1, maximumFractionDigits: 1 }) })}`

function Row<T extends string | number>(props: { label: string; values: T[]; current: T; text: (v: T) => string; onPick: (v: T) => void }) {
    return (
        <div class="pc-opt">
            <div class="pc-opt-label">{props.label}</div>
            <div class="pc-tiles opts" role="radiogroup" aria-label={props.label}>
                <For each={props.values}>
                    {(v) => (
                        <button type="button" class="pc-tile" role="radio" aria-checked={props.current === v} onClick={() => props.onPick(v)}>
                            {props.text(v)}
                        </button>
                    )}
                </For>
            </div>
        </div>
    )
}

/** The link to copy by hand, when the browser refused the clipboard (Copy link at this time): one field, selected, ready for the long press or Ctrl+C. */
export function LinkSheet(props: { link: string; onClose: () => void }) {
    return (
        <PhoneSheet title={t('player.copy_link_at_time')} onClose={props.onClose} class="link-sheet">
            <input
                ref={(el) => setTimeout(() => (el.focus({ preventScroll: true }), el.select()), 0)}
                class="link-field"
                type="text"
                readonly
                dir="ltr"
                value={props.link}
                aria-label={t('common.copy_link')}
                onFocus={(e) => e.currentTarget.select()}
            />
        </PhoneSheet>
    )
}

export function TimingSheet(props: {
    delay: () => number
    onDelay: (d: number) => void
    look: () => SubtitleLook
    onLook: (l: SubtitleLook) => void
    onClose: () => void
}) {
    const step = (up: boolean) => props.onDelay(Math.round((props.delay() + (up ? 0.1 : -0.1)) * 10) / 10)
    const set = <K extends keyof SubtitleLook>(key: K, value: SubtitleLook[K]) => {
        // A preset is a quick step: it replaces the free figure it stands for (T15).
        const free = key === 'size' ? { sizePercent: undefined } : key === 'position' ? { positionPercent: undefined } : {}
        props.onLook(JSON.parse(JSON.stringify({ ...props.look(), [key]: value, ...free })) as SubtitleLook)
    }
    const isDefault = () => JSON.stringify(props.look()) === JSON.stringify(DEFAULT_LOOK)
    return (
        <PhoneSheet title={t('player.subtitle_style_and_timing')} onClose={props.onClose} class="timing">
            <div class="pc-fine">
                <div class="pc-fine-head">{t('tracks.section_timing')}</div>
                <div class="pc-fine-detail">{props.delay() === 0 ? t('tracks.delay_none') : t('tracks.delay_step', { delay: delayText(props.delay()) })}</div>
                <div class="pc-fine-row">
                    <button type="button" class="pc-round" aria-label={t('tracks.subtitles_earlier')} title={t('tracks.subtitles_earlier')} onClick={() => step(false)}>
                        <Icon icon={MinusSignIcon} size={24} />
                    </button>
                    <span class="pc-fine-value" aria-live="polite">{delayText(props.delay())}</span>
                    <button type="button" class="pc-round" aria-label={t('tracks.subtitles_later')} title={t('tracks.subtitles_later')} onClick={() => step(true)}>
                        <Icon icon={Add01Icon} size={24} />
                    </button>
                </div>
                <Show when={props.delay() !== 0}>
                    <button type="button" class="pc-sheet-button" onClick={() => props.onDelay(0)}>{t('tracks.reset_timing')}</button>
                </Show>
            </div>
            <div class="pc-fine">
                <div class="pc-fine-head">{t('tracks.section_look')}</div>
                <LookPreview look={props.look()} onLook={props.onLook} />
                <Row label={t('subtitles.size')} values={SIZES} current={props.look().size} text={(v) => t(`subtitles.size_${v}`)} onPick={(v) => set('size', v)} />
                <Row label={t('subtitles.colour')} values={COLOURS} current={props.look().colour} text={(v) => t(`subtitles.colour_${v}`)} onPick={(v) => set('colour', v)} />
                <Row label={t('subtitles.edge')} values={EDGES} current={props.look().edge} text={(v) => t(`subtitles.edge_${v}`)} onPick={(v) => set('edge', v)} />
                <Row label={t('subtitles.box')} values={BOXES} current={props.look().box} text={(v) => (v === 0 ? t('common.off') : t('subtitles.box_percent', { percent: v }))} onPick={(v) => set('box', v)} />
                <Row label={t('subtitles.position')} values={POSITIONS} current={props.look().position} text={(v) => t(`subtitles.position_${v}`)} onPick={(v) => set('position', v)} />
                <LookSliders look={props.look()} onLook={props.onLook} idPrefix="sheet-look" />
                <Show when={!isDefault()}>
                    <button type="button" class="pc-sheet-button" onClick={() => props.onLook(DEFAULT_LOOK)}>{t('subtitles.default_look')}</button>
                </Show>
            </div>
        </PhoneSheet>
    )
}


