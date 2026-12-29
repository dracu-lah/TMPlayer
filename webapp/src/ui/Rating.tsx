import { StarIcon } from '@hugeicons/core-free-icons'
import { formatNumber, t } from '../i18n'
import { Icon } from './Icon'

/** A source's name as a small label in its colour (the --score-* block of styles.css). No logo is drawn. */
export function SourceMark(props: { site: string }) {
    return (
        <span class={`source-mark by-${props.site.toLowerCase()}`} aria-hidden="true">
            <span>{props.site}</span>
        </span>
    )
}

/** One rating everywhere (RT-1): a star in the source's colour and the figure out of ten; the screen reader hears both. */
export function Rating(props: { value: number; site: string; class: string; size?: number }) {
    return (
        <span class={`rating by-${props.site.toLowerCase()} ${props.class}`} role="img" aria-label={t('metadata.score_out_of_ten', { site: props.site, score: props.value })}>
            <Icon icon={StarIcon} size={props.size ?? 14} />
            {formatNumber(props.value, { minimumFractionDigits: 1, maximumFractionDigits: 1 })}
        </span>
    )
}
