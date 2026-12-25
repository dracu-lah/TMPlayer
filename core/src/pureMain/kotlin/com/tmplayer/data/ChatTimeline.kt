package com.tmplayer.data

import kotlinx.coroutines.CancellationException

/**
 * A group upgraded to a supergroup reads as one list: the new chat to its end, then the old group
 * from its newest. The old group closed at the upgrade, so every post of it is older than every
 * post of the new chat, and nothing has to be mixed by date.
 *
 * The old group's message ids are often higher than the new chat's, and the same number can occur
 * in both, so a list of the two is ordered by chat first and a video is known by its chat and
 * message ([MediaItem.id]). For a list of one chat both rules give what message ids alone gave.
 */
object ChatTimeline {

    /** Supergroup before basic group, then the newest message first. */
    val NEWEST_FIRST: Comparator<MediaItem> =
        compareByDescending<MediaItem> { isSupergroup(it.chatId) }.thenByDescending { it.messageId }

    val ARCHIVES_NEWEST_FIRST: Comparator<ArchiveFile> =
        compareByDescending<ArchiveFile> { isSupergroup(it.chatId) }.thenByDescending { it.messageId }

    private fun isSupergroup(chatId: Long): Boolean = chatId <= -SUPERGROUP_BASE

    /** Whether [chatId] can be a basic group at all, for an id read from the disk. */
    fun isBasicGroup(chatId: Long): Boolean = chatId < 0 && chatId > -SUPERGROUP_BASE

    /** The calls that find the group a supergroup was upgraded from. */
    interface OlderGroupCalls {
        /** The supergroup behind [chatId]; 0 for a channel or any other kind of chat. */
        suspend fun supergroupOf(chatId: Long): Long

        /** The basic group [supergroupId] was upgraded from, as Telegram states it; 0 for none. */
        suspend fun upgradedFrom(supergroupId: Long): Long

        /** Makes the old group's chat known to TDLib; nothing to do when it already is. */
        suspend fun open(basicGroupId: Long)

        /** Whether the kids lock and the added chats let [chatId] show. */
        suspend fun allowed(chatId: Long): Boolean
    }

    /**
     * One page of [chatId]'s list, [page] reading one chat. The old group follows once the new chat
     * has ended: [MediaCursors.older] then names it, and the pages after are its own. A topic never
     * chains. The old group is asked for by Telegram's statement alone, never by name, and only
     * shown when it is allowed itself, whatever the new chat is.
     *
     * A lookup that fails ends the list. One that failed for the line or a flood wait answers
     * [MediaPage.partial] and is asked again by the next page; with nothing new to list it throws
     * instead, so a caller that reads on waits as it does for any page, and never spins.
     */
    suspend fun page(
        chatId: Long,
        cursors: MediaCursors,
        topicId: Int,
        calls: OlderGroupCalls,
        page: suspend (chatId: Long, cursors: MediaCursors) -> MediaPage,
    ): MediaPage {
        suspend fun olderPage(older: Long, from: MediaCursors): MediaPage =
            page(older, from.copy(older = 0)).let { it.copy(cursors = it.cursors.copy(older = older)) }

        if (cursors.older != 0L) {
            if (topicId != 0 || !calls.allowed(cursors.older)) return MediaPage(emptyList(), cursors, endReached = true)
            // Cursors kept from before a restart never went through the lookup that makes the chat.
            calls.open(-cursors.older)
            return olderPage(cursors.older, cursors)
        }
        val newest = page(chatId, cursors)
        if (topicId != 0 || !newest.endReached || newest.partial) return newest
        val older = try {
            olderGroup(chatId, calls)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val line = Failures.isNetwork(error.message) || Failures.floodWaitSeconds(error.message) != null
            if (!line) return newest
            if (newest.items.isEmpty()) throw error
            return newest.copy(endReached = false, partial = true)
        }
        if (older == 0L) return newest
        val switched = newest.copy(cursors = MediaCursors(older = older), endReached = false)
        if (newest.items.isNotEmpty()) return switched
        // Nothing to show of the new chat: the old group's first page comes in the same answer, so
        // a search that only the old group answers is not taken for one that found nothing.
        val next = try {
            olderPage(older, MediaCursors())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return switched
        }
        return next.copy(
            archives = Archives.merge(newest.archives, next.archives),
            hiddenSelfDestructing = newest.hiddenSelfDestructing + next.hiddenSelfDestructing,
        )
    }

    /** The old group's chat id, or 0 when there is none or it may not show. */
    private suspend fun olderGroup(chatId: Long, calls: OlderGroupCalls): Long {
        val supergroup = calls.supergroupOf(chatId)
        if (supergroup == 0L) return 0
        val basic = calls.upgradedFrom(supergroup)
        val older = ChatUpgrades.link(basic, supergroup)?.first ?: return 0
        if (!calls.allowed(older)) return 0
        calls.open(basic)
        return older
    }

    private const val SUPERGROUP_BASE = 1_000_000_000_000L
}
