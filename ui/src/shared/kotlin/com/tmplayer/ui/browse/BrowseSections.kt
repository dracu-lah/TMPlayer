package com.tmplayer.ui.browse

import androidx.compose.ui.graphics.vector.ImageVector
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.Fuzzy
import com.tmplayer.i18n.L
import com.tmplayer.ui.icons.TmIcons

// The browser's sections and the chat filter behind them, shared by the phone, the television and
// the desktop.

/**
 * The sidebar's built-in sections, in the order they appear.
 *
 * Six fixed entries in all, with Downloads: Home, History and Favourites for the viewer's own
 * watching, then Chats and Saved Messages. Chats used to be eight entries (Recent, Unread, Saved,
 * Channels, Groups, People, All, Archived) that were all one list filtered six ways, so the six
 * filters are now the [ChatFilter] chips over that one list, and Continue and Watched are the two
 * [HistoryTab]s of History.
 */
enum class BrowseTab(val icon: ImageVector) {
    /** The landing page: rows of videos rather than a list of chats. See [com.tmplayer.data.HomeRows]. */
    Home(TmIcons.Home),
    /** Continue watching and Previously watched, as two tabs: both are videos already played. */
    History(TmIcons.History),
    Favorites(TmIcons.StarOutline),
    /** Every chat, narrowed by the [ChatFilter] chips. */
    Chats(TmIcons.Chats),
    /** Saved Messages, apart from Chats because it is the video library most people keep. */
    Saved(TmIcons.Bookmark),
    ;

    /** The sidebar's short name. */
    val label: String get() = when (this) {
        Home -> L.browseTabHome
        History -> L.browseTabHistory
        Favorites -> L.browseTabFavourites
        Chats -> L.browseTabChats
        Saved -> L.browseTabSaved
    }

    /** The heading over the list. */
    val heading: String get() = when (this) {
        Home -> L.browseTabHomeHeading
        History -> L.browseTabHistoryHeading
        Favorites -> L.browseTabFavouritesHeading
        Chats -> L.browseTabChatsHeading
        Saved -> L.browseTabSavedHeading
    }

    /** The line under the heading. */
    val blurb: String get() = when (this) {
        Home -> L.browseTabHomeBlurb
        History -> L.browseTabHistoryBlurb
        Favorites -> L.browseTabFavouritesBlurb
        Chats -> L.browseTabChatsBlurb
        Saved -> L.browseTabSavedBlurb
    }

    companion object {
        /**
         * The sections a saved screen state or an older build may still name, mapped onto the
         * entries that replaced them, so nobody comes back from an update to the default page.
         */
        fun decode(name: String): BrowseTab? = entries.firstOrNull { it.name == name } ?: when (name) {
            "Continue", "Watched" -> History
            "Recent", "Unread", "Channels", "Groups", "People", "All", "Archived" -> Chats
            else -> null
        }
    }
}

/**
 * The chips over the Chats list. Each one is a filter of the same list: All leads, Archived is last
 * because it is the one that shows what every other chip leaves out.
 */
enum class ChatFilter(val icon: ImageVector) {
    All(TmIcons.Chats),
    Unread(TmIcons.Unread),
    Channels(TmIcons.Channel),
    Groups(TmIcons.Group),
    People(TmIcons.Person),
    Archived(TmIcons.Archive),
    ;

    val label: String get() = when (this) {
        All -> L.browseFilterAll
        Unread -> L.browseFilterUnread
        Channels -> L.browseFilterChannels
        Groups -> L.browseFilterGroups
        People -> L.browseFilterPeople
        Archived -> L.browseFilterArchived
    }

    /** The picture over the list when this filter leaves nothing: a ticked bubble for nothing unread. */
    val emptyIcon: ImageVector get() = when (this) {
        All -> TmIcons.ChatsMany
        Unread -> TmIcons.ChatsDone
        else -> icon
    }

    companion object {
        /** What [com.tmplayer.data.SettingsStore.chatFilter] holds, read back; All for anything else. */
        fun decode(name: String?): ChatFilter = entries.firstOrNull { it.name == name } ?: All
    }
}

/**
 * The order of the Chats list: Telegram's own, newest activity first (what the Recent entry used
 * to be), or by name. One toggle chip at the head of the chip row flips between them.
 */
