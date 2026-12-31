import { createResource, createSignal, For, onMount, Show } from 'solid-js'
import { catalogUrl, language, t } from '../../i18n'
import { setSetting, settings } from '../../store/settings'
import { api } from '../../tg/rpc'
import { msoneOn } from '../../msoneFlag'
import { Choices } from '../../ui/SettingsParts'
import { DEFAULT_LOOK, readLook, writeLook, type SubtitleLook } from '../../player/keep'
import { withPosition } from '../../player/look'
import { LookPreview, LookSliders } from '../../ui/LookControls'
import { MsoneRow, SubmakerBlock } from './Playback'
import { rowDomId } from '../SettingsFind'

const SIZES: SubtitleLook['size'][] = ['small', 'medium', 'large', 'extra_large']
const COLOURS: SubtitleLook['colour'][] = ['white', 'yellow', 'cyan', 'green', 'pink']
const EDGES: SubtitleLook['edge'][] = ['outline', 'shadow', 'none']
const BOXES: SubtitleLook['box'][] = [0, 35, 60, 80, 100]
const POSITIONS: SubtitleLook['position'][] = ['bottom', 'raised', 'high']

/**
 * Subtitles and audio (WP-60, the apps' page of that name): how subtitles look, the same choices the
 * player's "Subtitle style and timing" holds and the same stored look, the preferred languages, and the
 * online subtitles the viewer's own addon gives.
 */
export function SubtitlesPage() {
    return (
        <>
            <div class="set-card set-blocks">
                <TrackLanguageRows />
            </div>
            <div class="set-card set-blocks">
                <SubtitleStyle />
            </div>
            <Show when={msoneOn()}>
                <div class="set-card">
                    <MsoneRow />
                </div>
            </Show>
            <h2 class="set-group-title">{t('online.title')}</h2>
            <div class="set-card set-blocks">
                <SubmakerBlock />
            </div>
        </>
    )
}

const MODES = ['file', 'off', 'always', 'foreign'] as const

/** When subtitles show, and the two language lists (core's TrackPreferences; the lists' rules run in the worker). */
function TrackLanguageRows() {
    const [choices] = createResource(language, (tag) => api.trackLanguageChoices(tag, catalogUrl(tag)))
    const name = (code: string) => choices()?.find((c) => c.code === code)?.name ?? code
    const list = (stored: string) => (stored && stored !== 'off' ? stored.split(',') : [])
    const change = async (key: 'audioLanguage' | 'subtitleLanguage', code: string, remove: boolean) => {
        const stored = settings()[key]
        setSetting(key, await api.trackLanguages(stored === 'off' ? '' : stored, code, remove))
    }
    const row = (key: 'audioLanguage' | 'subtitleLanguage', id: string, title: string, auto: () => string, off?: string) => (
        <div class="set-block" id={rowDomId(id)}>
            <h3 class="set-block-title" id={`${id}-label`}>{title}</h3>
            <For each={list(settings()[key])}>
                {(code) => (
                    <button class="outline-button" style={{ 'align-self': 'start' }} type="button" aria-label={`${t('common.remove')}: ${name(code)}`} onClick={() => void change(key, code, true)}>
                        {name(code)} ✕
                    </button>
                )}
            </For>
            <select
                class="size-select"
                aria-labelledby={`${id}-label`}
                onChange={(e) => {
                    const v = e.currentTarget.value
                    e.currentTarget.value = ''
                    if (v === 'auto') setSetting(key, '')
                    else if (v === 'off') setSetting(key, 'off')
                    else if (v) void change(key, v, false)
                }}
            >
                <option value="">{settings()[key] === 'off' ? off : list(settings()[key]).length ? t('settings.language') : auto()}</option>
                <Show when={settings()[key]}>
                    <option value="auto">{auto()}</option>
                </Show>
                <Show when={off && settings()[key] !== 'off'}>
                    <option value="off">{off}</option>
                </Show>
                <For each={choices()?.filter((c) => !list(settings()[key]).includes(c.code))}>{(c) => <option value={c.code}>{c.name}</option>}</For>
            </select>
        </div>
    )
    return (
        <>
            <div class="set-block" id={rowDomId('subtitle_mode')}>
                <h3 class="set-block-title" id="subtitle-mode-label">{t('settings.subtitle_mode')}</h3>
                <Choices label="subtitle-mode-label" name="subtitle-mode" options={MODES.map((m) => ({ value: m as string, label: t(`settings.subtitle_mode_${m}`) }))} value={settings().subtitleMode} onPick={(v) => setSetting('subtitleMode', v)} />
                <p class="muted small">{t(`settings.subtitle_mode_${MODES.find((m) => m === settings().subtitleMode) ?? 'file'}_detail`)}</p>
            </div>
            {row('subtitleLanguage', 'subtitle_language', t('settings.subtitle_language'), () => t('settings.subtitle_language_auto'), t('settings.subtitle_language_off'))}
            {row('audioLanguage', 'audio_language', t('settings.audio_language'), () => t('settings.audio_language_auto'))}
            <div class="set-block">
                <p class="muted small">{t('settings.track_languages_note')}</p>
            </div>
        </>
    )
}

function SubtitleStyle() {
    const [look, setLook] = createSignal<SubtitleLook>(DEFAULT_LOOK)
    onMount(() => void readLook().then(setLook))
    const set = <K extends keyof SubtitleLook>(key: K, value: SubtitleLook[K]) => {
        // A preset is a quick step: it replaces the free figure it stands for (T15).
        const free = key === 'size' ? { sizePercent: undefined } : key === 'position' ? { positionPercent: undefined } : {}
        const next = JSON.parse(JSON.stringify({ ...look(), [key]: value, ...free })) as SubtitleLook
        setLook(next)
        writeLook(next)
    }
    const isDefault = () => JSON.stringify(look()) === JSON.stringify(DEFAULT_LOOK)
    const row = <K extends 'size' | 'colour' | 'edge' | 'box' | 'position'>(key: K, title: string, values: SubtitleLook[K][], text: (v: SubtitleLook[K]) => string) => (
        <div class="set-field">
            <h4 class="set-field-title" id={`look-${key}-label`}>{title}</h4>
            <Choices label={`look-${key}-label`} name={`look-${key}`} options={values.map((v) => ({ value: v, label: text(v) }))} value={look()[key]} onPick={(v) => set(key, v)} />
        </div>
    )
    return (
        <div class="set-block" id={rowDomId('subtitle_style')}>
            <h3 class="set-block-title">{t('settings.subtitle_style')}</h3>
            <LookPreview look={look()} onLook={(l) => (setLook(l), writeLook(l))} />
            {row('size', t('subtitles.size'), SIZES, (v) => t(`subtitles.size_${v}`))}
            {row('colour', t('subtitles.colour'), COLOURS, (v) => t(`subtitles.colour_${v}`))}
            {row('edge', t('subtitles.edge'), EDGES, (v) => t(`subtitles.edge_${v}`))}
            {row('box', t('subtitles.box'), BOXES, (v) => (v === 0 ? t('common.off') : t('subtitles.box_percent', { percent: v })))}
            {row('position', t('subtitles.position'), POSITIONS, (v) => t(`subtitles.position_${v}`))}
            <LookSliders look={look()} onLook={(l) => (setLook(l), writeLook(l))} idPrefix="settings-look" />
            <Show when={!isDefault()}>
                <button class="outline-button" style={{ 'align-self': 'start' }} type="button" onClick={() => (setLook(DEFAULT_LOOK), writeLook(DEFAULT_LOOK))}>{t('subtitles.default_look')}</button>
            </Show>
        </div>
    )
}
