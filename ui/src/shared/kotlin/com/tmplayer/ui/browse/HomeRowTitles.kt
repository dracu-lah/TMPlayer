package com.tmplayer.ui.browse

import com.tmplayer.data.HomeRow
import com.tmplayer.i18n.Messages

/**
 * A Home row's heading, the same on the phone, the television and the desktop: a starred chat's
 * row is headed by the chat's name.
 */
fun homeRowTitle(row: HomeRow, s: Messages): String = when (row) {
    is HomeRow.Continue -> if (row.onPhone) s.homeRowOnPhone else s.homeRowContinue
    is HomeRow.WatchLater -> s.homeRowWatchLater
    is HomeRow.Listed -> row.name
    is HomeRow.MyChannels -> row.name ?: s.homeRowMyChannels
    is HomeRow.Folders -> s.homeRowFolders
    is HomeRow.NewEpisodes -> s.homeRowNewEpisodes
    is HomeRow.Unwatched -> s.homeRowUnwatched
    is HomeRow.Chat -> row.title
    is HomeRow.FolderVideos -> row.title
    is HomeRow.Releases -> s.homeRowNewReleases
    is HomeRow.Recent -> if (row.starredOnly) s.homeRowRecent else s.homeRowRecentAll
}

/** Whether [row] has its tiles yet; a row that has not is drawn as a placeholder strip of the same height. */
val HomeRow.isLoaded: Boolean
    get() = when (this) {
        is HomeRow.Continue, is HomeRow.WatchLater, is HomeRow.Listed, is HomeRow.NewEpisodes, is HomeRow.Unwatched, is HomeRow.MyChannels, is HomeRow.Folders, is HomeRow.Releases -> true
        is HomeRow.Chat -> loaded
        is HomeRow.FolderVideos -> loaded
        is HomeRow.Recent -> loaded
    }
