// One of the detail page's everyday actions.
import { createUniqueId, Show, type JSX } from 'solid-js'
import '../series.css'
import { Icon, type IconData } from '../../ui/Icon'
import '../versions.css'


/** One of the everyday actions: a round outlined button with its name under it; a switch fills when on. A link opens elsewhere. */
export function Round(props: { icon: IconData; label: string; on?: boolean; onClick?: (e: MouseEvent & { currentTarget: HTMLButtonElement }) => void; href?: string; popup?: boolean; disabled?: boolean; why?: string }): JSX.Element {
    const whyId = createUniqueId()
    const inner = () => (
        <>
            <span class="detail-round-disc">
                <Icon icon={props.icon} size={22} />
            </span>
            <span class="detail-round-label">{props.label}</span>
        </>
    )
    return (
        <Show
            when={props.href}
            // With `why` the button looks off and says so, and a press still arrives, to say why.
            fallback={
                <button type="button" class="detail-round" aria-pressed={props.on === undefined ? undefined : props.on} aria-haspopup={props.popup || props.why ? 'dialog' : undefined} aria-disabled={props.why ? 'true' : undefined} aria-label={props.why ? props.label : undefined} aria-describedby={props.why ? whyId : undefined} disabled={props.disabled} onClick={props.onClick}>
                    {inner()}
                    <Show when={props.why}>
                        <span class="detail-round-why" id={whyId} role="tooltip">{props.why}</span>
                    </Show>
                </button>
            }
        >
            <a class="detail-round" href={props.href} target="_blank" rel="noopener noreferrer">
                {inner()}
            </a>
        </Show>
    )
}
