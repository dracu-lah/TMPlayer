import { createSignal, Show } from 'solid-js'
import { ArrowLeft01Icon, ArrowRight01Icon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { Icon } from '../ui/Icon'
import { scrollBehavior } from '../ui/motion'

/** A Home row's sideways strip and the mouse's two arrows over it: give the strip `ref` and `edges`, and place `Arrows`. */
export function useStripArrows() {
    let strip: HTMLUListElement | undefined
    const [atStart, setAtStart] = createSignal(true)
    const [atEnd, setAtEnd] = createSignal(false)
    const edges = () => {
        if (!strip) return
        setAtStart(strip.scrollLeft <= 1)
        setAtEnd(strip.scrollLeft + strip.clientWidth >= strip.scrollWidth - 1)
    }
    const scroll = (dir: 1 | -1) => strip?.scrollBy({ left: dir * strip.clientWidth * 0.9, behavior: scrollBehavior() })
    return {
        ref: (el: HTMLUListElement) => (strip = el),
        edges,
        // A strip with nothing to scroll has no arrows.
        Arrows: (props: { when: boolean }) => (
            <Show when={props.when && !(atStart() && atEnd())}>
                <div class="row-arrows">
                    <button class="round-button small" type="button" disabled={atStart()} aria-label={t('home.row_scroll_back')} title={t('home.row_scroll_back')} onClick={() => scroll(-1)}>
                        <Icon icon={ArrowLeft01Icon} size={20} />
                    </button>
                    <button class="round-button small" type="button" disabled={atEnd()} aria-label={t('home.row_scroll_on')} title={t('home.row_scroll_on')} onClick={() => scroll(1)}>
                        <Icon icon={ArrowRight01Icon} size={20} />
                    </button>
                </div>
            </Show>
        ),
    }
}
