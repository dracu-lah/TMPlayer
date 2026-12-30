// "Fix this video" (the apps' FixVideoSheet, 2026-12-05): one dialog in place of Rename, Choose the
// right poster and Wrong title?, and the web's first "No match". Three parts: Name (the field and
// "Use the file name"), Poster and details (Automatic, Choose the right title, No match: the one
// stored is marked, so a save never changes it by itself), and, once the title report has its inbox,
// "Tell the developer the right title", never ticked until the viewer ticks it. Save writes all of
// it at once for the video and its other copies (copies.ts renameVideo, store setPick/setNoMatch,
// carried by the sync file in the apps' lines). Keyboard and remote: the field takes focus with its
// text selected, Tab and the arrows walk the parts, Enter saves, Escape (Back) closes the title list
// first, then the sheet, and focus goes back to where it was.
import { linger } from './linger'
import { createEffect, createSignal, For, Show } from 'solid-js'
import { t } from '../i18n'
import { renamedTitle, renameVideo } from '../copies'
import { AUTO, canReport, captionChoice, changes, matchOf, planOf, type Match } from '../fix'
import { cleanTitle, countOf, groupStep, RENAME_MAX, typed } from '../rename'
import { noMatchOf, pickOf, setNoMatch, setPick } from '../store'
import { hasOwnPoster, ownPosterFits, ownPosterUrl, putOwnPosters, removeOwnPosters } from '../store/ownPoster'
import { prepare } from '../ownPosterFile'
import { MAX_COUNT, type Refusal } from '../ownPoster'
import { api } from '../tg/rpc'
import type { VideoItem } from '../tg/types'
import { canReportTitle, fixTarget as target, reportTitle, setFixTarget as setTarget, type Ref } from './fixTarget'
import { openPosterPicker } from './PosterPicker'
import './rename.css'

