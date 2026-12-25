package com.tmplayer.data

import android.content.Context
import android.util.Log

/**
 * The videos playing left behind, on Android: [WatchCacheRules] with the one video rule, over
 * TDLib's cache directory as [AndroidPaths] has it, and the set of files a player has open.
 *
 * The rules themselves (who claims the disk, who gives it up, and what to do about the copies
 * nothing has a record of) are shared with the desktop and live in `:core`. What is Android's is
 * the context every caller already has, and [startedPlaying]/[stoppedPlaying], which the player
 * activity calls as it opens and closes a file.
 *
 * [claim] is called from the player rather than from any screen, so it runs once for every video
 * that is ever opened, however it was opened: stepping to the next episode starts the player
 * directly and never passes a browse screen.
 */
object WatchCache {
    private const val TAG = "WatchCache"

    /**
     * The one set of rules for the process, built on first use.
     *
     * One instance, because the claim lock and the claims in flight have to be shared by every
     * caller to mean anything. What is kept is [ruleHere]'s to say,
     * and eviction does not look at [playing]: it never has here, and the claim of the video now
     * playing is what spares it.
     */
    @Volatile
    private var rules: WatchCacheRules? = null

    /** [owner]'s own TDLib files folder over the platform's [base]: the adopted profile's is [base]'s. */
    internal fun rootOf(base: com.tmplayer.platform.Paths, owner: AccountStamp): java.io.File =
        AccountDirs.pathsFor(base, Profile(id = "sweep", folder = owner.folder)).filesDir

    private fun rules(context: Context): WatchCacheRules = rules ?: synchronized(this) {
        rules ?: context.applicationContext.let { app ->
            WatchCacheRules(
                settings = SettingsStore(app),
                // The open profile's own TDLib folder (HX88), never the adopted one's for everyone.
                filesRoot = { Td.paths?.filesDir ?: AndroidPaths.cacheDir(app) },
                // A sweep's folder from its own profile, never the one a switch points at first.
                rootFor = { owner -> rootOf(Td.platformPaths ?: AndroidPaths(app), owner) },
                playing = ::playingNow,
                rule = { ruleHere(app) },
                sparePlaying = false,
            )
        }.also { rules = it }
    }

    /** A TV, and Low storage mode, keep the last video played; a phone the last few while it has room. */
    internal suspend fun ruleHere(app: Context): CacheRule {
        val (rule, whyOne) = decide(app)
        // So that a log says why the video played before is gone.
        if (whyOne != null) Log.i(TAG, "One played video is kept: $whyOne")
        return rule
    }

    /** The rule, and for [CacheRule.OneVideo] the reason. */
    private suspend fun decide(app: Context): Pair<CacheRule, String?> {
        if (FormFactor.isTv(app)) return CacheRule.OneVideo to "this is a TV"
        if (SettingsStore(app).lowStorageModeNow()) return CacheRule.OneVideo to "Stream mode is on"
        val disk = runCatching { DiskSpace.read(app) }.getOrNull()
            ?: return CacheRule.OneVideo to "the free space could not be read"
        return CacheRule.WhileRoom(disk.freeBytes, disk.totalBytes) to null
    }

    /** Whether playing keeps only the last video here now, with [heldBytes] taken by those kept. */
    internal suspend fun keepsOne(app: Context, heldBytes: Long): Boolean = when (val rule = decide(app).first) {
        CacheRule.OneVideo -> true
        is CacheRule.WhileRoom -> CacheShelf.recentCap(rule.totalBytes, rule.freeBytes, heldBytes) <= 0
        is CacheRule.UnderCap -> false
    }

    /**
     * Marks a video as one the cache is holding, and gives up what [ruleHere] has no place for.
     *
     * Called at the top of every playback. Idempotent: opening the same video twice claims it
     * twice and deletes nothing. Three kinds of file survive it: the video being played, anything
     * the viewer downloaded on purpose, and anything a download is currently fetching.
     */
    suspend fun claim(context: Context, item: MediaItem, chatTitle: String) {
        rules(context).claim(item, chatTitle)
    }

    /** [claim] for the byte pieces of one video cut into several files, kept together. */
    suspend fun claimAll(context: Context, pieces: List<MediaItem>, chatTitle: String) {
        rules(context).claimAll(pieces.map { it to it.fileId }, chatTitle)
    }

    /**
     * The files open in a player right now, counted, because backing out of a video and opening it
     * again can briefly put two players on one file.
     *
     * The player's claim on the cache is written in the background, after its download has begun,
     * so for the first moments of a watch the file has no record at all. A sweep running then, at
     * launch or on the way out of the previous episode, took that for a stray and deleted the part
     * file underneath the download: the player sat on Loading until it was closed and opened again.
     */
    private val playing = mutableMapOf<Int, Int>()

    fun startedPlaying(fileId: Int) {
        if (fileId <= 0) return
        synchronized(playing) { playing[fileId] = (playing[fileId] ?: 0) + 1 }
        // The same fact for the downloads, which step aside for a video playing from the network.
        StreamingPlays.begin(fileId)
    }

    fun stoppedPlaying(fileId: Int) {
        if (fileId <= 0) return
        synchronized(playing) {
            val left = (playing[fileId] ?: 0) - 1
            if (left > 0) playing[fileId] = left else playing.remove(fileId)
        }
        StreamingPlays.end(fileId)
    }

    fun isPlaying(fileId: Int): Boolean = synchronized(playing) { fileId in playing }

    /**
     * Whether any video is open in a player: the shell's own background work (Home's refetches,
     * the TV home screen's channels) waits while it is, so it never competes with playback.
     */
    fun anyPlaying(): Boolean = synchronized(playing) { playing.isNotEmpty() }

    private fun playingNow(): Set<Int> = synchronized(playing) { playing.keys.toSet() }

    /** Deletes every cached video except [keepFileId]. See [WatchCacheRules.evictAllBut]. */
    suspend fun evictAllBut(context: Context, keepFileId: Int) {
        rules(context).evictAllBut(keepFileId)
    }

    /**
     * Every video file on this device that is neither a download nor a cached video we can name.
     *
     * Found by walking TDLib's own files directory rather than by asking TDLib, because TDLib
     * reports the total and the breakdown but not the individual files, and a total on its own is
     * something the viewer can do nothing with.
     *
     * @param knownPaths the local paths of everything already on the Downloads screen, which are
     *   asked of TDLib by the caller: only it knows which records are worth resolving.
     */
    fun strays(context: Context, knownPaths: Set<String>): List<WatchCacheRules.Stray> =
        rules(context).strays(knownPaths)

    /** The same, against a directory rather than a device, so the rule can be tested. */
    internal fun straysIn(root: java.io.File, knownPaths: Set<String>): List<WatchCacheRules.Stray> =
        WatchCacheRules.straysIn(root, knownPaths)

    /** Removes one stray from the disk. TDLib refetches it if the video is ever played again. */
    fun forget(context: Context, stray: WatchCacheRules.Stray): Boolean = rules(context).forget(stray)

    /**
     * Empties the cache: every video that is not a download, and every stray beside them.
     *
     * The one implementation of "clear the cached videos", used by both Settings rows that mean it.
     *
     * @return how many bytes went.
     */
    suspend fun clearAll(context: Context): Long = rules(context).clearAll()

    /**
     * Takes the videos nothing owns, without being asked.
     *
     * Runs where the ceiling trim runs, on launch and on the way out of a video, so a device does
     * not need the viewer to know about Settings and press Clear to get its space back.
     *
     * @return how many bytes went, which is worth logging and nothing else.
     */
    suspend fun sweep(context: Context): Long = rules(context).sweep()
}
