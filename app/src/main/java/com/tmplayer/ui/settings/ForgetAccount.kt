package com.tmplayer.ui.settings

import android.content.Context
import com.tmplayer.data.Accounts
import com.tmplayer.data.AndroidStorage
import com.tmplayer.data.BookmarkStore
import com.tmplayer.data.CrashReports
import com.tmplayer.data.DiagnosticFiles
import com.tmplayer.data.DownloadFinisher
import com.tmplayer.data.DownloadService
import com.tmplayer.data.LocalDownloads
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Everything this app knows about the account that is leaving goes: the cache and every
 * preference. TDLib clears its own database as it logs out. The downloads are files in their own
 * folder and stay, with their records, unless [deleteDownloads]: they are the viewer's, not the
 * account's. Sign out runs it; a session Telegram ended runs [forgetSession] instead.
 */
suspend fun forgetAccount(context: Context, settings: SettingsStore, watchedStore: WatchedStore, deleteDownloads: Boolean) {
    com.tmplayer.ui.browse.ChatPageVisit.app.reset()
    // Before the cache goes and the database changes: a video still moving in neither records
    // itself after the wipe nor stays behind.
    val unrecorded = if (deleteDownloads) stopMoves(context, settings) else emptyList()
    val _ = runCatchingCancellable { Td.clearMediaCache() }
    // The next sign in is a new database: nothing stored with this one's file ids is resumed on it.
    val _ = runCatching { Td.renewDatabaseMarker() }
    // The viewer's own API pair goes with the account, unless this sign out is how a new one is taken up (HX112).
    val _ = runCatchingCancellable { Td.forgetApiPair(keepPending = true) }
    if (deleteDownloads) deleteDownloadFiles(settings, unrecorded)
    // Consent goes out with the preferences, so the SDK is shut down here rather than left running
    // until the next launch: somebody handing the television on must not leave a reporter switched
    // on behind them.
    val _ = runCatching { CrashReports.stop() }
    val _ = runCatching { CrashReports.forgetForSignOut(context) }
    val _ = runCatchingCancellable { settings.clearEverything(keepDownloads = !deleteDownloads) }.logFailure("ForgetAccount", "settings.clearEverything")
    // What this account watched is its own as much as the preferences are, and it lives in a file
    // of its own, so it is cleared on its own, and so is Watch later, which shares that file.
    val _ = runCatchingCancellable { watchedStore.clear() }.logFailure("ForgetAccount", "watchedStore.clear")
    val _ = runCatching { watchedStore.watchLater.clear() }
    // The bookmarks go with it, for the same reason.
    val _ = runCatching { BookmarkStore(context).clear() }
    // An upload of the backup before sign out that never finished: its copy of the lists goes too.
    val _ = runCatching { com.tmplayer.data.SavedMessagesBackup.forgetFiles() }
    // And what was kept to help with a bug report: the playback trace and its marks, the last
    // Playback test, the app log and a report waiting to be shared. They hold what was watched.
    withContext(Dispatchers.IO) { runCatching { DiagnosticFiles.forget(context) } }
    // The online subtitles picked for this account's videos, and their kept copies (HX25).
    withContext(Dispatchers.IO) {
        val _ = runCatching { com.tmplayer.online.OnlineSubtitles.current?.picks?.clear() }
        com.tmplayer.online.SubtitlePicks.wipe(java.io.File(context.filesDir, "online/picks.json"))
        // The subtitle files loaded from the device for each video, and their copies.
        com.tmplayer.online.FileSubtitlePicks.wipe(java.io.File(context.filesDir, "online/file-picks.json"))
        forgetSubtitleCopies(context)
    }
}

/**
 * Signing out of one profile (HX88), run by `AccountSwitcher.signOutProfile` with that profile
 * open, so every store below is its own. The last profile goes as [forgetAccount] always did
 * (the device's crash report consent, logs and online subtitle picks too). With others left only
 * the account's own data goes: its keys ([SettingsStore.clearAccountData]: the theme, the player,
 * the app lock and the kids lock stay, as they are the device's), its watched list, Watch later,
 * bookmarks, TDLib's media cache, and its downloads when [deleteDownloads]. TDLib's database goes
 * with the profile's folders after the log out.
 */
