import { createMemo, onCleanup, Show, type Resource } from 'solid-js'
import { errorText } from '../tg/rpc'
import { floodError, floodSeconds } from '../tg/flood'
import { t } from '../i18n'
import type { Found } from '../tg/types'

/**
 * What a video search has to say went wrong: its error, or the flood wait that left `found` short.
 * A wait stays said while the same words are asked again, so Try again is not taken away before the answer.
 */
export function useSearchNotice(results: Resource<Found>, words: () => string | undefined, found: () => Found | undefined) {
    const held = createMemo<{ words: string | undefined; error: unknown } | undefined>((before) => {
        if (results.error) return { words: words(), error: results.error }
        if (before && results.loading && before.words === words() && floodSeconds(before.error as { message?: string })) return before
        return undefined
    })
    return () => {
        const wait = found()?.floodWait
        return wait ? floodError(wait) : held()?.error
    }
}

const resultLinks = () => [...document.querySelectorAll<HTMLElement>('.search-top-main, a.card')]

/** The error and Try again. Focus on Try again when it goes moves to the first result that is new, else to the field. */
export function SearchNotice(props: { error: unknown; onRetry: () => unknown; field: () => HTMLElement | undefined }) {
    const Retry = () => {
        let button!: HTMLButtonElement
        let listed = new Set<HTMLElement>()
        onCleanup(() => {
            if (document.activeElement !== button) return
            // Once the screen has been drawn without the button.
            setTimeout(() => {
                if (document.activeElement && document.activeElement !== document.body) return
                const next = resultLinks().find((link) => !listed.has(link)) ?? props.field()
                next?.focus()
            })
        })
        return (
            <button ref={button} class="link" type="button" onFocus={() => (listed = new Set(resultLinks()))} onClick={() => props.onRetry()}>
                {t('common.try_again')}
            </button>
        )
    }
    return (
        <Show when={props.error}>
            <div class="notice error-notice">
                <p class="error" role="alert">{errorText(props.error)}</p>
                <Retry />
            </div>
        </Show>
    )
}
