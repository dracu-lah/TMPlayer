// The empty page, said once for every screen that has one (WE1, 2026-12-08): an icon on a round disc, a
// line that says what is missing, an optional line of why or what to try, and the ways on as buttons.
// Library's lists, Downloads, and the no-match answers of Search, Chats, a chat and Add chats use it,
// so the look, the TV sizes and the keyboard focus are written in one place (styles.css `.empty-state`,
// tv.css). It is plain markup: put it inside a live region (Search's `.search-status`) to have it said.
import { children, For, Show, splitProps, type JSX } from 'solid-js'
import { Icon, type IconData } from './Icon'

export function EmptyState(
    props: {
        icon: IconData
        /** What is missing: one line, in the strong colour. */
        title: string
        /** Why, or what to try: one or two lines under it, in the quiet colour. */
        detail?: string | string[]
        /** The title as a heading (a page whose only content this is), not a plain line. */
        heading?: boolean
        /** The title's own class (Downloads' larger one). */
        titleClass?: string
        /** The ways on: buttons and links (`.button.primary`, `.outline-button`), in one wrapping row. */
        children?: JSX.Element
    } & Omit<JSX.HTMLAttributes<HTMLDivElement>, 'title' | 'children'>,
) {
    const [mine, rest] = splitProps(props, ['icon', 'title', 'detail', 'heading', 'titleClass', 'children', 'class'])
    const actions = children(() => mine.children)
    const lines = () => (mine.detail === undefined ? [] : Array.isArray(mine.detail) ? mine.detail : [mine.detail]).filter(Boolean)
    const titleClass = () => (mine.titleClass ? `empty-title ${mine.titleClass}` : 'empty-title')
    return (
        <div {...rest} class={mine.class ? `empty-state ${mine.class}` : 'empty-state'}>
            <span class="empty-disc" aria-hidden="true">
                <Icon icon={mine.icon} size={28} />
            </span>
            <Show when={mine.heading} fallback={<p class={titleClass()}>{mine.title}</p>}>
                <h2 class={titleClass()}>{mine.title}</h2>
            </Show>
            <For each={lines()}>{(line) => <p class="empty-detail">{line}</p>}</For>
            <Show when={actions()}>
                <div class="empty-actions">{actions()}</div>
            </Show>
        </div>
    )
}
