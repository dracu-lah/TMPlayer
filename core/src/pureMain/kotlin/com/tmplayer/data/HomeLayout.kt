package com.tmplayer.data

/**
 * Which rows Home shows (users, 2026-10-27: turn off Continue watching or Recently added). Every
 * switch is on by default, which is Home as it was.
 *
 * A row that is off is not built, so nothing is asked of Telegram for it: Recently added's search
 * across chats and its chats' reads only run while it or the carousel is on ([needsRecent]), and a
 * starred chat is read for a row of its own only while [starredRows] is on.
 *
 * Which chats Recently added and the carousel read is not a Home setting: it is the chats the
 * viewer added ([AddedChats], 2026-11-01). Once they have answered the picker, the row reads those
 * chats one by one ([chosenChats]); before that it is Home's own pick ([HomeRows.homeChats]). Home
 * once had a "Chosen chats" list of its own here, which repeated the picker and is gone.
 *
 * The viewer's order of the rows (2026-11-15) is [order]: Settings, Home, moves a row up or down,
 * and [HomeRows.build] puts the rows it built in that order.
 *
 * New releases has no default of its own ([releases]): it starts on for a viewer who never arranged
 * Home, and off for one who did.
 *
 * Unwatched videos, Watch later and New episodes start off ([HomeOrder.OPTIONAL], [added]): Home
 * fills itself without them (2026-10-23), and a row that is off reads nothing.
 */