enum class ChatSort(val icon: ImageVector) {
    Recent(TmIcons.Clock),
    Name(TmIcons.Sort),
    ;

    val label: String get() = when (this) {
        Recent -> L.browseSortRecent
        Name -> L.browseSortName
    }

    /** The other order, which is what pressing the chip picks. */
    val toggled: ChatSort get() = if (this == Recent) Name else Recent

    companion object {
        fun decode(name: String?): ChatSort = entries.firstOrNull { it.name == name } ?: Recent
    }
}

/** The tabs of History. */
enum class HistoryTab(val icon: ImageVector) {
    /** Videos part way through, kept on this device. */
    Continue(TmIcons.Play),
    /** Single videos put aside for later, without starring their chats. */
    WatchLater(TmIcons.Clock),
    /** Videos played to the end or marked by hand. */
    Watched(TmIcons.Check),
    ;

    /** The picture over the tab while it is empty, a little fuller than the tab's own glyph. */
    val emptyIcon: ImageVector get() = when (this) {
        Continue -> TmIcons.PlayCircle
        WatchLater -> TmIcons.Clock
        Watched -> TmIcons.CheckCircle
    }

    val label: String get() = when (this) {
        Continue -> L.browseTabContinue
        WatchLater -> L.browseTabWatchLater
        Watched -> L.browseTabWatched
    }

    val heading: String get() = when (this) {
        Continue -> L.browseTabContinueHeading
        WatchLater -> L.browseTabWatchLaterHeading
        Watched -> L.browseTabWatchedHeading
    }

    val blurb: String get() = when (this) {
        Continue -> L.browseTabContinueBlurb
        WatchLater -> L.browseTabWatchLaterBlurb
        Watched -> L.browseTabWatchedBlurb
    }

    companion object {
        fun decode(name: String?): HistoryTab = entries.firstOrNull { it.name == name } ?: Continue
    }
}

/**
 * A place in the rail: one of the app's own tabs. It was once also one of the viewer's Telegram
 * folders, which moved into Add chats as a filter (HX29), so the browser lists only the chats
 * that were chosen and a folder is a way to choose them, not a page.
 */
@androidx.compose.runtime.Immutable
sealed interface BrowseSection {
    val label: String
    val heading: String
    val blurb: String
    val icon: ImageVector

    @androidx.compose.runtime.Immutable
    data class Tab(val tab: BrowseTab) : BrowseSection {
        override val label get() = tab.label
        override val heading get() = tab.heading
        override val blurb get() = tab.blurb
        override val icon get() = tab.icon
    }

    /** Home's rows, which are neither a list of chats nor one list of videos. */
    val isHome: Boolean get() = this is Tab && tab == BrowseTab.Home

    /**
     * History: lists videos held on this device rather than chats, so no chat search, no refresh,
     * and a count in videos.
     */
    val listsVideos: Boolean get() = this is Tab && tab == BrowseTab.History

    /** The one list the [ChatFilter] chips and the [ChatSort] toggle apply to. */
    val isChats: Boolean get() = this is Tab && tab == BrowseTab.Chats

    companion object {
        fun of(tab: BrowseTab): BrowseSection = Tab(tab)

        /**
         * Written down as a string so a rotation, or the process being killed behind a video,
         * comes back to the section the viewer was in rather than to the default one.
         */
        fun encode(section: BrowseSection?): String = when (section) {
            null -> ""
            is Tab -> "tab:${section.tab.name}"
        }

        fun decode(encoded: String?): BrowseSection? {
            if (encoded.isNullOrBlank()) return null
            val body = encoded.substringAfter(':', "")
            return when {
                encoded.startsWith("tab:") -> BrowseTab.decode(body)?.let(::Tab)
                // A folder page saved by an older build (HX29): its folder is a filter of Add chats now,
                // so the viewer comes back to their chats.
                encoded.startsWith("folder:") -> Tab(BrowseTab.Chats)
                else -> null
            }
        }
    }
}

/**
 * Every place the browser can show, Home first. The sidebar offers the fixed entries
 * ([navGroups]): Home, History, Favourites and Chats. Saved Messages has no entry of its own: it
 * is a chat among the others, and the People chip lists it. Telegram's folders are not pages:
 * they are chips on the Chats page ([chatPageChips]) and filters of Add chats (HX29).
 */
