import { StarIcon } from '@hugeicons/core-free-icons'
import { formatNumber, t } from '../i18n'
import { Icon } from './Icon'

/** One rating everywhere (RT-1): a star and the figure out of ten, no site's name or mark; the screen reader hears both. */
export function Rating(props: { value: number; site: string; class: string; size?: number }) {
    return (
        <span class={`rating ${props.class}`} role="img" aria-label={t('metadata.score_out_of_ten', { site: props.site, score: props.value })}>
            <Icon icon={StarIcon} size={props.size ?? 14} />
            {formatNumber(props.value, { minimumFractionDigits: 1, maximumFractionDigits: 1 })}
        </span>
    )
}
