import { Show } from 'solid-js'
import { t } from '../i18n'
import { form } from '../form'
import { blurredNow, reveal } from './sensitive'
import type { Marked } from './sensitiveRules'

/**
 * The mark over an 18+ video's blurred picture: "18+" and how to show it ("Tap to show", "Press OK to
 * show" on a TV). On a card it is plain text, since the card's own press or Enter shows it (VideoList
 * cardLink); `button` makes it the control, for the video's page. Nothing where the picture is shown.
 */
export function SensitiveVeil(props: { item: Marked; button?: boolean }) {
    const hint = () => (form() === 'tv' ? t('settings.sensitive_press_ok') : t('settings.sensitive_tap'))
    const words = () => (
        <>
            <span class="sensitive-label">{t('settings.sensitive_label')}</span>
            <span class="sensitive-hint">{hint()}</span>
        </>
    )
    return (
        <Show when={blurredNow(props.item)}>
            <Show when={props.button} fallback={<span class="sensitive-veil">{words()}</span>}>
                <button type="button" class="sensitive-veil" onClick={() => reveal(props.item)}>{words()}</button>
            </Show>
        </Show>
    )
}
