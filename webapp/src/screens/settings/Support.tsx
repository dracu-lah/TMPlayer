import { Show } from 'solid-js'
import { FavouriteIcon, Coffee01Icon } from '@hugeicons/core-free-icons'
import { t } from '../../i18n'
import { ActionRow, Chevron, LinkRow } from '../../ui/SettingsParts'
import { openUpi, UPI_ID, UPI_LINK } from '../../ui/UpiDialog'
import { openSponsor, paymentsOff, sheetHere } from '../../ui/sponsor'

/**
 * Chipping in (user, 2026-11-01; HX75, 2026-11-02; sponsor flow, 2026-12-07). The first row is the
 * sponsor sheet, the same one Home's card and the other places open: an amount, UPI in India or Buy
 * Me a Coffee elsewhere, and the thanks. It never spends the shared clock and is always here. Buy Me
 * a Coffee takes cards and PayPal, which most people here do not use, so UPI stands beside it with
 * Google Pay's own mark: its row always opens the window with the code, the ID and Copy (ui/UpiDialog).
 * Nothing here is checked afterwards and nothing is unlocked. A PIN protected profile gets no
 * payment screen at all.
 */
export function Support() {
    return (
        <Show when={!paymentsOff()}>
            <div class="set-card">
                <Show when={sheetHere()}>
                    <ActionRow row="sponsor" icon={Coffee01Icon} title={t('support.sheet_title')} subtitle={t('support.sheet_one_time')} chevron onClick={() => openSponsor('Settings')} />
                </Show>
                <LinkRow row="chip_in" href="https://buymeacoffee.com/nevil.dev" icon={FavouriteIcon} title={t('support.buy_coffee')} />
                <button class="set-row" type="button" onClick={() => openUpi(UPI_LINK)}>
                    <span class="set-icon set-icon-plain">
                        <img src="/gpay-mark.png" alt="" width="24" height="24" />
                    </span>
                    <span class="set-text">
                        <span class="set-title">{t('support.pay_upi')}</span>
                        <span class="set-sub">{UPI_ID}</span>
                    </span>
                    <Chevron />
                </button>
                <div class="set-block">
                    <p class="muted small">{t('support.any_amount')}</p>
                </div>
            </div>
        </Show>
    )
}
