package com.tmplayer.data

/**
 * The "Chats tab" setting: whether the Chats page is in the bar, asks for the PIN or is left out.
 * The device's, like the PIN and the kids lock. Not a lock on the chats: Home, search and links
 * still open them. The web app mirrors the names and the rules.
 */
enum class ChatsTab(
    /** What is kept under [KEY]; null is nothing kept. */
    val stored: String?,
) {
    Shown(null),
    Pin("pin"),
    Hidden("hidden"),
    ;

    companion object {
        const val KEY = "chats_tab"

        /** Nothing kept, a damaged value or a later version's is [Shown]. */
        fun of(stored: String?): ChatsTab = entries.firstOrNull { it.stored == stored } ?: Shown

        /** What [chosen] does now: with no PIN there is nothing to ask for. */
        fun effective(chosen: ChatsTab, pinSet: Boolean): ChatsTab = if (chosen == Pin && !pinSet) Shown else chosen

        /** The way to the Chats page for the effective [mode]; [unlocked] is [ChatsUnlock]. */
        fun way(mode: ChatsTab, unlocked: Boolean): ChatsWay = when (mode) {
            Shown -> ChatsWay.Open
            Pin -> if (unlocked) ChatsWay.Open else ChatsWay.Ask
            Hidden -> ChatsWay.Away
        }
    }
}

/** What a door to the Chats page does: opens it, asks for the PIN first, or goes elsewhere. */
enum class ChatsWay { Open, Ask, Away }
