// The UPI window (HX75): the code, the ID and Copy, for the Settings row and the sponsor sheet. A
// phone also follows the real `upi://` link, which GPay, PhonePe or Paytm answers; the window is
// there for when the wrong app opened or none did, and a computer has nothing to answer the link,
// so the window is all it gets. Nothing is checked afterwards and nothing is unlocked. Drawn into
// the body on the first ask, like Confirm.tsx, so any screen can open it and there is only one.
import { linger } from './linger'
import { createEffect, createSignal } from 'solid-js'
import { render } from 'solid-js/web'
import { renderSVG } from 'uqr'
import { t } from '../i18n'

// The same UPI details the apps and the site carry (ui About.kt, site/src/lib/support.ts).
export const UPI_ID = 'nevilnicks4321@okaxis'
export const UPI_LINK = `upi://pay?pa=${UPI_ID}&pn=TMPlayer&cu=INR&tn=${encodeURIComponent('TMPlayer support')}`

const [request, setRequest] = createSignal<{ link: string; closed?: () => void } | null>(null)
let drawn = false

/** Opens the window for `link`; `closed` runs when it is closed (Close, Escape, a press outside). */
export function openUpi(link: string, closed?: () => void) {
    if (!drawn) {
        drawn = true
        render(() => <UpiDialog />, document.body)
    }
    setRequest({ link, closed })
}

function UpiDialog() {
    let dialog!: HTMLDialogElement
    const [copied, setCopied] = createSignal(false)
    const touch = typeof matchMedia === 'function' && matchMedia('(pointer: coarse)').matches
    // The code is redrawn for each link (the sheet's amount changes it).
    const view = linger(request)
    const qr = () => {
        const r = view()
        return r ? renderSVG(r.link, { pixelSize: 6, border: 2, whiteColor: '#fff', blackColor: '#0e0f13' }) : ''
    }
    const sync = () => {
        const r = request()
        if (r && !dialog.open) {
            setCopied(false)
            dialog.showModal()
            // A phone hands the link to its UPI app; a refused or unanswered link leaves the window up.
            if (touch) {
                try {
                    location.href = r.link
                } catch {
                    /* the window shows the code and the ID */
                }
            }
        }
    }
    const copy = async () => {
        // A refused or missing clipboard leaves the ID on screen to copy by hand.
        try {
            await navigator.clipboard.writeText(UPI_ID)
            setCopied(true)
        } catch {
            setCopied(false)
        }
    }
    const done = () => {
        const r = request()
        setRequest(null)
        r?.closed?.()
    }
    // Each ask lands here: the dialog is drawn once and the request changes.
    createEffect(sync)
    return (
        <dialog
            class="confirm upi-dialog"
            ref={dialog}
            aria-labelledby="upi-title"
            onClose={done}
            onClick={(e) => {
                if (e.target === dialog) dialog.close()
            }}
        >
            <h2 id="upi-title">{t('support.pay_upi')}</h2>
            <p class="muted">{t('support.upi_note')}</p>
            <div class="qr">
                <div class="qr-code" role="img" aria-label={t('support.scan_upi')} innerHTML={qr()} />
            </div>
            <p class="muted small">{t('support.scan_upi')}</p>
            <p class="upi-id">
                <code>{UPI_ID}</code>
            </p>
            <div class="confirm-buttons">
                <button class="link" type="button" onClick={copy}>
                    {copied() ? t('support.upi_copied') : t('support.upi_copy')}
                </button>
                <button class="primary" type="button" onClick={() => dialog.close()}>
                    {t('common.close')}
                </button>
            </div>
        </dialog>
    )
}