data class HomeLayout(
    val carousel: Boolean = true,
    val continueWatching: Boolean = true,
    val recentlyAdded: Boolean = true,
    val starredRows: Boolean = true,
    /**
     * Leave the videos the viewer has watched out of Recently added, the carousel and the starred
     * chats' rows (users, 2026-12-17; [HideWatched]). Off by default, which is Home as it was; a
     * store written before this switch reads off. Continue watching is not touched.
     */
    val hideWatched: Boolean = false,
    /**
     * The order the viewer gave the rows ([HomeOrder]), as row keys; empty is Home's own order.
     * Not a switch: it changes where a row stands, never whether it is built or read.
     */
    val order: List<String> = emptyList(),
    /**
     * The rows switched off by key ([HomeOrder]), for those without a switch of their own: a
     * chat's row, a named list's, My channels, the hint cards. A key from a newer version stays.
     */
    val off: Set<String> = emptySet(),
    /** My channels in the viewer's order, as [HomeOrder.chatKey]s; empty is the default order. */
    val channelOrder: List<String> = emptyList(),
    /** The channels left out of My channels, as [HomeOrder.chatKey]s. A new channel shows. */
    val channelsOff: Set<String> = emptySet(),
    /** The viewer's own name for My channels, or null for the app's. */
    val channelsName: String? = null,
    /**
     * The icons and colours the viewer gave folders ([FolderMarks]). Here, not on its own, so Home
     * never paints the app's mark first and the chosen one after.
     */
    val folderMarks: Map<Int, FolderMarkChoice> = emptyMap(),
    /** The folders whose videos the viewer added to Home, in the order added. Never added by itself. */
    val folders: List<Int> = emptyList(),
    /** The folders hidden here: left out of Home, Chats and the lists of folders. */
    val hidden: Set<Int> = emptySet(),
    /** Where the app starts: [OPEN_HOME], [OPEN_CHATS] or a folder id. */
    val openOn: Int = OPEN_HOME,
    /** The viewer's own names for rows, by key. Only folder rows take one today. */
    val rowNames: Map<String, String> = emptyMap(),
    /** The [HomeOrder.OPTIONAL] rows the viewer switched on. */
    val added: Set<String> = emptySet(),
    /** The settings could not be read, so this is not the viewer's Home: save no order from it. */
    val unread: Boolean = false,
    /** New releases as stored (`home_releases`): on, off, or null when never said ([releasesOn]). */
    val releases: Boolean? = null,
) {
    /**
     * Whether the viewer's Home has New releases. Not said reads as on when no order is stored and
     * Recently added is on, or when the stored order names the row. So a Home somebody arranged, a
     * backup of one, and an older version's order stay as they were.
     */
    val releasesOn: Boolean get() = releases ?: (HomeOrder.RELEASES in order || (order.isEmpty() && recentlyAdded))

    /** Whether the row, carousel or cards named [key] are switched on. */
    fun isOn(key: String): Boolean = when {
        key == HomeOrder.CAROUSEL -> carousel
        key == HomeOrder.CONTINUE -> continueWatching
        key == HomeOrder.RECENT -> recentlyAdded
        key == HomeOrder.RELEASES -> releasesOn && !PlayPolicy.storeBuild
        key.startsWith(CHAT_KEY) -> starredRows && key !in off
        key in HomeOrder.OPTIONAL -> key in added
        else -> key !in off
    }

    /**
     * What decides where Home's pieces stand, and nothing else: kept with the saved Home
     * ([HomeCache]) for the frames drawn before Settings is read.
     */
    fun drawnOnly(): HomeLayout = HomeLayout(carousel = carousel, order = order, off = off)

    /** Whether Recently added's videos are wanted at all: for its row, the carousel or New releases, which reads the same chats. */
    val needsRecent: Boolean get() = carousel || recentlyAdded || isOn(HomeOrder.RELEASES)

    /** Every row off: Home says so and offers its settings, rather than standing blank. */
    val allOff: Boolean get() = othersOff && !isOn(HomeOrder.RELEASES)

    /**
     * [allOff] for a Home that drew no row. New releases alone switched on draws none while its
     * videos are too few, so that says the same, but only once they have been read
     * ([releasesRead]): the card must not flash over an index still being read.
     */
    fun allOff(releasesRead: Boolean): Boolean = othersOff && (releasesRead || !isOn(HomeOrder.RELEASES))

    private val othersOff: Boolean
        get() = !carousel && !continueWatching && !recentlyAdded && !starredRows && folders.isEmpty() && added.isEmpty()

    companion object {
        private val CHAT_KEY = HomeOrder.chatKey(0).dropLast(1)

        /** The longest name a row takes. */
        const val NAME_MAX = 40

        /** A typed or stored row name, trimmed to one short line; null when nothing is left. */
        fun rowName(typed: String?): String? =
            typed?.take(NAME_MAX * 4)?.filterNot { it.isISOControl() }?.trim()?.take(NAME_MAX)?.trim()?.ifEmpty { null }

        /** Folders remembered as added to Home: more than any account has. */
        const val FOLDERS_MAX = 100

        /** The stored ids of the added folders; whatever is not a number is dropped. */
        fun folderIds(stored: String?): List<Int> =
            HomeOrder.parse(stored).mapNotNull { it.toIntOrNull()?.takeIf { id -> id > 0 } }.distinct().take(FOLDERS_MAX)

        /** The stored row names, one "key<tab>name" to a line. */
        fun rowNames(stored: String?): Map<String, String> {
            if (stored.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (line in stored.take(FOLDERS_MAX * (NAME_MAX * 4 + 40)).lineSequence()) {
                if (out.size >= FOLDERS_MAX) break
                val key = line.substringBefore('\t', "")
                val name = rowName(line.substringAfter('\t', ""))
                if (name != null && HomeOrder.folderOf(key) != null) out[key] = name
            }
            return out
        }

        /** The text [rowNames] reads back. */
        fun encodeRowNames(names: Map<String, String>): String =
            names.entries.joinToString("\n") { "${it.key}\t${it.value}" }

        /**
         * Added chats Home reads for Recently added, the first in the chat list's order (its
         * recency). An account that added 3,000 chats would otherwise put 3,000 chats into every
         * build of Home; past these, an added chat still counts through the search across chats,
         * which costs nothing per chat.
         */
        const val CHOSEN_MAX = 50

        /** From the stored values, each of which may be missing; a value that does not parse is the default. */
        fun of(
            carousel: Boolean?,
            continueWatching: Boolean?,
            recentlyAdded: Boolean?,
            starredRows: Boolean?,
            order: String? = null,
            hideWatched: Boolean? = null,
            off: String? = null,
            channelOrder: String? = null,
            channelsOff: String? = null,
            channelsName: String? = null,
            folderMarks: String? = null,
            folders: String? = null,
            rowNames: String? = null,
            hidden: String? = null,
            openOn: Int? = null,
            added: String? = null,
            releases: Boolean? = null,
        ): HomeLayout = HomeLayout(
            carousel = carousel ?: true,
            continueWatching = continueWatching ?: true,
            recentlyAdded = recentlyAdded ?: true,
            starredRows = starredRows ?: true,
            hideWatched = hideWatched ?: false,
            order = HomeOrder.parse(order),
            off = HomeOrder.parse(off).toSet(),
            channelOrder = HomeOrder.parse(channelOrder),
            channelsOff = HomeOrder.parse(channelsOff).toSet(),
            channelsName = rowName(channelsName),
            folderMarks = FolderMarks.parse(folderMarks),
            folders = folderIds(folders),
            rowNames = rowNames(rowNames),
            hidden = folderIds(hidden).toSet(),
            openOn = openOn?.takeIf { it == OPEN_CHATS || it > 0 } ?: OPEN_HOME,
            added = HomeOrder.parse(added).filterTo(LinkedHashSet()) { it in HomeOrder.OPTIONAL },
            releases = releases,
        )

        const val OPEN_HOME = 0
        const val OPEN_CHATS = -1

        /**
         * Where a start goes for the stored [openOn]: [OPEN_HOME], [OPEN_CHATS] or a folder id.
         * A folder that is not in [present], is [hidden], or has nothing the kids lock shows
         * ([locked]) starts on Home. So does [OPEN_CHATS] unless the Chats tab is shown
         * ([chatsShown]): no PIN pad at launch, and the saved value stays.
         */
        fun startTarget(openOn: Int, present: Set<Int>, hidden: Set<Int>, locked: Boolean, chatsShown: Boolean = true): Int = when {
            openOn == OPEN_CHATS -> if (chatsShown) OPEN_CHATS else OPEN_HOME
            openOn > 0 && openOn in present && openOn !in hidden && !locked -> openOn
            else -> OPEN_HOME
        }

        /**
         * The added chats ([chosen], [AddedChats.ids]) Home reads for Recently added, in [chats]'
         * order, at most [CHOSEN_MAX]. A chat that was left or deleted, or kept out by the kids
         * lock, is not in [chats], so it is skipped without a word.
         */
        fun chosenChats(chats: List<ChatSummary>, chosen: Set<Long>): List<ChatSummary> =
            if (chosen.isEmpty()) emptyList() else chats.asSequence().filter { it.id in chosen }.distinctBy { it.id }.take(CHOSEN_MAX).toList()
    }
}
