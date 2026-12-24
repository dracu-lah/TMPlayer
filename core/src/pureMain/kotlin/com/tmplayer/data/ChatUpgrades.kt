package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * A group upgraded to a supergroup gets a new chat id: new posts arrive under it, the old ones stay
 * under the old id. Everything chosen for the old chat is carried to the new one.
 *
 * Only Telegram's own statement that this group became that supergroup makes a link ([link]),
 * never a title. Ids are only ever added, so the old chat keeps what it had (its videos, progress,
 * lists and downloads are still its own messages), and nothing goes from new to old: the kids lock
 * never opens a chat because a newer one is allowed. Each link is followed once
 * (`SettingsStore.followUpgrades`), so a chat the viewer takes out afterwards stays out.
 *
 * A fact about Telegram, not about an account, so one map serves every profile.
 */
object ChatUpgrades {

    private val state = MutableStateFlow<Map<Long, Long>>(emptyMap())

    /** Old chat id to new, for every upgrade Telegram has named since the process started. */
    val seen: StateFlow<Map<Long, Long>> = state.asStateFlow()

    /** TDLib says basic group [basicGroupId] became supergroup [supergroupId]; 0 for "it did not". */
    fun learn(basicGroupId: Long, supergroupId: Long) {
        val link = link(basicGroupId, supergroupId) ?: return
        state.update { it + link }
    }

    /** The two chat ids of an upgrade as TDLib numbers chats, or null for ids that name no chat. */
    fun link(basicGroupId: Long, supergroupId: Long): Pair<Long, Long>? =
        if (basicGroupId in 1 until SUPERGROUP_BASE && supergroupId in 1 until SUPERGROUP_BASE) {
            -basicGroupId to -(SUPERGROUP_BASE + supergroupId)
        } else {
            null
        }

    fun encode(links: Map<Long, Long>): Set<String> = links.mapTo(LinkedHashSet()) { "${it.key}>${it.value}" }

    fun decode(stored: Set<String>): Map<Long, Long> = stored.mapNotNull { line ->
        val old = line.substringBefore('>', "").toLongOrNull()
        val new = line.substringAfter('>', "").toLongOrNull()
        if (old == null || new == null) null else old to new
    }.toMap()

    /** [ids] with the new id of every upgraded chat among them. */
    fun ids(ids: Set<String>, links: Map<Long, Long>): Set<String> =
        ids + links.filterKeys { it.toString() in ids }.values.map { it.toString() }

    /** The added chats with each upgraded one's supergroup behind it, under the same name. */
    fun chats(chats: List<AddedChat>, links: Map<Long, Long>): List<AddedChat> {
        val present = chats.mapTo(HashSet()) { it.id }
        return chats.flatMap { chat ->
            val new = links[chat.id]
            if (new == null || !present.add(new)) listOf(chat) else listOf(chat, chat.copy(id = new))
        }
    }

    /** A stored order or set of Home channel rows ([HomeOrder.chatKey]), the new rows beside the old. */
    fun rowKeys(keys: List<String>, links: Map<Long, Long>): List<String> {
        val renamed = links.entries.associate { HomeOrder.chatKey(it.key) to HomeOrder.chatKey(it.value) }
        return keys.flatMap { key -> listOfNotNull(key, renamed[key]?.takeIf { it !in keys }) }
    }

    private const val SUPERGROUP_BASE = 1_000_000_000_000L
}