fun browseSections(): List<BrowseSection> = buildList {
    add(BrowseSection.of(BrowseTab.Home))
    add(BrowseSection.of(BrowseTab.History))
    add(BrowseSection.of(BrowseTab.Favorites))
    add(BrowseSection.of(BrowseTab.Chats))
}

/** The sidebar entry that stands for [this] section: the section itself, since every page has its own. */
val BrowseSection.navSection: BrowseSection
    get() = this

/** The Chats page. */
val BrowseSection.onChatsPage: Boolean
    get() = isChats

/** The words on a chip over the Chats page: "All chats" for the first, the filter's own name for the rest. */
val ChatFilter.chipLabel: String
    get() = if (this == ChatFilter.All) L.browseFilterAllChats else label

/**
 * What the Chats page's chips stand on: one of TMPlayer's filters, or one of the viewer's own
 * Telegram folders ([folder]), inside which [filter] narrows further. Written down as [key] in the
 * one setting the filter always used, so a build that knows no folder chip reads it back as All.
 */
@androidx.compose.runtime.Immutable
data class ChatPageChoice(val filter: ChatFilter = ChatFilter.All, val folder: Int? = null) {
    val key: String get() = folder?.let { folderKey(it) + if (filter == ChatFilter.All) "" else "$WITH_FILTER${filter.name}" } ?: filter.name

    /** [folder] while it is still one of [folders]; a folder deleted in Telegram leaves the page on All. */
    fun folderIn(folders: List<ChatFolderSummary>): Int? = folder?.takeIf { id -> folders.any { it.id == id } }

    companion object {
        private const val FOLDER_KEY = "folder:"
        private const val WITH_FILTER = "+"

        /** What [com.tmplayer.data.SettingsStore.chatFilter] holds, read back; All for anything else. */
        fun decode(stored: String?): ChatPageChoice {
            val asked = stored?.takeIf { it.startsWith(FOLDER_KEY) }?.removePrefix(FOLDER_KEY)
            val folder = asked?.substringBefore(WITH_FILTER)?.toIntOrNull()
            return if (folder != null) {
                ChatPageChoice(ChatFilter.decode(asked.substringAfter(WITH_FILTER, "")), folder)
            } else {
                ChatPageChoice(ChatFilter.decode(stored))
            }
        }

        fun folderKey(id: Int): String = FOLDER_KEY + id
    }
}

/** One chip over the Chats page: "All chats" or one of TMPlayer's own filters, or one of the viewer's Telegram folders. */
@androidx.compose.runtime.Immutable
sealed interface ChatPageChip {
    val key: String
    val label: String
    val icon: ImageVector

    /** The choice picking this chip makes. */
    val choice: ChatPageChoice

    data class Filter(val filter: ChatFilter) : ChatPageChip {
        override val key: String get() = filter.name
        override val label: String get() = filter.chipLabel
        override val icon: ImageVector get() = filter.icon
        override val choice: ChatPageChoice get() = ChatPageChoice(filter)
    }

    data class Folder(val folder: ChatFolderSummary) : ChatPageChip {
        override val key: String get() = ChatPageChoice.folderKey(folder.id)
        override val label: String get() = folder.title
        /** A folder chip draws its mark ([com.tmplayer.ui.components.FolderMarkTile]); this is what stands without one. */
        override val icon: ImageVector get() = TmIcons.Folder
        override val choice: ChatPageChoice get() = ChatPageChoice(folder = folder.id)
    }
}

/** Whether [this] chip is the one lit on the Chats page, [folder] being the chosen folder still there ([ChatPageChoice.folderIn]). */
fun ChatPageChip.isSelected(onChats: Boolean, filter: ChatFilter, folder: Int?): Boolean = onChats && when (this) {
    is ChatPageChip.Filter -> folder == null && this.filter == filter
    is ChatPageChip.Folder -> this.folder.id == folder
}

