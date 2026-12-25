import { createSignal, Show } from 'solid-js'
import { setSetting, settings } from '../store'
import { t } from '../i18n'
import { reducing, showEffectsCard } from '../ui/effects'
import { Icon } from '../ui/Icon'
import { SparklesIcon } from '@hugeicons/core-free-icons'

const KEY = 'tmplayer-effects-card'

const stored = () => {
    try {
        return globalThis.localStorage?.getItem(KEY) === '1'
    } catch {
        return false
    }
}

/** Home's card on a weak device: everything is on, and it may run smoother with animations reduced. */
export function EffectsCard() {
    const [closed, setClosed] = createSignal(stored())
    const close = () => {
        setClosed(true)
        try {
            globalThis.localStorage?.setItem(KEY, '1')
        } catch {}
    }
    const shown = () =>
        showEffectsCard({
            chosen: !!settings().effects,
            dismissed: closed(),
            memoryGb: (navigator as Navigator & { deviceMemory?: number }).deviceMemory,
            systemStill: matchMedia('(prefers-reduced-motion: reduce)').matches,
        })
    return (
        <Show when={shown()}>
            <section class="keep-place" aria-labelledby="effects-card-title">
                <Icon icon={SparklesIcon} size={28} class="keep-place-icon" />
                <div class="keep-place-text">
                    <h2 id="effects-card-title">{t('settings.effects_card_title')}</h2>
                    <p>{t('settings.effects_card_body')}</p>
                </div>
                <div class="keep-place-buttons">
                    <button type="button" class="link" onClick={close}>{t('settings.effects_card_no')}</button>
                    <button type="button" class="primary" onClick={() => { setSetting('effects', reducing(true)); close() }}>{t('settings.effects')}</button>
                </div>
            </section>
        </Show>
    )
}
