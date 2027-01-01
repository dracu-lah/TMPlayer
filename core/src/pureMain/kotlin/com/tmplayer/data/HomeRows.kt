package com.tmplayer.data

/**
 * One row on Home: what the viewer was part way through, the newest videos in a starred chat, or
 * the newest videos across the starred chats together.
 *
 * A chat row and the Recent row can be on screen before their videos are: [loaded] false is a row
 * still asking Telegram, which draws as a placeholder strip so the rows under it do not jump when
 * it fills.
 */
sealed interface HomeRow {
    /** Stable while the row loads and refills, so a lazy list can key on it. */
    val key: String

    /** What a row's "See all" has to say: how many videos there are and whether that is all of them. */
    val total: Int get() = 0

    /** True when the count is only what has been fetched so far, so "12+" rather than "12". */
    val totalAtLeast: Boolean get() = false

    /** Whether the row leaves anything out, which is the only time it offers "See all". */
    val hasMore: Boolean get() = false

    /**
     * @param more the records past the row's [HomeRows.LIMIT], newest first, for the See all
     *   tile's picture and count.
     */
    data class Continue(
        val records: List<ResumeRecord>,
        val more: List<ResumeRecord> = emptyList(),
        /**
         * Offline mode's "On this phone" row ([OfflineHomeRows]): the same cards, only the ones that
         * play without a line, under that heading.
         */
        val onPhone: Boolean = false,
    ) : HomeRow {
        override val key: String get() = if (onPhone) "on-phone" else "continue"
        override val total: Int get() = records.size + more.size
        override val hasMore: Boolean get() = more.isNotEmpty()
    }

    /**
     * @param more the chat's fetched videos that the row does not show, newest first.
     * @param complete false when Telegram has more of this chat than was fetched for the row.
     * @param fetched how many of the chat's videos were fetched, within the size limits.
     */
    data class Chat(
        val chatId: Long,
        val title: String,
        val entries: List<ShelfEntry>,
        val loaded: Boolean,
        val more: List<MediaItem> = emptyList(),
        val complete: Boolean = true,
        val fetched: Int = 0,
    ) : HomeRow {
        override val key: String get() = "chat-$chatId"
        override val total: Int get() = fetched
        override val totalAtLeast: Boolean get() = !complete
        override val hasMore: Boolean get() = loaded && (more.isNotEmpty() || !complete)
    }

    /**
     * The videos the viewer put aside for later, newest first.
     *
     * @param more the records past the row's [HomeRows.LIMIT], for the See all count.
     */
    data class WatchLater(
        val records: List<WatchLaterRecord>,
        val more: List<WatchLaterRecord> = emptyList(),
    ) : HomeRow {
        override val key: String get() = "watch-later"
        override val total: Int get() = records.size + more.size
        override val hasMore: Boolean get() = more.isNotEmpty()
    }

    /**
     * One of the viewer's named lists ([NamedLists], HX43) that they put on Home: its first cards in
     * the order added, a show as one card ([ListPages.cards]).
     *
     * @param records the cards' tiles, at most [HomeRows.LIMIT].
     * @param count the lines the list holds, for the See all tile.
     */
    data class Listed(
        val listId: String,
        val name: String,
        val records: List<WatchLaterRecord>,
        val count: Int = records.size,
    ) : HomeRow {
        override val key: String get() = NamedListRules.homeKey(listId)
        override val total: Int get() = count
        override val hasMore: Boolean get() = count > records.size
    }

    /**
     * Episodes of the shows the viewer is watching that arrived since they last watched them (see
     * [com.tmplayer.data.NewEpisodes]). Only ever built with something in it, so it has no loading
     * state: a row that may well stay empty should not hold a placeholder strip open on Home.
     */
    data class NewEpisodes(val episodes: List<NewEpisode>) : HomeRow {
        override val key: String get() = "new-episodes"
    }

    /**
     * Videos of the added chats that nobody has started, newest first, one per show. Switched on
     * by the viewer ([HomeOrder.OPTIONAL]) and only built with something in it.
     */
    data class Unwatched(val entries: List<ShelfEntry>) : HomeRow {
        override val key: String get() = HomeOrder.UNWATCHED
        override val total: Int get() = entries.size
    }

    /**
     * The viewer's own channels ([HomeRows.myChannels]) as tiles that open the chat.
     *
     * @param name the viewer's own name for the row, or null for the app's.
     */
    data class MyChannels(val channels: List<ChatSummary>, val name: String? = null) : HomeRow {
        override val key: String get() = HomeOrder.MY_CHANNELS
        override val total: Int get() = channels.size
    }

    /**
     * The viewer's Telegram folders as tiles that open Chats on that folder, the ones the Chats
     * page shows as chips, in Telegram's order.
     */
    data class Folders(val folders: List<ChatFolderSummary>) : HomeRow {
        override val key: String get() = HomeOrder.FOLDERS
        override val total: Int get() = folders.size
    }

    /**
     * The newest videos of one folder the viewer added to Home ([HomeLayout.folders]), as
     * [FolderFeed] listed them. It tells the whole truth about the folder, so it leaves out nothing
     * another row shows, and nothing is left out elsewhere for it.
     *
     * @param title the viewer's own name for the row, else Telegram's [folderName].
     * @param chatIds the members Home may show, which See all reads on through.
     */
    data class FolderVideos(
        val folderId: Int,
        val title: String,
        val folderName: String,
        val entries: List<ShelfEntry>,
        val loaded: Boolean,
        val chatIds: List<Long> = emptyList(),
        val more: List<MediaItem> = emptyList(),
        val complete: Boolean = true,
        val fetched: Int = 0,
    ) : HomeRow {
        override val key: String get() = HomeOrder.folderKey(folderId)
        override val total: Int get() = fetched
        override val totalAtLeast: Boolean get() = !complete
        override val hasMore: Boolean get() = loaded && chatIds.isNotEmpty() && (more.isNotEmpty() || !complete)
    }

    /**
     * "New releases in your chats" ([Releases.cards]): titles out in the past 12 months, the one
     * that reached the chats last first. Never holds an 18+ video.
     *
     * @param chatIds the chats it was read from, the ones Recently added reads.
     */
    data class Releases(val entries: List<ShelfEntry>, val chatIds: List<Long> = emptyList()) : HomeRow {
        override val key: String get() = HomeOrder.RELEASES
        override val total: Int get() = entries.size

        /** Its See all is Recently added's page with New releases on, which reads through [chatIds]. */
        override val hasMore: Boolean get() = chatIds.isNotEmpty() && entries.isNotEmpty()
    }