/** The one of TMPlayer's filters a Telegram folder already is, by its icon or its name. */
private fun filterOf(folder: ChatFolderSummary): ChatFilter? {
    val byIcon = when (folder.icon) {
        "Unread" -> ChatFilter.Unread
        "Channels" -> ChatFilter.Channels
        "Groups" -> ChatFilter.Groups
        "Private" -> ChatFilter.People
        else -> null
    }
    return byIcon ?: ChatFilter.entries.firstOrNull { it != ChatFilter.All && it.label.equals(folder.title.trim(), ignoreCase = true) }
}

/**
 * The chips over the Chats page: "All chats", then the viewer's own Telegram folders in Telegram's
 * order, as Telegram's tab bar and Add chats have them, then TMPlayer's own filters. A folder that
 * already is one of those filters (Telegram's suggested Unread, Channels, Groups or Personal) is
 * left out, so there is never a second "Channels". HX29 had moved the folders into Add chats only,
 * and the viewer's own folders went missing from this page (user, 2026-12-11).
 */
fun chatPageChips(folders: List<ChatFolderSummary>, hidden: Set<Int> = HiddenFolders.ids): List<ChatPageChip> = buildList {
    add(ChatPageChip.Filter(ChatFilter.All))
    folders.distinctBy { it.id }.filter { it.id !in hidden && filterOf(it) == null }.forEach { add(ChatPageChip.Folder(it)) }
    ChatFilter.entries.filter { it != ChatFilter.All }.forEach { add(ChatPageChip.Filter(it)) }
}

/** The folders the Chats page shows as chips, in their order: Home's Folders row lists the same. */
fun chipFolders(folders: List<ChatFolderSummary>, hidden: Set<Int> = emptySet()): List<ChatFolderSummary> =
    chatPageChips(folders, hidden).mapNotNull { (it as? ChatPageChip.Folder)?.folder }

/**
 * The chats [section] lists, ranked against [query].
 *
 * [filter] and [sort] are the chips over the Chats list and apply to that section only: Saved
 * Messages and Favourites are already narrow, and keep Telegram's order. [folder], a Telegram
 * folder's chip, lists the chats Telegram puts in that folder, and [filter] narrows those.
 */
fun filterChats(
    chats: List<ChatSummary>,
    section: BrowseSection,
    favorites: Set<Long>,
    query: String,
    filter: ChatFilter = ChatFilter.All,
    sort: ChatSort = ChatSort.Recent,
    folder: Int? = null,
): List<ChatSummary> {
    val inFolder = folder.takeIf { section.isChats }
    // Archived chats are hidden everywhere except the chip that exists to show them. Favourites is
    // the exception: starring is this app's own act, and a deliberately starred chat should not
    // vanish because it was archived in Telegram. A folder lists what Telegram puts in it,
    // archived chats included (HX32).
    val archived = section.isChats && inFolder == null && filter == ChatFilter.Archived
    val listed = when {
        archived -> chats.filter { it.isArchived }
        section == BrowseSection.of(BrowseTab.Favorites) || inFolder != null -> chats
        else -> chats.filterNot { it.isArchived }
    }
    val bySection = when (section) {
        is BrowseSection.Tab -> when (section.tab) {
            BrowseTab.Favorites -> listed.filter { it.id in favorites }
            BrowseTab.Saved -> listed.filter { it.kind == ChatKind.Saved }
            BrowseTab.Chats -> when {
                inFolder != null -> listed.filter { inFolder in it.folderIds && it.passes(filter) }
                // [listed] has settled Archived already.
                filter == ChatFilter.Archived -> listed
                else -> listed.filter { it.passes(filter) }
            }
            // History is a list of videos, not chats, and Home is rows; neither reaches this filter.
            BrowseTab.Home, BrowseTab.History -> listed
        }
    }
    val ordered = if (section.isChats && sort == ChatSort.Name) {
        // The UI language's alphabet, so accented and non-Latin names land where a reader expects.
        val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.SECONDARY }
        bySection.sortedWith(compareBy(collator) { it.title.trim() })
    } else {
        bySection
    }
    // Ranked rather than filtered: a chat whose title is exactly what was typed belongs at the
    // top, and ranking forgives the accent nobody types and the mistyped letter from a remote.
    return Fuzzy.rank(ordered, query) { it.title }
}