suspend fun forgetProfile(
    context: Context,
    settings: SettingsStore,
    watchedStore: WatchedStore,
    deleteDownloads: Boolean,
    last: Boolean,
) {
    if (last) {
        forgetAccount(context, settings, watchedStore, deleteDownloads)
        return
    }
    val unrecorded = if (deleteDownloads) stopMoves(context, settings) else emptyList()
    val _ = runCatchingCancellable { Td.clearMediaCache() }
    val _ = runCatching { Td.renewDatabaseMarker() }
    // The profile is leaving the list: its own API pair goes now, not at the next sweep (HX112).
    val _ = runCatchingCancellable { Td.forgetApiPair(keepPending = false) }
    if (deleteDownloads) deleteDownloadFiles(settings, unrecorded)
    val _ = runCatchingCancellable { settings.clearAccountData(keepDownloads = !deleteDownloads) }.logFailure("ForgetAccount", "settings.clearAccountData")
    val _ = runCatchingCancellable { watchedStore.clear() }.logFailure("ForgetAccount", "watchedStore.clear")
    val _ = runCatching { watchedStore.watchLater.clear() }
    val _ = runCatching { BookmarkStore(context).clear() }
    val _ = runCatching { com.tmplayer.data.SavedMessagesBackup.forgetFiles() }
    val _ = runCatching { CrashReports.forgetForSignOut(context) }
    com.tmplayer.ui.browse.ChatPageVisit.app.reset()
    // The leaving profile is the open one here: its remembered subtitle files go, nobody else's.
    val owner = Accounts.stamp.folder.orEmpty()
    withContext(Dispatchers.IO) {
        val _ = runCatching { com.tmplayer.online.FileSubtitlePicks(java.io.File(context.filesDir, "online/file-picks.json")).forgetOwner(owner) }
        forgetSubtitleCopies(context)
    }
}

/**
 * Stops the move under way and names the files that killed moves left in Downloads with no record,
 * by the rule that would have recorded them ([DownloadFinisher.orphan]: a queued video's name,
 * its exact size, recorded by no profile). Asked while the queue is still stored and before any
 * record goes. A file that rule cannot prove stays: anything in a picked folder, and a video whose
 * message named no file, since the extension it landed under is not known any more.
 */
private suspend fun stopMoves(context: Context, settings: SettingsStore): List<java.io.File> {
    val folder = Accounts.stamp.folder
    DownloadService.eraseMove(folder)
    return withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val dir = AndroidStorage.profileDownloadsDir(context, folder)
            val found = mutableListOf<java.io.File>()
            for (request in settings.downloadQueueNow().distinctBy { it.chatId to it.messageId }) {
                if (settings.downloadRecord(request.chatId, request.messageId)?.localPath != null) continue
                // One file each: two videos of one name and size take "name" and "name (2)".
                DownloadFinisher.orphan(settings, dir, request, claimed = found)?.let(found::add)
            }
            found
        }.logFailure("ForgetAccount", "DownloadFinisher.orphan").getOrDefault(emptyList())
    }
}

/** The recorded downloads, and the [unrecorded] files [stopMoves] found. */
private suspend fun deleteDownloadFiles(settings: SettingsStore, unrecorded: List<java.io.File>) = withContext(Dispatchers.IO) {
    val _ = runCatching { LocalDownloads.deleteAll(settings) }.logFailure("ForgetAccount", "LocalDownloads.deleteAll")
    for (file in unrecorded) {
        val _ = runCatching { file.delete() }.logFailure("ForgetAccount", "delete")
    }
}

/**
 * A session Telegram ended (HX23): the viewer chose nothing, so their watched list, Watch later,
 * bookmarks and preferences stay for when they sign in again (user, 2026-10-28). Only what was
 * the old session's own goes: TDLib's media cache, and the cold start snapshot of its chats.
 */
suspend fun forgetSession(settings: SettingsStore) {
    com.tmplayer.ui.browse.ChatPageVisit.app.reset()
    val _ = runCatchingCancellable { Td.clearMediaCache() }
    // Telegram ended the session: the database it signs in to next is a new one (HX88).
    val _ = runCatching { Td.renewDatabaseMarker() }
    val _ = runCatchingCancellable { settings.clearColdStartSnapshots() }.logFailure("ForgetAccount", "settings.clearColdStartSnapshots")
}

/**
 * The subtitle files the player wrote to read from, chat files among them. After the picks are
 * forgotten, so a fetch still on its way writes none afterwards.
 */
private fun forgetSubtitleCopies(context: Context) {
    val _ = runCatching { java.io.File(context.cacheDir, "subtitles").deleteRecursively() }
}