    /**
     * Home's chats' newest videos in one line, newest first, whichever chat they came from.
     *
     * @param starredOnly true when every chat it draws from is starred, which is what its heading
     *   says; false once Home fills itself from the chats with videos ([HomeRows.homeChats]).
     */
    data class Recent(
        val entries: List<ShelfEntry>,
        val loaded: Boolean,
        val starredOnly: Boolean = true,
        /** The chats it draws from, which its See all page reads on through ([HomeRows.seeAll]). */
        val chatIds: List<Long> = emptyList(),
        /**
         * False when Settings turned the row off but kept the carousel, which is drawn from it:
         * the row is there for the carousel's pages and is not drawn as a row ([HomeLayout]).
         */
        val asRow: Boolean = true,
        /**
         * Recently added reads the added chats ([AddedChats]) and none is added, or none of them is
         * left in the chat list: a line in the row's place says so and leads to Add chats.
         */
        val noneChosen: Boolean = false,
        /**
         * What the drawn row holds instead of [entries] while New releases stands on Home: the
         * newest without that row's cards. Null is [entries]. The carousel, See all and everything
         * else read [entries].
         */
        val beside: List<ShelfEntry>? = null,
        /**
         * New releases' cards while that row stands on Home: the carousel takes them first
         * ([HomeFeatured.candidates]). Empty with the row off, and then nothing is as it was not.
         */
        val lead: List<ShelfEntry> = emptyList(),
    ) : HomeRow {
        override val key: String get() = "recent"

        /** The cards of the drawn row. */
        val drawn: List<ShelfEntry> get() = beside ?: entries

        /** Its See all page reads on through [chatIds], past the row's [HomeRows.LIMIT]. */
        override val hasMore: Boolean get() = loaded && chatIds.isNotEmpty() && entries.isNotEmpty()
    }
}

/**
 * Whether the row is an answer rather than a placeholder: a loaded row, or Recently added's "no
 * chosen chats" line. Home is settled on such a row ([HomeRows.answered] says the rest).
 */
fun HomeRow.hasContent(): Boolean = when (this) {
    is HomeRow.Recent -> loaded || noneChosen
    is HomeRow.Chat -> loaded
    is HomeRow.FolderVideos -> loaded
    else -> true
}

/**
 * Builds Home's rows from what is on this device and what Telegram has answered so far.
 *
 * Pure, so the rules live in one place for the phone, the television and the desktop:
 * - Continue watching first, then "Recently added in starred chats", so what just arrived in a
 *   favourite is near the top, then Watch later, then New episodes when there are any, then one
 *   row per starred chat in the chat list's own order.
 * - Recently added draws from Home's chats: the starred ones, and where Home fills itself
 *   ([homeChats], the app's default since 2026-10-21) the chats the search across chats found the
 *   most videos in, which leaves out family groups and news that only ever post a clip. Starred
 *   chats alone need two at least: with one, it would repeat that chat's own row.
 * - Filling itself, Home is the carousel, Continue watching, Recently added and a row for each
 *   starred chat, and nothing else (user, 2026-10-23, after the Movies and Shows rows of
 *   2026-10-21 sorted videos wrongly): no Watch later or New episodes, which stay in their own
 *   pages, and no row for a chat Home picked for itself, which only feeds Recently added.
 * - New releases, where switched on, stands above Recently added from [RELEASES_MIN] cards, and
 *   Recently added's drawn row leaves its cards out ([HomeRow.Recent.beside]).
 * - Every row holds at most [LIMIT] tiles. A show folded into one tile counts once.
 * - Continue watching holds one record per film or episode: copies of it (a 1080p and a 720p)
 *   fold into the one watched last ([foldCopies]).
 * - A video appears once among Continue, Watch later and the chat rows: something part way
 *   through is in Continue and nowhere else, something saved for later is in Watch later. Recently added is the starred chats' videos again, merged into one
 *   timeline, so it leaves out only what is in Continue.
 * - The viewer's order ([HomeLayout.order], [HomeOrder]) moves the finished rows: a row it does
 *   not name keeps its default place, a name no row has is ignored.
 * - A row that has loaded and found nothing is left out rather than drawn as an empty strip.
 * - New episodes are not taken out of the chat rows: a starred chat's show tile stands for the
 *   whole show, and losing its newest episodes there would make it look further behind.
 */
object HomeRows {

    /** Tiles per row. Ten fill a television's width twice over and keep each row cheap to compose. */
    const val LIMIT = 10

    /**
     * Chosen chats Recently added waits on before it says it found nothing: the ones Home reads
     * at once (HomeViewModel's EAGER_CHATS). The rest count through the search across chats.
     */
    const val CHOSEN_WAIT = 8

    /**
     * Tiles one chat may put in the Recently added row. Not capped (owner, 2026-12-08): the row is the
     * newest [LIMIT] across the chosen chats, so it matches what each chat shows (it was 3 per chat
     * in HX66, which read as old videos between new ones when a chat posted a season at once).
     * See all is not capped either.
     */
    const val RECENT_PER_CHAT = LIMIT

    /** Cards it takes for the New releases row to appear. */
    const val RELEASES_MIN = 4

    /** Once shown it stays down to this many, so it does not come and go. */
    const val RELEASES_KEEP = 2

    /** Starred chats it takes for Recently added: one alone already has a row of its own. */
    const val RECENT_MIN_STARRED = 2

    /**
     * The chat list with Home's own chats it does not hold yet ([own]: the chats Home had last time,
     * already through the gate) after it, for Home to pick from. A list on its way (the cold start's
     * first 60 chats, TDLib's first page on a slow TV) left the chosen chats further down out, so
     * Home dropped their rows, wrote the smaller Home to the disk and drew placeholders for them on
     * the next start (Mi TV, 2026-12-07). The picking rules still decide which of them stay.
     */
    fun withOwn(list: List<ChatSummary>, own: List<ChatSummary>): List<ChatSummary> {
        if (own.isEmpty()) return list
        val have = HashSet<Long>(list.size * 2)
        list.forEach { have += it.id }
        val missing = own.filter { it.id !in have }
        return if (missing.isEmpty()) list else list + missing
    }

    /** The starred chats that get a row, in the chat list's order, which is Telegram's recency. */
    fun favouriteChats(chats: List<ChatSummary>, favourites: Set<Long>): List<ChatSummary> =
        if (favourites.isEmpty()) emptyList() else chats.filter { it.id in favourites }

    /** Chats Home picks for itself, besides the starred ones: a screen's worth of rows. */
    const val AUTO_CHATS = 6

    /** Pinned chats Home always reads, in the chat list's order: the first few, as a list shows them. */
    const val PINNED_CHATS = 5