private fun ChatSummary.passes(filter: ChatFilter): Boolean = when (filter) {
    ChatFilter.All -> true
    ChatFilter.Archived -> isArchived
    ChatFilter.Unread -> unreadCount > 0
    ChatFilter.Channels -> kind == ChatKind.Channel
    ChatFilter.Groups -> kind == ChatKind.Group
    // Saved Messages is a private chat and belongs among the people even though it
    // also has an entry of its own.
    ChatFilter.People -> kind == ChatKind.Direct || kind == ChatKind.Saved
}

/**
 * The picture over an empty tab, the same on the phone, the television and the desktop: a search
 * that found nothing, an open folder ([folder], a folder chip on Chats), or the section's own glyph.
 */
fun emptyTabIcon(
    tab: BrowseSection,
    query: String,
    filter: ChatFilter = ChatFilter.All,
    history: HistoryTab? = null,
    folder: Boolean = false,
): ImageVector = when {
    query.isNotBlank() -> TmIcons.SearchRemove
    history != null -> history.emptyIcon
    tab.isChats && folder -> TmIcons.FolderOpen
    tab.isChats -> filter.emptyIcon
    else -> tab.icon
}

/** The one button under an empty tab, decided in one place for the phone, the television and the desktop. */
enum class EmptyTabNext {
    /** Nothing to press: the page says where to go or there is nowhere else to go. */
    None,

    /** The same words across every chat ([SearchRequest]); also asks Telegram for that @username. */
    SearchAllChats,

    /** A folder whose members could not be read is not an empty one: read the folders again. */
    ReadFoldersAgain,

    /** Back to every chat, with Telegram's filters cleared. */
    GoToChats,

    /** A folder with chats and none of them added: "Add folder", beside "Choose chats". */
    AddFolder,
}

/**
 * What an empty tab offers (U18): a search that found nothing offers Search all chats, a folder
 * chip whose members could not be read offers Try again and one still reading offers nothing,
 * every other empty tab (Favourites, Watch later, Unread, Archived, Saved, a read folder, the
 * History tabs) offers Go to Chats, and a page that is already every chat offers nothing.
 *
 * @param folderRead how the chosen folder chip's members were read, or null when no folder is chosen.
 * @param noneAdded the chosen folder has chats and none of them is added ([noneAdded]).
 */
fun emptyTabNext(
    tab: BrowseSection,
    query: String,
    filter: ChatFilter = ChatFilter.All,
    history: HistoryTab? = null,
    folderRead: FolderRead? = null,
    noneAdded: Boolean = false,
): EmptyTabNext = when {
    query.isNotBlank() -> EmptyTabNext.SearchAllChats
    history != null -> EmptyTabNext.GoToChats
    tab.isChats && folderRead != null && noneAdded -> EmptyTabNext.AddFolder
    tab.isChats && folderRead == FolderRead.NotLoaded -> EmptyTabNext.ReadFoldersAgain
    tab.isChats && folderRead == FolderRead.Loading -> EmptyTabNext.None
    tab.isChats && folderRead != null -> EmptyTabNext.GoToChats
    tab.isChats && filter == ChatFilter.All -> EmptyTabNext.None
    else -> EmptyTabNext.GoToChats
}

/**
 * Why an empty chat tab cannot be believed yet: the next chats are being read, some did not load,
 * or under Unread and Archived the older chats were never read.
 */
enum class EmptyTabUnsure { Loading, Short, Older }

/**
 * Null where the tab's own empty words are an answer. Only the tabs that fill from the chats ask: a
 * search, History and a folder say their own.
 */
fun emptyTabUnsure(
    tab: BrowseSection,
    query: String,
    filter: ChatFilter,
    history: HistoryTab?,
    folderRead: FolderRead?,
    paging: ChatPaging,
): EmptyTabUnsure? {
    val fromChats = (tab.isChats && filter != ChatFilter.All) ||
        tab == BrowseSection.of(BrowseTab.Favorites) || tab == BrowseSection.of(BrowseTab.Saved)
    return when {
        !fromChats || query.isNotBlank() || history != null || folderRead != null -> null
        paging.loading -> EmptyTabUnsure.Loading
        paging.partial || paging.failure != null -> EmptyTabUnsure.Short
        paging.more && tab.isChats && (filter == ChatFilter.Unread || filter == ChatFilter.Archived) -> EmptyTabUnsure.Older
        else -> null
    }
}
