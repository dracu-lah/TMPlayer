import { createResource, For, Show } from 'solid-js'
import { FilterHorizontalIcon, Refresh01Icon } from '@hugeicons/core-free-icons'
import { settings, setSizeLimits } from '../../store'
import { api } from '../../tg/rpc'
import { t } from '../../i18n'
import { showToast } from '../../ui/Toast'
import { ActionRow, Choices, RowBody, ToggleRow, TvPanel, TvSwitch } from '../../ui/SettingsParts'
import { rowDomId } from '../SettingsFind'
import { sizeLimits } from '../sizes'

// Video size limits (2026-12): the one-press "Hide small clips" switch and the numbers under it, the smallest and the
// largest video shown, the apps' rows (SizeFilter.MIN_CHOICES, MAX_CHOICES) with the same checks: the smallest stays
// below the largest, and a choice that would not is refused with a plain line and the old value stays. The page has
// them as selects in the card; a television as panels of choices the remote moves between, which never shift.

/**
 * "Hide small clips" as the chat's Sort menu has it (R1), found here too: on is a smallest size of 50 MB or higher (the default),
 * off is Any size. The write is the apps' (SizeFilter.clipSwitchFloor), checked against the largest. Nothing until the worker
 * has given the clip floor, so the switch never writes a guess.
 */
export function hidesSmall(): boolean {
    const limits = sizeLimits()
    return limits ? settings().sizeMin >= limits.clipMin : settings().sizeMin > 0
}
export async function setHideSmall(on: boolean) {
    if (sizeLimits() === undefined) return
    const next = await api.sizeClipSwitch(settings().sizeMin, settings().sizeMax, on)
    if (next.refusal) showToast({ text: next.refusal })
    else setSizeLimits({ sizeMin: next.stored })
}

/** The rows' choices, the value set and the line saying what is left out, read again when either limit changes. */
function useSizeChoices() {
    const [choices] = createResource(
        () => [settings().sizeMin, settings().sizeMax] as const,
        ([min, max]) => api.sizeChoices(min, max),
    )
    return choices
}

async function pick(which: 'min' | 'max', bytes: number): Promise<boolean> {
    const next =
        which === 'min'
            ? await api.sizeCheckMin(bytes, settings().sizeMax)
            : await api.sizeCheckMax(bytes, settings().sizeMin)
    if (next.refusal) {
        showToast({ text: next.refusal })
        return false
    }
    setSizeLimits(which === 'min' ? { sizeMin: next.stored } : { sizeMax: next.stored })
    return true
}

/** Whether both limits are the defaults (50 MB and No limit), which Reset puts back. */
function atDefault(): boolean {
    const limits = sizeLimits()
    return !limits || (settings().sizeMin === limits.clipMin && settings().sizeMax >= limits.ceiling)
}

function reset() {
    setSizeLimits({}, true)
}

/** The page's Video size limits card, with the line under it. */
export function SizeLimits() {
    const choices = useSizeChoices()
    return (
        <>
            <h3 class="set-block-title set-card-title">{t('settings.size_limits')}</h3>
            <div class="set-card">
                <ToggleRow
                    id="hide_small_clips"
                    icon={FilterHorizontalIcon}
                    title={t('settings.hide_small_clips')}
                    subtitle={hidesSmall() ? t('settings.hide_small_clips_on') : t('settings.hide_small_clips_off')}
                    on={hidesSmall()}
                    onChange={(on) => void setHideSmall(on)}
                />
                <Show when={choices()}>
                    {(c) => (
                        <>
                            <SelectRow row="size_min" title={t('settings.smallest')} sub={t('settings.size_smallest_detail')} options={c().mins} value={c().min} onPick={(b) => pick('min', b)} />
                            <SelectRow row="size_max" title={t('settings.largest')} sub={t('settings.size_largest_detail')} options={c().maxs} value={c().max} onPick={(b) => pick('max', b)} />
                        </>
                    )}
                </Show>
                <Show when={!atDefault()}>
                    <ActionRow row="size_reset" icon={Refresh01Icon} bare title={t('settings.size_reset')} onClick={reset} />
                </Show>
            </div>
            <Show when={choices()}>
                <p class="muted small size-note" id="size-limits-line">{choices()!.line}</p>
            </Show>
        </>
    )
}

/** One row with its words and a select at the end; a refused choice puts the select back on the value kept. */
function SelectRow(props: { row: string; title: string; sub: string; options: { bytes: number; label: string }[]; value: number; onPick: (bytes: number) => Promise<boolean> }) {
    const id = `${props.row}-select`
    return (
        <label class="set-row" id={rowDomId(props.row)} for={id}>
            <RowBody icon={FilterHorizontalIcon} bare title={props.title} subtitle={props.sub} />
            <select
                id={id}
                class="size-select"
                value={String(props.value)}
                onChange={async (e) => {
                    const el = e.currentTarget
                    if (!(await props.onPick(Number(el.value)))) el.value = String(props.value)
                }}
            >
                <For each={props.options}>{(o) => <option value={String(o.bytes)} selected={o.bytes === props.value}>{o.label}</option>}</For>
            </select>
        </label>
    )
}

/** The television's panels for the same: the switch, the two choices and Reset, each one panel the remote reaches with Up and Down. */
export function SizeLimitsTv() {
    const choices = useSizeChoices()
    return (
        <>
            <TvSwitch
                id="hide-small-clips"
                row="hide_small_clips"
                title={t('settings.hide_small_clips')}
                on={hidesSmall()}
                onText={t('settings.hide_small_clips_on')}
                offText={t('settings.hide_small_clips_off')}
                onPick={(on) => void setHideSmall(on)}
            />
            <Show when={choices()}>
                {(c) => (
                    <>
                        <TvPanel title={t('settings.smallest')} id="size-min-label" anchor={rowDomId('size_min')}>
                            <p class="muted small">{t('settings.size_smallest_detail')}</p>
                            <Choices
                                label="size-min-label"
                                name="size-min"
                                columns={4}
                                options={c().mins.map((o) => ({ value: o.bytes, label: o.label }))}
                                value={c().min}
                                onPick={(b) => void pick('min', b)}
                            />
                        </TvPanel>
                        <TvPanel title={t('settings.largest')} id="size-max-label" anchor={rowDomId('size_max')}>
                            <p class="muted small">{t('settings.size_largest_detail')}</p>
                            <Choices
                                label="size-max-label"
                                name="size-max"
                                columns={4}
                                options={c().maxs.map((o) => ({ value: o.bytes, label: o.label }))}
                                value={c().max}
                                onPick={(b) => void pick('max', b)}
                            />
                        </TvPanel>
                        <p class="muted small" id="size-limits-line">{c().line}</p>
                    </>
                )}
            </Show>
            <Show when={!atDefault()}>
                <TvPanel title={t('settings.size_reset')} id="size-reset-label" anchor={rowDomId('size_reset')}>
                    <button class="outline-button" style={{ 'align-self': 'start' }} type="button" aria-labelledby="size-reset-label" onClick={reset}>
                        {t('settings.size_reset')}
                    </button>
                </TvPanel>
            </Show>
        </>
    )
}
