// Downloads on the web (R2): a place on the bar, as it is in the apps, whose page is one card. A
// browser cannot keep a video on the device for later (no folder, no background transfer), so the
// honest page says so and points at the app, which can; where the video page offers Save to device it says
// that too. Nothing here asks Telegram anything.
import { Download04Icon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { EmptyState } from '../ui/EmptyState'
import { canSaveHere } from '../ui/saveRuntime'
import { SponsorQuiet } from './SponsorCards'

/** Where the apps are, as the player's "needs the app" card links them. */
const APP_URL = 'https://tmplayer.org/#download'

export function Downloads() {
    return (
        <>
            <header class="library-head">
                <h1 class="page-title">{t('nav.downloads')}</h1>
            </header>
            <EmptyState icon={Download04Icon} heading titleClass="downloads-card-title" title={t('web.downloads_title')} detail={t(canSaveHere() ? 'web.downloads_body_save' : 'web.downloads_body')} data-downloads-card>
                <a class="button primary" href={APP_URL} target="_blank" rel="noopener">
                    {t('web.app_get')}
                </a>
            </EmptyState>
            <SponsorQuiet />
        </>
    )
}
