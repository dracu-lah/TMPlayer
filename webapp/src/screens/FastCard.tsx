import { Show } from 'solid-js'
import { FlashIcon } from '@hugeicons/core-free-icons'
import { form } from '../form'
import { t } from '../i18n'
import { Icon } from '../ui/Icon'
import { chooseFast, closeFastCard, fastCardDue } from '../ui/fastState'

/** Home's one notice that Automatic turned Fast mode on: Keep or Turn off, once. It takes no focus by itself. */
export function FastCard() {
    let section!: HTMLElement
    const answer = (off: boolean) => {
        // The buttons go with the card: on a TV the remote moves on to what stood under it.
        const all = Array.prototype.slice.call(document.querySelectorAll('.page a[href], .page button')) as HTMLElement[]
        const next = all.filter((el) => !section.contains(el) && section.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING)[0]
        if (off) chooseFast('off')
        closeFastCard()
        if (form() === 'tv' && next) next.focus({ preventScroll: true })
    }
    return (
        <Show when={fastCardDue()}>
            <section ref={section} class="keep-place fast-card" aria-labelledby="fast-card-title">
                <Icon icon={FlashIcon} size={28} class="keep-place-icon" />
                <div class="keep-place-text">
                    <h2 id="fast-card-title">{t('settings.fast_mode_card_title')}</h2>
                    <p>{t('settings.fast_mode_card_body')}</p>
                </div>
                <div class="keep-place-buttons">
                    <button type="button" class="link" onClick={() => answer(false)}>{t('grid.meta_notice_keep')}</button>
                    <button type="button" class="link" onClick={() => answer(true)}>{t('grid.meta_notice_turn_off')}</button>
                </div>
            </section>
        </Show>
    )
}