export function FixSheet() {
    let dialog!: HTMLDialogElement
    let field: HTMLInputElement | undefined
    const [value, setValue] = createSignal('')
    // What the post's caption reads as ("" for no caption), once the worker has said.
    const [caption, setCaption] = createSignal('')
    const [start, setStart] = createSignal<Match>(AUTO)
    const [match, setMatch] = createSignal<Match>(AUTO)
    const [pickedLabel, setPickedLabel] = createSignal<string | null>(null)
    const [pickOthers, setPickOthers] = createSignal<VideoItem[]>([])
    const [report, setReport] = createSignal(false)
    // "Choose your own picture": a file from this device, cut and kept in this browser only. `ownNew` is the cut
    // picture waiting for Save, `ownGone` the viewer's "Remove", `ownShown` the picture on show (new or kept).
    const [ownNew, setOwnNew] = createSignal<Blob | null>(null)
    const [ownGone, setOwnGone] = createSignal(false)
    const [ownShown, setOwnShown] = createSignal<string | null>(null)
    const [ownWhy, setOwnWhy] = createSignal<Refusal | null>(null)
    const [ownBusy, setOwnBusy] = createSignal(false)
    let picker: HTMLInputElement | undefined
    // What the sheet shows, kept while the closed one fades.
    const view = linger(target)
    const ownKept = () => !!view() && hasOwnPoster(view()!.item.chatId, view()!.item.messageId)
    const hasPicture = () => !ownGone() && (ownNew() !== null || ownKept())
    const ownChanged = () => ownNew() !== null || (ownGone() && ownKept())
    // A preview of a file chosen here is this sheet's own blob URL (revoked when replaced); a kept picture's is the store's.
    const showOwn = (url: string | null) => {
        const old = ownShown()
        if (old && ownMine.has(old) && old !== url) {
            URL.revokeObjectURL(old)
            ownMine.delete(old)
        }
        if (url && ownNew()) ownMine.add(url)
        setOwnShown(url)
    }
    const ownMine = new Set<string>()
    // A second press while the first is written is the same press again.
    let done = false
    let alone = false

    // The name the sheet opened with: a press outside leaves typed words alone.
    let first = ''

    createEffect(() => {
        const now = target()
        if (now && !dialog.open) {
            done = false
            alone = false
            setValue((first = renamedTitle(now.item) ?? now.shown))
            const stored = matchOf(pickOf(now.item.chatId, now.item.messageId), noMatchOf(now.item.chatId, now.item.messageId))
            setStart(stored)
            setMatch(stored)
            setPickedLabel(null)
            setCaption('')
            // No answer (the message is gone, the chat cannot be asked): the choice is not offered.
            api.captionTitle(now.item.chatId, now.item.messageId).then((title) => target() === now && setCaption(title), () => {})
            setPickOthers([])
            setReport(false)
            setOwnNew(null)
            setOwnGone(false)
            setOwnWhy(null)
            setOwnBusy(false)
            showOwn(null)
            if (hasOwnPoster(now.item.chatId, now.item.messageId)) {
                void ownPosterUrl(now.item.chatId, now.item.messageId).then((url) => target() === now && !ownNew() && setOwnShown(url))
            }
            find()
            dialog.showModal()
            field?.focus()
            field?.select()
        } else if (!now && dialog.open) dialog.close()
    })

    const fileTitle = () => view()?.item.title ?? ''
    const plan = () => {
        const now = view()
        return now ? planOf(value(), now.shown, fileTitle(), renamedTitle(now.item), start(), match()) : null
    }
    const reportable = () => canReportTitle() && canReport(value(), fileTitle())
    const close = () => {
        const now = target()
        setTarget(null)
        const back = now?.back
        if (back instanceof HTMLElement && back.isConnected) queueMicrotask(() => back.focus())
    }
    // The group of copies the fix is written to: found when the sheet opens (local data in the worker), waited for at Save, never given up on silently.
    let group: Promise<readonly Ref[] | null> = Promise.resolve([])
    const [lost, setLost] = createSignal(false)
    const find = () => {
        const now = target()
        if (!now) return
        setLost(false)
        alone = false
        const copies = now.copies
        group = (typeof copies === 'function' ? copies() : Promise.resolve(copies)).then(
            (refs) => refs,
            () => (setLost(true), null),
        )
    }
    // `alone` is the viewer's yes to "this copy only" once the others could not be found.
    const write = async () => {
        const now = target()
        const p = plan()
        if (!now || !p || done) return
        done = true
        const sending = report() && reportable()
        if (changes(p) || ownChanged()) {
            const others = await group
            if (groupStep(others, alone) === 'ask') {
                // The others were not found: say so and keep the sheet; Save again fixes this copy only, Try again looks once more.
                alone = true
                done = false
                return
            }
            const files: Ref[] = [now.item, ...(others ?? [])]
            // The picture first: if this browser will not keep it nothing else is half written, and the sheet stays to say so.
            const chosen = ownNew()
            if (chosen) {
                const kept = await putOwnPosters(files, chosen)
                if (kept !== 'done') {
                    setOwnWhy(kept === 'full' ? 'full' : 'space')
                    done = false
                    return
                }
            } else if (ownGone() && ownKept()) removeOwnPosters(files)
            // Closed first, so the fading sheet does not redraw with what was just written.
            close()
            if (p.rename) renameVideo(now.item, p.rename === 'reset' ? null : cleanTitle(value()), others ?? [])
            if (p.match?.kind === 'pick') setPick([...files, ...pickOthers()], p.match.pick)
            else if (p.match?.kind === 'none') setNoMatch(files, true)
            else if (p.match) setPick(files, null)
        }
        close()
        if (sending) reportTitle(now.item)
    }
    const save = (e: Event) => {
        e.preventDefault()
        void write()
    }
    const choose = () => {
        const now = target()
        if (!now) return
        openPosterPicker(now.item, now.extra, {
            onChoose: (chosen) => {
                setMatch({ kind: 'pick', pick: chosen.pick })
                setPickedLabel(chosen.label)
                setPickOthers(chosen.others)
            },
            onReset: match().kind === 'pick' ? () => setMatch(AUTO) : undefined,
        })
    }
    // A file chosen: checked by its bytes, cut and kept for Save; a refusal is a plain sentence under the line.
    const chooseFile = async (file: File | undefined) => {
        const now = target()
        if (!file || !now) return
        setOwnWhy(null)
        if (!ownPosterFits([now.item])) return void setOwnWhy('full')
        setOwnBusy(true)
        const made = await prepare(file)
        setOwnBusy(false)
        if (target() !== now) return
        if (!made.ok) return void setOwnWhy(made.why)
        setOwnNew(made.jpeg)
        setOwnGone(false)
        showOwn(URL.createObjectURL(made.jpeg))
    }
    const removeOwn = () => {
        setOwnNew(null)
        setOwnGone(true)
        setOwnWhy(null)
        showOwn(null)
    }
    const ownWords = () => {
        const why = ownWhy()
        if (why) return t(`fix.own_err_${why}`, { count: MAX_COUNT })
        if (ownNew()) return t('fix.own_unsaved')
        return hasPicture() ? t('fix.own_change_detail') : t('fix.own_detail')
    }
    const lines = () => [
        { kind: 'auto' as const, label: t('fix.automatic'), detail: t('fix.automatic_detail'), run: () => setMatch(AUTO) },
        {
            kind: 'pick' as const,
            label: t('fix.picked'),
            detail: match().kind === 'pick' && pickedLabel() ? t('fix.picked_now', { title: pickedLabel()! }) : t('fix.picked_detail'),
            run: choose,
        },
        { kind: 'none' as const, label: t('fix.none'), detail: t('fix.none_detail'), run: () => setMatch({ kind: 'none' }) },
    ]
    // Up and Down walk the three choices as a remote expects; Left and Right stay with the text field.
    const walk = (e: KeyboardEvent) => {
        if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return
        const rows = [...dialog.querySelectorAll<HTMLElement>('.fix-choice')]
        const at = rows.indexOf(document.activeElement as HTMLElement)
        if (at < 0) return
        const next = rows[at + (e.key === 'ArrowDown' ? 1 : -1)]
        if (!next) return
        e.preventDefault()
        next.focus()
    }

    // The close event comes a task after Escape shuts the dialog: by then Enter on the button may have opened it
    // again (the browser gave the focus back at once), and that late event must not shut the new sheet.
    return (
        <dialog
            class="confirm rename-sheet fix-sheet"
            ref={dialog}
            aria-labelledby="fix-title"
            onClose={() => !dialog.open && target() && close()}
            onClick={(e) => e.target === dialog && value() === first && close()}
            onKeyDown={walk}
        >
            <Show when={view()}>
                <form onSubmit={save}>
                    <h2 id="fix-title">{t('fix.title')}</h2>
                    <h3 class="fix-heading">{t('fix.name')}</h3>
                    <label class="list-name">
                        <span>{t('fix.name_hint')}</span>
                        <input
                            ref={field}
                            type="text"
                            dir="auto"
                            autocomplete="off"
                            enterkeyhint="done"
                            spellcheck={false}
                            value={value()}
                            onInput={(e) => {
                                const text = typed(e.currentTarget.value)
                                if (text !== e.currentTarget.value) e.currentTarget.value = text
                                setValue(text)
                            }}
                        />
                    </label>
                    <Show when={lost()}>
                        <p class="rename-lost error small" role="alert">
                            {t('grid.rename_copies_failed')}{' '}
                            <button class="link" type="button" onClick={find}>{t('common.try_again')}</button>
                        </p>
                    </Show>
                    <div class="fix-name-foot">
                        <Show when={renamedTitle(view()!.item)}>
                            <button class="link rename-reset" type="button" onClick={() => setValue(fileTitle())}>{t('fix.file_name')}</button>
                        </Show>
                        <Show when={captionChoice(caption(), value())}>
                            {(title) => (
                                <button class="link fix-caption" type="button" title={t('fix.caption_detail', { title: title() })} onClick={() => setValue(title())}>
                                    {t('fix.caption')}
                                </button>
                            )}
                        </Show>
                        <p class="rename-count muted small" aria-live="polite">{`${countOf(value())} / ${RENAME_MAX}`}</p>
                    </div>

                    <h3 class="fix-heading" id="fix-match">{t('fix.match')}</h3>
                    <div class="fix-choices" role="radiogroup" aria-labelledby="fix-match">
                        <For each={lines()}>
                            {(line) => (
                                <button
                                    class="fix-choice"
                                    type="button"
                                    role="radio"
                                    aria-checked={match().kind === line.kind}
                                    data-kind={line.kind}
                                    onClick={() => line.run()}
                                >
                                    <span class="fix-mark" aria-hidden="true" />
                                    <span class="fix-text">
                                        <strong>{line.label}</strong>
                                        <small class="muted">{line.detail}</small>
                                    </span>
                                </button>
                            )}
                        </For>
                    </div>

                    <h3 class="fix-heading" id="fix-own">{t('fix.own_section')}</h3>
                    <div class="fix-own" role="group" aria-labelledby="fix-own">
                        <Show when={hasPicture() && ownShown()}>
                            <img class="fix-own-preview" src={ownShown()!} alt={t('fix.own_picture')} width="72" height="108" />
                        </Show>
                        <div class="fix-own-text">
                            <p class="muted small" role="status" aria-live="polite" data-own-note>
                                {ownWords()}
                            </p>
                            <input
                                ref={picker}
                                class="fix-own-input"
                                type="file"
                                accept="image/jpeg,image/png,image/webp"
                                hidden
                                aria-label={t('fix.own')}
                                onChange={(e) => {
                                    const file = e.currentTarget.files?.[0]
                                    // The same file again must fire again.
                                    e.currentTarget.value = ''
                                    void chooseFile(file)
                                }}
                            />
                            <div class="fix-own-buttons">
                                <button class="link" type="button" data-own="choose" disabled={ownBusy()} onClick={() => picker?.click()}>
                                    {hasPicture() ? t('fix.own_change') : t('fix.own')}
                                </button>
                                <Show when={hasPicture()}>
                                    <button class="link" type="button" data-own="remove" onClick={removeOwn}>{t('fix.own_remove')}</button>
                                </Show>
                            </div>
                        </div>
                    </div>

                    <Show when={canReportTitle()}>
                        <h3 class="fix-heading">{t('fix.report')}</h3>
                        <label class="choice-others fix-report">
                            <input type="checkbox" checked={report()} disabled={!reportable()} onChange={(e) => setReport(e.currentTarget.checked)} />
                            <span>{t('fix.report_tick')}</span>
                        </label>
                        <p class="muted small">
                            {reportable() ? `${t('titles.file_name')}: ${view()!.item.fileName ?? ''}\n${t('titles.title_chosen')}: ${cleanTitle(value()) ?? ''}\n${t('fix.report_tick_detail')}` : t('fix.report_name_first')}
                        </p>
                    </Show>

                    <div class="confirm-buttons rename-buttons">
                        <button class="link" type="button" onClick={close}>{t('common.cancel')}</button>
                        <button class="primary" type="submit" disabled={!plan() || (!changes(plan()!) && !ownChanged() && !(report() && reportable()))}>{t('fix.save')}</button>
                    </div>
                </form>
            </Show>
        </dialog>
    )
}
