package com.tmplayer.data

/**
 * Where the next page of an all-chats search starts.
 *
 * Telegram searches one kind of message at a time, so videos posted as videos and videos posted as
 * files are two searches, each with its own offset. An empty offset is the start; a search is done
 * when Telegram answers with no next offset.
 */
data class AllChatsCursor(
    val videoOffset: String = "",
    val documentOffset: String = "",
    val videoDone: Boolean = false,
    val documentDone: Boolean = false,
    /**
     * The search inside the added chats (HX27) walks the chats instead of Telegram's offsets:
     * this is how many of them it has read. Both done flags go true together once it runs out of
     * chats, so [done] means the same thing whichever search ran.
     */
    val chatsSearched: Int = 0,
    /**
     * The search of photos beside the two (only with a query): a photo whose caption names the
     * title leads to its album's videos ([AlbumPosts]). It pages with the others, and [photoOpen]
     * while it has more: only the search of every chat pages it, so the others leave that false.
     */
    val photoOffset: String = "",
    val photoDone: Boolean = false,
    val photoOpen: Boolean = false,
    /**
     * The chosen chats read that have more, in the order their next page is read, each with where
     * its searches stand.
     */
    val open: Map<Long, MediaCursors> = emptyMap(),
) {
    val done: Boolean get() = videoDone && documentDone && !photoOpen && open.isEmpty()
}

/** One page of an all-chats search, already screened down to playable videos. */
data class AllChatsPage(
    val items: List<MediaItem>,
    val cursor: AllChatsCursor,
    /** The chats [items] came from, for their names and pictures. */
    val chats: List<ChatBrief> = emptyList(),
    /**
     * Added chats this page could not search (the search inside them reads each on its own): the
     * rest were read, so the page stands, and the screen says some chats were missed.
     */
    val failedChats: Int = 0,
    /** For one chosen chat's page ([ChatRepository.searchAddedChat]): where its next one starts, null at its end. */
    val next: MediaCursors? = null,
)

/**
 * The paging figures and the fallback query of the search across every chat. The rest of it, the
 * cards, their order and the filters, is [GlobalSearch].
 */
object AllChatsSearch {

    /** Videos asked for per page, per kind. */
    const val PAGE_SIZE = 30

    /**
     * Added chats read per page by the search inside them ([ChatRepository.searchAddedChats]).
     * Eight chats is two calls each, which fills a page for an ordinary query while leaving the
     * per-call budget of AGENTS.md room for Home and the chat list beside it.
     */
    const val CHATS_PER_PAGE = 8

    /**
     * What to ask Telegram when the whole query found nothing.
     *
     * Telegram matches the query as one run of characters in the file name, so "harbour notes 2"
     * misses "Harbour.Notes.S02E01". The longest word is the most distinctive, and the pages it
     * returns are then held to the whole query. Null when there is nothing better to try.
     */
    fun fallbackQuery(query: String): String? {
        val words = Fuzzy.serverWords(query)
        if (words.size < 2) return null
        return words.maxByOrNull { it.length }
    }
}
