// Other videos of the chat, as cards.
import { createMemo, For } from 'solid-js'
import { t } from '../../i18n'
import '../series.css'
import { Card, stableCards, tileCard, useProgress, type CardData } from '../VideoList'
import { sameKeys } from '../stableCards'
import '../versions.css'
import type { Tile, WatchInfo } from '../../tg/types'

/** Other videos of the chat, newest first, as cards. */
export function More(props: { info: WatchInfo }) {
    const progress = useProgress()
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile))
    const cards = createMemo(() => toCards(props.info.more))
    const cardKeys = createMemo(() => cards().map((c) => c.key), [] as string[], { equals: sameKeys })
    const cardByKey = createMemo(() => new Map(cards().map((c) => [c.key, c])))
    return (
        <section class="more-from">
            <h2 class="detail-section">{t('web.more_from_chat', { chat: props.info.chatTitle })}</h2>
            <div class="cards more-cards">
                <For each={cardKeys()}>
                    {(key) => {
                        let kept: CardData
                        const card = () => (kept = cardByKey().get(key) ?? kept)
                        return <Card card={card()} progress={progress(card().item)} replace />
                    }}
                </For>
            </div>
        </section>
    )
}