    /**
     * The chats Home draws from: the starred ones first, in the chat list's order, each with a
     * row of its own, then up to [limit] more that the search across every chat ([recent]) found
     * videos in, the most videos first, then the newest. So Home is full on the first open with
     * nothing starred (user, 2026-10-21); starring a chat only puts it first. Saved Messages,
     * where most people keep their videos, always follows the starred ones, whether or not it had
     * an upload among the newest across the account (user, 2026-10-22: a show kept there was
     * missing from Home). The chats pinned in the list come next, the first [PINNED_CHATS] of
     * them: a pinned channel is one somebody keeps their shows in, however long ago it last
     * posted (user, 2026-10-22: Loki and other shows in a pinned channel were missing). An
     * archived chat is never picked, nor one missing from [chats] (the kids lock's, or one this
     * account left). Before [recent] arrives only the starred, Saved Messages and pinned chats
     * are known.
     */
    fun homeChats(
        chats: List<ChatSummary>,
        favourites: Set<Long>,
        recent: List<MediaItem>?,
        limit: Int = AUTO_CHATS,
    ): List<ChatSummary> {
        val starred = favouriteChats(chats, favourites)
        val saved = chats.firstOrNull { it.kind == ChatKind.Saved && !it.isArchived && it.id !in favourites }
        val pinned = chats.filter { it.isPinned && !it.isArchived && it.id !in favourites && it.id != saved?.id }.take(PINNED_CHATS)
        val fixed = starred + listOfNotNull(saved) + pinned
        if (recent.isNullOrEmpty() || limit <= 0) return fixed
        val taken = fixed.mapTo(HashSet()) { it.id }
        val listed = chats.filterNot { it.isArchived || it.id in taken }.associateBy { it.id }
        val picked = recent
            .filter { it.chatId in listed }
            .groupBy { it.chatId }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<Long, List<MediaItem>>> { it.value.size }
                    .thenByDescending { entry -> entry.value.maxOf { it.date } }
                    .thenBy { it.key },
            )
            .take(limit)
            .mapNotNull { listed[it.key] }
        return fixed + picked
    }

    /** Channels My channels holds at most: a row nobody scrolls past, and an editor that stays light. */
    const val CHANNELS_MAX = 100

    /** Folder video rows Home draws at most; more stay added and are listed in Edit Home. */
    const val FOLDER_ROWS_MAX = 12

    /** One added folder's videos as read so far ([FolderFeed]). */
    class FolderRead(val videos: List<MediaItem>, val loaded: Boolean, val complete: Boolean = false)

    /**
     * A row for each folder in [layout]'s added ones that Telegram still lists and that is switched
     * on, in the order added. [chats] are the members Home may show, by folder id (the same gate as
     * every other row, applied by the caller): a folder with none of them has no row. Videos of any
     * other chat are dropped here again, whatever [reads] holds. A read that found nothing is left
     * out; one still on its way holds its place.
     */
    fun folderRows(
        layout: HomeLayout,
        folders: List<ChatFolderSummary>,
        chats: Map<Int, List<Long>>,
        reads: Map<Int, FolderRead>,
        hidden: HideWatched = HideWatched.NONE,
    ): List<HomeRow.FolderVideos> {
        val byId = folders.associateBy { it.id }
        return layout.folders.asSequence().distinct()
            .mapNotNull { byId[it] }
            .filter { HomeOrder.folderKey(it.id) !in layout.off }
            .mapNotNull { folder ->
                val members = chats[folder.id].orEmpty()
                if (members.isEmpty()) return@mapNotNull null
                val name = folder.title
                val title = layout.rowNames[HomeOrder.folderKey(folder.id)] ?: name
                val read = reads[folder.id]
                val ids = members.toHashSet()
                val videos = read?.videos.orEmpty().filter { it.chatId in ids }
                val watched = if (layout.hideWatched) hidden else HideWatched.NONE
                val entries = row(videos, HashSet(), hidden = watched)
                when {
                    entries.isNotEmpty() -> {
                        val all = videos.distinctBy { it.id }
                        HomeRow.FolderVideos(
                            folder.id, title, name, entries, loaded = true, chatIds = members,
                            more = beyond(all, entries), complete = read?.complete == true, fetched = all.size,
                        )
                    }
                    read?.loaded == true -> null
                    else -> HomeRow.FolderVideos(folder.id, title, name, emptyList(), loaded = false, chatIds = members)
                }
            }
            .take(FOLDER_ROWS_MAX)
            .toList()
    }

    /** The folders it takes for a Folders row: with one, its chip on Chats says it already. */
    const val FOLDERS_MIN = 2

    /**
     * The channels My channels can show: the channels among [chats], and the [starred] groups,
     * that were added ([added], null while every chat is), not archived and let through the kids lock ([allowed]). An 18+ channel is
     * left out unless [showSensitive] and no kids lock is on. The ones this
     * account created come first, then the one with the newest video known ([newest], by chat id) first, then the chat list's order. Read from what is
     * loaded: nothing is asked of Telegram.
     */
    fun myChannels(
        chats: List<ChatSummary>,
        added: Set<Long>?,
        allowed: Set<Long>?,
        newest: Map<Long, Int> = emptyMap(),
        showSensitive: Boolean = false,
        starred: Set<Long> = emptySet(),
    ): List<ChatSummary> = chats.asSequence()
        .filter { (it.kind == ChatKind.Channel || (it.kind == ChatKind.Group && it.id in starred)) && !it.isArchived }
        .filter { it.sensitiveKnown && (!it.isSensitive || (showSensitive && allowed == null)) }
        .filter { AddedChats.shows(added, it.id) && KidsLock.allows(allowed, it.id) }
        .distinctBy { it.id }
        .toList()
        .sortedWith(compareByDescending<ChatSummary> { it.isOwned }.thenByDescending { newest[it.id] ?: 0 })
        .take(CHANNELS_MAX)

    /** [listed] in the order [first] drawn, a channel not in it at the end: news never moves a tile. */
    fun steadyChannels(listed: List<ChatSummary>, first: List<Long>): List<ChatSummary> {
        val place = first.withIndex().associate { it.value to it.index }
        return listed.sortedBy { place[it.id] ?: place.size }
    }

    /** [channels] as [layout] wants them: in the viewer's order, without the ones left out. */
    fun chosenChannels(channels: List<ChatSummary>, layout: HomeLayout): List<ChatSummary> {
        val byKey = channels.associateBy { HomeOrder.chatKey(it.id) }
        return HomeOrder.arrange(byKey.keys.toList(), layout.channelOrder)
            .filterNot { it in layout.channelsOff }
            .mapNotNull { byKey[it] }
    }

    /**
     * @param favourites the starred chats, already in display order (see [favouriteChats]).
     * @param loaded each starred chat's newest videos, by chat id; a chat missing here is still loading.
     * @param recent the newest videos across every chat, or null while that search is running. Only
     *   the starred chats' are kept, together with what [loaded] already has of them.
     * @param partial the starred chats whose fetch stopped short of their oldest video.
     * @param watchLater the Watch later list, newest first.
     * @param fresh the new episodes of the shows in progress, as [NewEpisodes.collect] lists them.
     * @param recentMinStarred the starred chats it takes for Recently added: [RECENT_MIN_STARRED],
     *   or one on a phone, where the row is the featured carousel ([HomeFeatured]) rather than a
     *   repeat of the one chat's own row.
     * @param starred which of [favourites] the viewer starred, when [favourites] is [homeChats]'
     *   answer; null when they all are. Only says what Recently added's heading may claim.
     * @param autoFill true where Home fills itself ([homeChats]): with nothing starred and the
     *   search across chats still running, Recently added holds its place as loading rather than
     *   Home opening on the first-run card, and only the [starred] chats get a row of their own.
     * @param chatsPending the chat list has not come in yet while [recent] (kept from the last
     *   run) already has videos: Home's chats cannot be picked, so Recently added holds its place
     *   as loading. Without it a cold start drew Continue watching alone and the carousel landed
     *   over it seconds later, pushing it down (Mi TV, caches cleared, 2026-10-23).
     */
    fun build(
        continueWatching: List<ResumeRecord>,
        favourites: List<ChatSummary>,
        loaded: Map<Long, List<MediaItem>>,
        recent: List<MediaItem>?,
        partial: Set<Long> = emptySet(),
        watchLater: List<WatchLaterRecord> = emptyList(),
        fresh: List<NewEpisode> = emptyList(),
        recentMinStarred: Int = RECENT_MIN_STARRED,
        starred: Set<Long>? = null,
        autoFill: Boolean = false,
        chatsPending: Boolean = false,
        layout: HomeLayout = HomeLayout(),
        recentFrom: List<Long>? = null,
        noneChosen: Boolean = false,
        lists: List<VisibleList> = emptyList(),
        hidden: HideWatched = HideWatched.NONE,
        /** The next episode of each show whose last record went on finishing ([UpNext.cards]): cards of Continue watching at 0. */
        upNext: List<ResumeRecord> = emptyList(),
        /** [myChannels]' answer; empty is no row. */
        channels: List<ChatSummary> = emptyList(),
        /** The folders the Chats page shows as chips; the row stands from [FOLDERS_MIN]. */
        folders: List<ChatFolderSummary> = emptyList(),
        /** [folderRows]' answer: the folders added to Home, under the Folders row. */
        folderVideos: List<HomeRow.FolderVideos> = emptyList(),
        /** Videos nobody has started, one per show ([HomeRow.Unwatched]); read only while the row is on. */
        unwatched: List<MediaItem> = emptyList(),
        /** [Releases.cards]' answer for the chats Recently added reads; drawn only while the row is on. */
        releases: List<ShelfEntry> = emptyList(),
        /** The row is on screen already, so it stays down to [RELEASES_KEEP] cards. */
        releasesShown: Boolean = false,
    ): List<HomeRow> {
        val rows = buildDefault(
            if (upNext.isEmpty()) continueWatching else continueWatching + upNext, favourites, loaded, recent, partial, watchLater, fresh, recentMinStarred,
            starred, autoFill, chatsPending, layout, recentFrom, noneChosen, hidden, unwatched, releases, releasesShown,
        ).toMutableList()
        val mine = chosenChannels(channels, layout)
        if (mine.isNotEmpty()) {
            // After Recently added, or where it would be: under Continue watching, else first.
            val after = maxOf(
                rows.indexOfFirst { it is HomeRow.Recent },
                rows.indexOfFirst { it is HomeRow.Releases },
                rows.indexOfFirst { it is HomeRow.Continue },
            )
            rows.add(after + 1, HomeRow.MyChannels(mine, layout.channelsName))
        }
        val own = folders.distinctBy { it.id }
        if (own.size >= FOLDERS_MIN) {
            // Under My channels, or where that would be.
            val after = maxOf(
                rows.indexOfFirst { it is HomeRow.MyChannels },
                rows.indexOfFirst { it is HomeRow.Recent },
                rows.indexOfFirst { it is HomeRow.Releases },
                rows.indexOfFirst { it is HomeRow.Continue },
            )
            rows.add(after + 1, HomeRow.Folders(own))
        }
        if (folderVideos.isNotEmpty()) {
            val after = maxOf(
                rows.indexOfFirst { it is HomeRow.Folders },
                rows.indexOfFirst { it is HomeRow.MyChannels },
                rows.indexOfFirst { it is HomeRow.Recent },
                rows.indexOfFirst { it is HomeRow.Releases },
                rows.indexOfFirst { it is HomeRow.Continue },
            )
            rows.addAll(after + 1, folderVideos)
        }
        rows.addAll(listRows(lists, if (layout.hideWatched) hidden else HideWatched.NONE))
        // Carousel, Continue watching, New releases and Recently added have switches the build reads above.
        val shown = rows.filter { it is HomeRow.Recent || it is HomeRow.Continue || it is HomeRow.Releases || it.key !in layout.off }
        return HomeOrder.sort(shown, layout.order)
    }

    /**
     * Whether an empty Home is the real answer ("nothing to show from your chosen chats") rather
     * than a Home still waiting on Telegram. Only real answers count: the empty stand-ins a stall
     * puts in for rows still out are not answers (Mi TV, 2026-12-06: the empty card flashed for 4 to
     * 5 s before the rows of a slow cold start came in).
     *
     * @param autoPick Home picks its own chats: the search across chats settles it ([recentAnswered]).
     * @param home the ids of Home's chats, in Home's order; the first [CHOSEN_WAIT] are read at once.
     * @param answered the chats whose fetch has come back (with videos, none, or failed for good).
     * @param chatsKnown the chats Home reads are known: the chat list is in, Home's own chats were
     *   learned, or there is nothing to learn (no chat chosen or starred).
     */
    fun answered(
        autoPick: Boolean,
        recentAnswered: Boolean,
        home: List<Long>,
        answered: Set<Long>,
        chatsKnown: Boolean,
    ): Boolean = if (autoPick) {
        recentAnswered
    } else {
        chatsKnown && home.asSequence().take(CHOSEN_WAIT).all { it in answered }
    }

    /**
     * Home's rows while Telegram may be stalled: [build] with the stall's empty stand-ins for the
     * rows still out (true), so what is there shows, unless that leaves Home empty before it has
     * [answered]: then the placeholders stay ([build] false), never an empty Home.
     */
    inline fun buildStalled(stalled: Boolean, answered: Boolean, build: (standIns: Boolean) -> List<HomeRow>): List<HomeRow> {
        val shown = build(stalled)
        return if (shown.isEmpty() && stalled && !answered) build(false) else shown
    }

    /** Lines read for a list's Home row: its first cards are among them however its shows fold. */
    private const val LIST_PREFIX = LIMIT * 20

    /**
     * A row for each named list the viewer put on Home, after the chats by default, in the order
     * the lists were made. Each holds the list's first [LIMIT] cards, read from its first lines only
     * ([LIST_PREFIX]), so a list of 5,000 costs Home no more than one of fifty. An empty list (or one
     * the kids lock leaves empty) has no row.
     *
     * [hidden] leaves off what was watched, and the row with nothing left goes: the list's own page
     * still holds it. A show card goes once every line of it is watched; a show saved whole stays,
     * since its line does not say which episodes there are.
     */
    fun listRows(lists: List<VisibleList>, hidden: HideWatched = HideWatched.NONE): List<HomeRow> = lists.mapNotNull { list ->
        if (!list.info.home || list.records.isEmpty()) return@mapNotNull null
        val cards = ListPages.cards(list.records.take(LIST_PREFIX))
            .filterNot { card -> hidden != HideWatched.NONE && card.records.all { !it.isShow && hidden.hides(it.toMediaItem()) } }
        if (cards.isEmpty()) return@mapNotNull null
        HomeRow.Listed(list.info.id, list.info.name, cards.take(LIMIT).map { it.tile }, count = list.records.size)
    }

    /**
     * The rows in Home's own order. Built in this order whatever the viewer's order is, since each
     * row leaves out what an earlier one showed ([seen]); [build] only moves the finished rows.
     */
    private fun buildDefault(
        continueWatching: List<ResumeRecord>,
        favourites: List<ChatSummary>,
        loaded: Map<Long, List<MediaItem>>,
        recent: List<MediaItem>?,
        partial: Set<Long>,
        watchLater: List<WatchLaterRecord>,
        fresh: List<NewEpisode>,
        recentMinStarred: Int,
        starred: Set<Long>?,
        autoFill: Boolean,
        chatsPending: Boolean,
        layout: HomeLayout,
        recentFrom: List<Long>?,
        noneChosen: Boolean,
        hidden: HideWatched,
        unwatched: List<MediaItem>,
        releases: List<ShelfEntry>,
        releasesShown: Boolean,
    ): List<HomeRow> = buildList<HomeRow> {
        val seen = HashSet<String>()
        val watched = if (layout.hideWatched) hidden else HideWatched.NONE
        // Continue watching off: nothing is in progress as far as Home goes, so a film part way
        // through still shows in its chat's row rather than vanishing from Home altogether.
        val continueWatching = if (layout.continueWatching) continueWatching else emptyList()

        val distinct = continueWatching.distinctBy { keyOf(it.chatId, it.messageId) }
        // One card per show (HX109): the episode watched last stands for the show, in whichever chat.
        val everyResume = foldSeries(foldCopies(distinct))
        val resume = everyResume.take(LIMIT)
        resume.forEach { seen += keyOf(it.chatId, it.messageId) }
        // A copy folded under the one watched last is in Continue too, through that one.
        val shownCopies = resume.mapNotNullTo(HashSet()) { record -> copyKeyOf(record) }
        // And by the film's name and year, for a copy whose file name does not tie it to them.
        resume.mapNotNullTo(shownCopies) { record -> if (record.fileName != null) SameTitle.filmKey(record.toMediaItem()) else null }
        distinct.forEach { record ->
            val copy = copyKeyOf(record)
            if ((copy != null && copy in shownCopies) || foldKeyOf(record)?.let { it in shownCopies } == true) seen += keyOf(record.chatId, record.messageId)
        }
        if (resume.isNotEmpty()) add(HomeRow.Continue(resume, everyResume.drop(LIMIT)))
        val inContinue = HashSet(seen)

        val homeChats = favourites.distinctBy { it.id }
        // The chats Recently added draws from: Home's chats, or the added ones (in Home's order).
        val homeOrder = if (recentFrom == null) homeChats.map { it.id } else recentFrom.distinct()
        val homeIds = homeOrder.toHashSet()
        // Where Home fills itself, its chats are not all known until the chat list and the search
        // across chats are in: before that only the starred ones are picked, and "in starred
        // chats" would read true for a few seconds and then flip to the plain heading once the
        // busiest chats join (TV, 2026-10-27). The plain heading is held until the chats are known.
        val homeKnown = !chatsPending && !(autoFill && recent == null)
        val starredOnly = homeKnown && (starred == null || homeIds.all { it in starred })
        val asRow = layout.recentlyAdded
        val wanted = layout.needsRecent

        // The index gated these when it was asked; a lock or a chat taken out since is asked again here.
        val fresh12 = if (!layout.isOn(HomeOrder.RELEASES) || noneChosen) {
            emptyList()
        } else {
            releases.filter { entry ->
                filesOf(entry).all { it.chatId in homeIds && !it.sensitive } &&
                    !(entry is ShelfEntry.File && keyOf(entry.item.chatId, entry.item.messageId) in inContinue)
            }.take(Releases.LIMIT)
        }
        val above = if (fresh12.size >= if (releasesShown) RELEASES_KEEP else RELEASES_MIN) fresh12 else emptyList()
        if (above.isNotEmpty()) add(HomeRow.Releases(above, homeOrder))
        if (wanted && noneChosen) {
            add(HomeRow.Recent(emptyList(), loaded = true, starredOnly = false, asRow = asRow, noneChosen = true))
        } else if (wanted && recentFrom != null && homeIds.isEmpty()) {
            // Chosen chats, none of them in the chat list yet: it is still on its way.
            add(HomeRow.Recent(emptyList(), loaded = false, starredOnly = false, asRow = asRow))
        } else if (wanted && (homeIds.size >= recentMinStarred.coerceAtLeast(1) || (recentFrom == null && autoFill && (recent == null || chatsPending)))) {
            val starredIds = homeIds
            // Added chats: the row is read chat by chat ([loaded]) and the search across chats only
            // adds to it, so the chats' videos are drawn without waiting for the search. A cached
            // Home on a slow TV stick drew a loading row over seven chats' videos until Telegram
            // answered at 25 s (Mi TV, 2026-12-07): an empty search is not written to the disk.
            val searched = recent ?: if (recentFrom != null) emptyList() else null
            if (searched == null) {
                add(HomeRow.Recent(emptyList(), loaded = false, starredOnly = starredOnly, chatIds = homeOrder, asRow = asRow))
            } else {
                // The search across chats reaches a starred chat further back than its own row's
                // fetch, and a starred chat's fetch fills in whatever the search did not reach.
                val whole = searched.filter { it.chatId in starredIds } + starredIds.flatMap { loaded[it].orEmpty() }
                // A chat not read to its end ([partial]) may hold videos newer than another chat's old
                // ones, so nothing older than what was read of it is listed: a season folding to one
                // tile left room that another chat's old films filled (issue 44). [FeedMerge]'s rule.
                val line = starredIds.filter { it in partial }.mapNotNull { readBackTo(loaded[it].orEmpty()) }.maxOrNull()
                // A copy, so the rows below still show these videos in their own chats.
                fun recentRow(items: List<MediaItem>, without: List<ShelfEntry> = emptyList()) =
                    row(items, HashSet(inContinue), shownCopies, inContinue, perChat = RECENT_PER_CHAT, hidden = watched, without = without)
                // All of it where the line leaves nothing to show (Hide watched over a season): never no row.
                fun recentOf(without: List<ShelfEntry> = emptyList()) =
                    (if (line == null) emptyList() else recentRow(whole.filter { it.date >= line }, without)).ifEmpty { recentRow(whole, without) }
                val entries = recentOf()
                if (entries.isNotEmpty()) {
                    // Nothing left beside New releases: the row draws them all rather than standing blank.
                    val beside = if (above.isEmpty() || !asRow) null else recentOf(above).takeIf { it.isNotEmpty() && it != entries }
                    add(HomeRow.Recent(entries, loaded = true, starredOnly = starredOnly, chatIds = homeOrder, asRow = asRow, beside = beside, lead = above))
                } else if (recent == null || chatsPending || (if (recentFrom == null) starredIds.any { it !in loaded } else homeOrder.take(CHOSEN_WAIT).any { it !in loaded })) {
                    // Nothing yet, but the search or a starred chat's own videos are still on their
                    // way: the row stays as loading, so the carousel holds its place rather than
                    // vanishing and coming back once they land (seen on a cold start on the TV stick).
                    add(HomeRow.Recent(emptyList(), loaded = false, starredOnly = starredOnly, chatIds = homeOrder, asRow = asRow))
                }
            }
        }

        if (layout.isOn(HomeOrder.UNWATCHED)) {
            // Never an 18+ video, nor one Continue watching already stands for.
            val fresh = unwatched.asSequence()
                .filterNot { it.sensitive || keyOf(it.chatId, it.messageId) in inContinue }
                .distinctBy { it.id }
                .take(LIMIT)
                .map { ShelfEntry.File(it) }
                .toList()
            if (fresh.isNotEmpty()) add(HomeRow.Unwatched(fresh))
        }

        // Started since it was saved: Continue already has it, with its place.
        // A show stays whatever of it was begun: its page carries on from the episode up next.
        val everyLater = watchLater.distinctBy { it.id }.filterNot { !it.isShow && it.key in inContinue }
        val later = everyLater.take(LIMIT)
        later.forEach { if (!it.isShow) seen += it.key }
        if (later.isNotEmpty() && (!autoFill || layout.isOn(HomeOrder.WATCH_LATER))) add(HomeRow.WatchLater(later, everyLater.drop(LIMIT)))
        val newEpisodes = fresh.filterNot { keyOf(it.item.chatId, it.item.messageId) in seen }.take(LIMIT)
        if (newEpisodes.isNotEmpty() && (!autoFill || layout.isOn(HomeOrder.NEW_EPISODES))) add(HomeRow.NewEpisodes(newEpisodes))

        // A row for each starred chat, under Recently added, in the chat list's order (user,
        // 2026-10-23: carousel, Continue watching, Recently added, then the favourites). The chats
        // Home picked for itself feed Recently added and the carousel only.
        // Off in Settings: no starred chat has a row, and none is read for one.
        if (layout.starredRows) homeChats.filter { starred == null || it.id in starred }.forEach { chat ->
            val items = loaded[chat.id]
            if (items == null) {
                add(HomeRow.Chat(chat.id, chat.title, emptyList(), loaded = false))
                return@forEach
            }
            val entries = row(items, seen, shownCopies, inContinue, hidden = watched)
            if (entries.isNotEmpty()) {
                val all = items.distinctBy { it.id }
                add(
                    HomeRow.Chat(
                        chat.id,
                        chat.title,
                        entries,
                        loaded = true,
                        more = beyond(all, entries),
                        complete = chat.id !in partial,
                        fetched = all.size,
                    ),
                )
            }
        }
    }

    /**
     * What a row's "See all" page lists once [items] have been read of its chats (Home's own and
     * the pages read on past them, see [FeedMerge]): the row's own tiles first, as Home drew
     * them, each show with every episode read since, then everything else, newest first. A page that grows only at its foot, so nothing on screen moves when a page
     * lands. Null for a row that reads no chats (Continue watching, Watch later, New episodes).
     */
    fun seeAll(row: HomeRow, items: List<MediaItem>): List<ShelfEntry>? {
        val entries = when (row) {
            is HomeRow.Chat -> row.entries
            is HomeRow.Recent -> row.entries
            is HomeRow.FolderVideos -> row.entries
            else -> return null
        }
        val own = entries.flatMap { entry ->
            when (entry) {
                is ShelfEntry.File -> listOf(entry.item)
                is ShelfEntry.Show -> entry.series.episodes.flatMap { it.copies }
            }
        }
        val pool = (own + items).distinctBy { it.id }.sortedWith(FeedMerge.newestFirst)
        val arranged = SeriesShelf.arrange(pool)
        val byKey = arranged.associateBy { it.key }
        val first = entries.map { byKey[it.key] ?: it }
        val firstKeys = first.mapTo(HashSet()) { it.key }
        // Copies of one film across chats, or at another size, folded as the row folds them
        // ([arranged]): without this the pages read on past the row listed every copy as a tile
        // of its own. A copy folds into the tile already standing, so nothing on screen moves.
        return SameTitle.dedupe(first + arranged.filterNot { it.key in firstKeys })
    }

    /**
     * Newest first, without anything an earlier row already showed, folded into shows, cut to
     * [LIMIT]. Whatever ends up in the row is added to [seen], every episode of a folded show
     * included (every copy of each), so a later row cannot show one of them again on its own.
     * Nor can another copy of a film or episode in Continue ([continuing], as [copyKeyOf] keys
     * them): the 1080p of a film started in 720p is the same film, part way through.
     *
     * An episode in Continue ([inProgress]) still counts towards its show, though: left out, the
     * show's tile said "11 episodes" for a show of 12. It is only never a tile of its own.
     */
    private fun row(
        items: List<MediaItem>,
        seen: MutableSet<String>,
        continuing: Set<String> = emptySet(),
        inProgress: Set<String> = emptySet(),
        perChat: Int = Int.MAX_VALUE,
        hidden: HideWatched = HideWatched.NONE,
        /** Cards another row shows, never a tile here, whichever copy of them was read. */
        without: List<ShelfEntry> = emptyList(),
    ): List<ShelfEntry> {
        // Asked of whole tiles, not of files: a show keeps its watched episodes while one is left.
        var all = arranged(items, seen, continuing, inProgress).filterNot { hidden.hides(it) }
        if (without.isNotEmpty()) all = notIn(all, without)
        val entries = if (perChat >= LIMIT) all.take(LIMIT) else spread(all, perChat)
        markSeen(entries, seen)
        return entries
    }

    /** [entries] without the titles in [above]: the same file, the same show, or another copy of the same title. */
    private fun notIn(entries: List<ShelfEntry>, above: List<ShelfEntry>): List<ShelfEntry> {
        val keys = above.mapTo(HashSet()) { it.key }
        val ids = above.flatMapTo(HashSet()) { entry -> filesOf(entry).map { it.id } }
        val rest = entries.filter { entry -> entry.key !in keys && filesOf(entry).none { it.id in ids } }
        val kept = SameTitle.dedupe(above + rest).mapTo(HashSet()) { it.key }
        return rest.filter { it.key in kept }
    }

    /** Every file behind one card: a video with its copies and parts, a show's episodes and season files. */
    internal fun filesOf(entry: ShelfEntry): List<MediaItem> = when (entry) {
        is ShelfEntry.File -> listOf(entry.item) + entry.item.versions + entry.item.parts
        is ShelfEntry.Show -> entry.series.episodes.flatMap { listOf(it.item) + it.copies + it.alsoIn } + entry.series.packs.map { it.item }
    }

    /**
     * The date of the oldest video read of a chat, or null when nothing is held of it. A cut video's
     * pieces count only where there is nothing else: older ones are searched for past the read.
     */
    private fun readBackTo(items: List<MediaItem>): Int? =
        (items.filter { it.splitPiece == null }.ifEmpty { items }).minOfOrNull { it.date }

    /**
     * [LIMIT] tiles of [entries] (newest first) with at most [perChat] from one chat, then, only
     * when that leaves the row short, one more per chat at a time. Still newest first.
     * Linear in [entries]; the chat of a show is the chat of its newest upload.
     */
    private fun spread(entries: List<ShelfEntry>, perChat: Int): List<ShelfEntry> {
        if (entries.size <= perChat.coerceAtLeast(1)) return entries.take(LIMIT)
        val chats = LongArray(entries.size) { i ->
            when (val e = entries[i]) {
                is ShelfEntry.File -> e.item.chatId
                is ShelfEntry.Show -> e.series.cover.chatId
            }
        }
        val taken = HashMap<Long, Int>()
        val chosen = BooleanArray(entries.size)
        var count = 0
        // Each round lets every chat have one more tile than the round before, so a short row is
        // topped up evenly across the chats that have more, not from the newest chat alone.
        var cap = perChat.coerceAtLeast(1)
        while (count < LIMIT && cap <= LIMIT) {
            for (i in entries.indices) {
                if (count >= LIMIT) break
                if (chosen[i]) continue
                val n = taken[chats[i]] ?: 0
                if (n < cap) {
                    taken[chats[i]] = n + 1
                    chosen[i] = true
                    count++
                }
            }
            cap++
        }
        return entries.filterIndexed { i, _ -> chosen[i] }
    }

    private fun markSeen(entries: List<ShelfEntry>, seen: MutableSet<String>) {
        entries.forEach { entry ->
            when (entry) {
                is ShelfEntry.File -> {
                    seen += entry.item.progressKey
                    entry.item.versions.forEach { seen += it.progressKey }
                }
                is ShelfEntry.Show -> entry.series.episodes.forEach { episode -> episode.copies.forEach { seen += it.progressKey } }
            }
        }
    }

    /** [row]'s tiles before the cut to [LIMIT], with nothing added to [seen]. */
    private fun arranged(
        items: List<MediaItem>,
        seen: Set<String>,
        continuing: Set<String> = emptySet(),
        inProgress: Set<String> = emptySet(),
    ): List<ShelfEntry> {
        fun copyOfContinuing(item: MediaItem): Boolean =
            continuing.isNotEmpty() && (
                VideoCopies.keyOf(item)?.let { it in continuing } == true ||
                    SameTitle.filmKey(item)?.let { it in continuing } == true
                )
        fun episode(item: MediaItem): Boolean = SeriesShelf.episodeOf(item).episode != null
        // One pass, each item's keys read once: Home runs this for every row on every build.
        val fresh = ArrayList<MediaItem>(items.size)
        val ids = HashSet<String>()
        for (item in items) {
            val key = item.progressKey
            val copy = copyOfContinuing(item)
            val partOfAShow = episode(item) && (key in inProgress || copy)
            if (!partOfAShow && (key in seen || copy)) continue
            if (ids.add(item.id)) fresh += item
        }
        fresh.sortWith(NEWEST_FIRST)
        // One tile per title in a row: copies the shelf did not fold, across chats or by their
        // online match, are folded here, the best copy leading ([SameTitle]).
        return SameTitle.dedupe(SeriesShelf.arrange(fresh))
            .filterNot { entry ->
                entry is ShelfEntry.File && entry.item.let { it.progressKey in inProgress || copyOfContinuing(it) }
            }
    }

    /** Newest first, the later message first on the same second; compared without boxing either. */
    private val NEWEST_FIRST = Comparator<MediaItem> { a, b ->
        when {
            a.date != b.date -> b.date.compareTo(a.date)
            else -> b.messageId.compareTo(a.messageId)
        }
    }

    /** A chat's videos that none of the row's tiles stands for, newest first: what See all adds. */
    private fun beyond(items: List<MediaItem>, entries: List<ShelfEntry>): List<MediaItem> {
        val shown = HashSet<String>()
        entries.forEach { entry ->
            when (entry) {
                is ShelfEntry.File -> shown += entry.item.id
                is ShelfEntry.Show -> entry.series.episodes.flatMap { it.copies }.forEach { shown += it.id }
            }
        }
        return items
            .filterNot { it.id in shown }
            .sortedWith(NEWEST_FIRST)
    }

    /**
     * [records] with the copies of one film or one episode in a chat (a 1080p and a 720p of it,
     * see [SeriesShelf.sameVideoKey]) folded into one: the copy watched last, with its own place
     * and quality, where the newest of them stood. Everything else is left as it is, in its order.
     * What Continue watching lists, on Home and in History alike.
     */
    fun foldCopies(records: List<ResumeRecord>): List<ResumeRecord> {
        // Each key read once: it comes from the viewer's corrections and the grouping, which can
        // change between two reads (they load a moment after start), and a second read that
        // named another key made `latest.getValue(key)` throw (Sentry TMPLAYER-ANDROID-50, "Key
        // episode:... is missing in the map", and the other two getValue crashes of issue 29).
        val keys = foldKeys(records)
        val latest = HashMap<String, ResumeRecord>()
        records.forEachIndexed { index, record ->
            val key = keys[index] ?: return@forEachIndexed
            val held = latest[key]
            if (held == null || record.updatedAt > held.updatedAt) latest[key] = record
        }
        val placed = HashSet<String>()
        return records.mapIndexedNotNull { index, record ->
            val key = keys[index] ?: return@mapIndexedNotNull record
            if (placed.add(key)) latest[key] ?: record else null
        }
    }

    /**
     * Which show [record] is an episode of, in any chat: the show's name as [SeriesShelf.keyOf]
     * keys it, with the year the file names for it, or null for a film, a lesson or a file that
     * names no show (an old line whose title alone is a caption's "S02E04" is read cautiously: it
     * folds with nothing).
     *
     * The year rule is the shelf's ([SeriesShelf]): a remake keeps its own year, so "Doctor.Who.1963"
     * and "Doctor.Who.2005" are two shows, and "Fargo" (no year) and "Fargo 2014" are never folded
     * either: a year on one side only is no evidence that they are one show, and two cards for one
     * show cost a tap while one card hiding a second show costs the video. Two episodes with no year
     * on either side fold by the title alone, as before (in any chat: nothing else tells them apart).
     */
    fun seriesKeyOf(item: MediaItem): String? = seriesKeyOf(
        ResumeRecord(
            chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title, chatTitle = "",
            sizeBytes = item.sizeBytes, durationSec = item.durationSec, positionMs = 0L, durationMs = 0L, updatedAt = 0L,
            fileName = item.fileName.ifBlank { null },
            caption = item.caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() },
        ),
    )

    fun seriesKeyOf(record: ResumeRecord): String? {
        val parsed = SeriesShelf.episodeOf(record.toMediaItem())
        if (parsed.episode == null || parsed.extra != null) return null
        val title = parsed.title.trim()
        if (title.isNotEmpty() && !BARE_CODE.matches(title)) {
            val name = SeriesShelf.keyOf(title).takeIf { it.isNotBlank() } ?: return null
            return "$name|${parsed.year ?: ""}"
        }
        // A file named only by its code ("Episode 85.mkv"): the show is the chat, plus whatever
        // name the caption or the record's title still carries. Never the translated tile title.
        val named = listOf(record.caption, record.title)
            .map { MediaName.parse(it.orEmpty()).title.trim() }
            .firstOrNull { it.isNotEmpty() && !BARE_CODE.matches(it) }
            ?.let { SeriesShelf.keyOf(it) }.orEmpty()
        // No name left: a record keeps no forum topic, so nothing says these are one show. One card each.
        if (named.isEmpty()) return null
        return "chat:${record.chatId}|$named|${parsed.year ?: ""}"
    }

    /** A title that is only an episode's code ("S01E02", "1x03", "E5"): it names no show. */
    private val BARE_CODE = Regex("""(s\d{1,2}\s*e\d{1,3}|\d{1,2}x\d{1,3}|e\d{1,3}|ep(isode)?\.?\s*\d{1,3})""", RegexOption.IGNORE_CASE)

    /**
     * Continue watching as one card per show (HX109): the episodes of one show, from any chat, fold
     * into the one watched last, with its own place; where that card stood, the newest of them. A
     * film, a lesson or a video that names no show stays a card of its own. Applied after
     * [foldCopies], so the copies of an episode are one before the show is.
     *
     * The folded episodes keep their places: finishing the card brings the next one in progress
     * back, and removing the card ([HistoryEdits]) takes only that episode's place.
     */
    fun foldSeries(records: List<ResumeRecord>): List<ResumeRecord> {
        // One parse per record: the key is read once here, not again in each pass.
        val keys = arrayOfNulls<String>(records.size)
        val latest = HashMap<String, ResumeRecord>()
        records.forEachIndexed { index, record ->
            val key = seriesKeyOf(record) ?: return@forEachIndexed
            keys[index] = key
            val held = latest[key]
            if (held == null || record.updatedAt > held.updatedAt) latest[key] = record
        }
        if (latest.isEmpty()) return records
        val placed = HashSet<String>()
        return buildList(records.size) {
            records.forEachIndexed { index, record ->
                val key = keys[index]
                if (key == null) add(record) else if (placed.add(key)) add(latest.getValue(key))
            }
        }
    }

    /**
     * The Watched list with the copies of one film or episode as one card, as [foldCopies] folds
     * Continue watching: the copy finished last, where it stood. [records] come newest first.
     */
    fun foldWatched(records: List<WatchedRecord>): List<WatchedRecord> {
        val seen = HashSet<String>()
        val keys = watchedKeys(records)
        return records.filterIndexed { index, _ -> keys[index]?.let(seen::add) ?: true }
    }

    /**
     * [record] as the video its folded card stands for: every copy on the Watched list as its
     * [MediaItem.versions], so taking the mark off takes it off all of them.
     */
    fun watchedItem(record: WatchedRecord, records: List<WatchedRecord>): MediaItem {
        val item = record.toMediaItem()
        val all = if (records.any { it.key == record.key }) records else records + record
        val keys = watchedKeys(all)
        val key = keys[all.indexOfFirst { it.key == record.key }] ?: return item
        val copies = all.filterIndexed { index, it -> it.key == record.key || keys[index] == key }.map { it.toMediaItem() }
        return if (copies.size > 1) item.copy(versions = copies) else item
    }

    /** [watchedKeyOf] each record, years one apart and hand joins folded ([TitleMerge]). */
    private fun watchedKeys(records: List<WatchedRecord>): List<String?> =
        merged(records.map { TitleMerge.Claim(it.toMediaItem(), watchedKeyOf(it)) })

    private fun foldKeys(records: List<ResumeRecord>): List<String?> =
        merged(records.map { TitleMerge.Claim(it.toMediaItem(), foldKeyOf(it)) })

    private fun merged(claims: List<TitleMerge.Claim>): List<String?> {
        val merged = TitleMerge.merge(claims, records = true)
        return claims.map { merged.key(it) }
    }

    private fun watchedKeyOf(record: WatchedRecord): String? =
        if (record.fileName != null) VideoCopies.keyOf(VideoCopies.whole(record.toMediaItem())) else VideoCopies.keyOfTitle(record.title)

    /**
     * [record] and every other copy of the same film or episode in [records]: what removing a
     * card [foldCopies] made must remove, or the copy behind it takes its place at once.
     */
    fun copiesOf(record: ResumeRecord, records: List<ResumeRecord>): List<ResumeRecord> {
        val all = listOf(record) + records
        val keys = foldKeys(all)
        val key = keys.firstOrNull() ?: return listOf(record)
        return all.filterIndexed { index, _ -> index == 0 || keys[index] == key }.distinctBy { it.chatId to it.messageId }
    }

    /**
     * Which film or episode [record] is a copy of, in any chat ([VideoCopies.keyOf]), or null for a
     * video that names neither. An old record is read cautiously: its title alone has to name a
     * year or an episode, so a caption's bare "S02E04" never folds a whole show into one card.
     */
    private fun copyKeyOf(record: ResumeRecord): String? = VideoCopies.keyOf(record)

    /**
     * What Continue watching folds by: a film's name and year read with its caption
     * ([SameTitle.filmKey]), so a bare "Khalifa.mkv" captioned "Khalifa (2026)" and a "Khalifa
     * 2026 1080p" posted elsewhere are one card; anything else by [copyKeyOf].
     */
    private fun foldKeyOf(record: ResumeRecord): String? =
        (if (record.fileName != null) SameTitle.filmKey(record.toMediaItem()) else null) ?: copyKeyOf(record)

    /** The same key [SettingsStore.progressKey] writes, so a resume record and a video match. */
    private fun keyOf(chatId: Long, messageId: Long) = ProgressKeys.of(chatId, messageId)

    /**
     * [row] with only the tiles that have a picture of their own ([HomeFeatured.hasArt]), as the
     * desktop's Home draws it: never a tile of nothing but a generated cover, for what Home
     * discovers (Recently added, a chat's row, new episodes). What the viewer chose themselves,
     * Continue watching and Watch later, keeps every card, with the generated cover until its
     * video's own picture arrives: an in-progress video missing from Home was reachable only
     * through History. A record is dropped only when its video is [gone], which the lists forget
     * on their own ([GoneVideos]) a moment later. Null for a loaded row left with nothing to
     * show; a row still loading is returned as it is.
     */
    fun withArt(row: HomeRow, art: Map<String, MediaItem>, gone: (chatId: Long, messageId: Long) -> Boolean = { _, _ -> false }): HomeRow? {
        val kept = when (row) {
            is HomeRow.Continue -> row.copy(records = row.records.filterNot { gone(it.chatId, it.messageId) })
            is HomeRow.WatchLater -> row.copy(records = row.records.filterNot { gone(it.chatId, it.messageId) })
            is HomeRow.Listed -> row.copy(records = row.records.filterNot { !it.isShow && gone(it.chatId, it.messageId) })
            is HomeRow.NewEpisodes -> row.copy(episodes = row.episodes.filter { HomeFeatured.hasArt(it.item) })
            is HomeRow.MyChannels, is HomeRow.Folders -> return row
            is HomeRow.Unwatched -> row.copy(entries = row.entries.filter(HomeFeatured::hasArt))
            is HomeRow.Chat -> if (!row.loaded) return row else row.copy(entries = row.entries.filter(HomeFeatured::hasArt))
            is HomeRow.FolderVideos -> if (!row.loaded) return row else row.copy(entries = row.entries.filter(HomeFeatured::hasArt))
            // The line saying no chosen chat is there stands as it is.
            is HomeRow.Releases -> row.copy(entries = row.entries.filter(HomeFeatured::hasArt))
            is HomeRow.Recent -> if (!row.loaded || row.noneChosen) return row else row.copy(
                entries = row.entries.filter(HomeFeatured::hasArt),
                beside = row.beside?.filter(HomeFeatured::hasArt)?.ifEmpty { null },
            )
        }
        val empty = when (kept) {
            is HomeRow.Continue -> kept.records.isEmpty()
            is HomeRow.WatchLater -> kept.records.isEmpty()
            is HomeRow.Listed -> kept.records.isEmpty()
            is HomeRow.NewEpisodes -> kept.episodes.isEmpty()
            is HomeRow.Chat -> kept.entries.isEmpty()
            is HomeRow.Releases -> kept.entries.isEmpty()
            is HomeRow.Recent -> kept.entries.isEmpty()
            is HomeRow.FolderVideos -> kept.entries.isEmpty()
            is HomeRow.Unwatched -> kept.entries.isEmpty()
            is HomeRow.MyChannels, is HomeRow.Folders -> false
        }
        return if (empty) null else kept
    }
}
