import { effectsOf, reducing } from '../../ui/effects'
import { chooseFast, fastChoice, fastMode } from '../../ui/fastState'
import { SparklesIcon } from '@hugeicons/core-free-icons'
import { addedIds, addedMode, settings, setSetting, type Theme } from '../../store'
import { rowDomId } from '../SettingsFind'
import { t } from '../../i18n'
import { clearLayout, layout, savedLayout, setLayout, tabletClass, type Layout } from '../../form'
import { Choices, ToggleRow } from '../../ui/SettingsParts'

const THEMES: Theme[] = ['system', 'dark', 'light', 'black']
const LAYOUTS: Layout[] = ['desktop', 'tv']

/** The build's own notices: the TV build's (under /tv/) also name core-js. */
export const LICENCES = `${import.meta.env.BASE_URL}licenses.txt`

/** What the chosen chats row says: how many, or, for an answer from before choosing was required, every chat. */
export const chosenDetail = () => (addedMode() === 'all' ? t('picker.row_detail_all') : t('picker.row_detail', { count: addedMode() === 'picked' ? (addedIds()?.size ?? 0) : 0 }))

/** The theme's choices, labelled by the heading `theme-label`. */
export function ThemeChoices() {
    return (
        <Choices
            label="theme-label"
            name="theme"
            options={THEMES.map((v) => ({ value: v, label: t(`theme.${v}`) }))}
            value={settings().theme}
            onPick={(v) => setSetting('theme', v)}
        />
    )
}

/** The layout's choices, labelled by the heading `layout-label`, and the line that says what Desktop is. A tablet also has Automatic: the window decides again. */
export function LayoutChoices() {
    const options = () => {
        const base = LAYOUTS.map((v) => ({ value: v as Layout | 'auto', label: t(`settings.layout_${v}`) }))
        return tabletClass() ? [{ value: 'auto' as Layout | 'auto', label: t('interface.layout_auto') }, ...base] : base
    }
    // Automatic is picked while the choice is not stored.
    const value = (): Layout | 'auto' => (tabletClass() && savedLayout() === null ? 'auto' : layout())
    return (
        <>
            <Choices label="layout-label" name="layout" options={options()} value={value()} onPick={(v) => (v === 'auto' ? clearLayout() : setLayout(v))} />
            <p class="muted small">{t('settings.layout_detail_desktop')}</p>
        </>
    )
}

type Word = 'auto' | 'on' | 'off'
const words = (): { value: Word; label: string }[] => [
    { value: 'auto', label: t('interface.layout_auto') },
    { value: 'on', label: t('common.on') },
    { value: 'off', label: t('common.off') },
]

/** The line under Fast mode: what it does, or, on Automatic, what it is doing now and why. */
function fastDetail() {
    if (fastChoice() !== 'automatic') return t('settings.fast_mode_detail')
    const now = fastMode()
    if (!now.on) return t('settings.fast_mode_off_now')
    return now.reason === 'slow-frames' ? t('settings.fast_mode_on_slow') : t('settings.fast_mode_on_device')
}

/** Fast mode's three choices, labelled by the heading `fast-label`, and its line. */
export function FastChoices() {
    return (
        <>
            <Choices
                label="fast-label"
                name="fast"
                options={[
                    { value: 'automatic', label: t('interface.layout_auto') },
                    { value: 'on', label: t('common.on') },
                    { value: 'off', label: t('common.off') },
                ]}
                value={fastChoice()}
                onPick={chooseFast}
            />
            <p class="muted small">{fastDetail()}</p>
        </>
    )
}

/**
 * "Reduce animations" (one switch; the system's animations off wins, and the line says so)
 * and High contrast (Automatic follows the system's prefers-contrast, On and Off win over it).
 */
export function LookChoices() {
    const systemStill = () => typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches
    const level = () => effectsOf(settings())
    const detail = () =>
        systemStill() ? t('settings.effects_system') : level() === 'full' ? t('settings.effects_full_detail') : level() === 'subtle' ? t('settings.effects_subtle_detail') : t('settings.effects_off_detail')
    return (
        <>
            <div class="set-block" id={rowDomId('fast_mode')}>
                <h3 class="set-block-title" id="fast-label">{t('settings.fast_mode')}</h3>
                <FastChoices />
            </div>
            <ToggleRow id="effects" icon={SparklesIcon} title={t('settings.effects')} subtitle={detail()} on={level() !== 'full'} onChange={(on) => setSetting('effects', reducing(on))} />
            <div class="set-block" id={rowDomId('high_contrast')}>
                <h3 class="set-block-title" id="contrast-label">{t('settings.high_contrast')}</h3>
                <p class="muted small">{t('settings.high_contrast_detail')}</p>
                <Choices label="contrast-label" name="contrast" options={words()} value={settings().contrast} onPick={(v) => setSetting('contrast', v)} />
            </div>
        </>
    )
}
