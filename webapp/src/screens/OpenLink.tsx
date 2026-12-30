// `/open`: a Telegram link from the address (the installed app's share target, or a link to this page) or from Search.
import { createEffect, createResource, Show } from 'solid-js'
import { A, useNavigate, useSearchParams } from '@solidjs/router'
import { api, errorText } from '../tg/rpc'
import { locked } from '../accounts'
import { me } from '../session'
import { t } from '../i18n'
import { showToast } from '../ui/Toast'
import { sharedWords } from '../ui/linkWords'
import { detailPath } from './VideoList'
import type { LinkTarget } from '../tg/openLink'

export function OpenLink() {
    const [params] = useSearchParams()
    const navigate = useNavigate()
    // Nothing is asked of Telegram for a signed out visitor or a locked profile.
    const [target, { refetch }] = createResource(
        () => (me() && !locked() ? { words: sharedWords(params) } : null),
        ({ words }): Promise<LinkTarget | { kind: 'none' }> => api.openLink(words, true).then((found) => found ?? { kind: 'none' }),
    )
    const found = () => (target.error ? undefined : target())
    createEffect(() => {
        const to = found()
        if (to?.kind === 'video') navigate(detailPath(to), { replace: true, state: { linkStart: to.startSec } })
        else if (to?.kind === 'chat') {
            if (to.note) showToast({ kind: 'info', text: t(to.note) })
            navigate(`/chat/${to.chatId}`, { replace: true })
        }
    })
    const said = () => {
        const to = found()
        if (target.error) return errorText(target.error)
        if (to?.kind === 'none') return t('link.share_not_a_link')
        if (to?.kind === 'failed') return to.why === 'link.nobody' ? t(to.why, { name: to.name }) : t(to.why)
        if (to?.kind === 'outside') return t('link.open_in_telegram_detail')
        return null
    }
    const outside = () => {
        const to = found()
        return to?.kind === 'outside' ? to : null
    }
    return (
        <div class="boot" role="status">
            <Show when={said()} fallback={<p class="muted">{t('link.opening')}</p>}>
                <p>{said()}</p>
                <Show when={outside()}>
                    {(to) => <a class="primary" href={to().url} target="_blank" rel="noopener noreferrer">{t('link.open_in_telegram')}</a>}
                </Show>
                <Show when={target.error}>
                    <button class="primary" type="button" onClick={refetch}>{t('common.try_again')}</button>
                </Show>
                <A class="link" href="/">{t('browse.tab_home')}</A>
            </Show>
        </div>
    )
}
