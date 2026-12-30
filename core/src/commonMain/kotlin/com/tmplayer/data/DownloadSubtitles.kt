package com.tmplayer.data

import com.tmplayer.online.FileSubtitlePicks
import com.tmplayer.online.SubtitlePickKeys
import com.tmplayer.platform.JobFailures
import com.tmplayer.player.ChatSubtitles
import com.tmplayer.player.SubtitlePlan
import com.tmplayer.player.SubtitleMode
import com.tmplayer.player.TrackLanguages
import com.tmplayer.player.TrackPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * A downloaded video brings its chat subtitle along, so it is there offline too.
 *
 * Follows the list of downloads instead of the downloader, so every way a video arrives or goes is
 * seen: a new one gets the subtitle the viewer picked for it, else the best file posted beside it
 * in the viewer's subtitle language, kept in [FileSubtitlePicks] and held by the download; a removed
 * one lets go of it. A fetch that fails is tried again later and never touches the download.
 * Downloads made before this existed are left as they are.
 */
class DownloadSubtitles(
    private val picks: FileSubtitlePicks,
    private val records: suspend () -> List<ResumeRecord>,
    private val preferences: suspend () -> TrackPreferences,
    private val uiLanguage: () -> String,
    /** Whether an online subtitle, or Off, is remembered under these keys: then nothing is fetched. */
    private val online: (List<String>) -> Boolean = { false },
    private val calls: ChatSubtitleCalls = LiveChatSubtitleCalls,
    private val kids: suspend () -> Set<Long>? = { ChatGate.awaitReady() },
    private val stamp: () -> Any = { Accounts.stamp },
) {
    /** Runs for the life of the app: [history] is the list of downloads. */
    suspend fun follow(history: Flow<List<ResumeRecord>>) {
        history.map { list -> list.mapTo(HashSet()) { idOf(it) } }.distinctUntilChanged().collectLatest {
            var turn = 0
            while (true) {
                val left = try {
                    sweep()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    JobFailures.handle("downloadSubtitles", e)
                    true
                }
                if (!left) break
                delay(RETRY_MS[turn.coerceAtMost(RETRY_MS.lastIndex)])
                turn++
            }
        }
    }

    /** One pass over the downloads. True when a subtitle is still owed. */
    suspend fun sweep(): Boolean = withContext(Dispatchers.IO) {
        val account = stamp()
        val mark = picks.mark()
        val all = records()
        // A switch between the two would read one profile's downloads as another's.
        if (stamp() != account) return@withContext true
        picks.release(all.mapTo(HashSet()) { idOf(it) }, mark)
        val since = picks.since(mark)
        val done = picks.settled(mark)
        val owed = all.filter { it.chatId != 0L && it.messageId != 0L && it.updatedAt >= since && idOf(it) !in done }
        var left = false
        val finder = ChatSubtitleFinder(calls, kids)
        for (record in owed) {
            if (stamp() != account) return@withContext true
            if (!bring(record, finder, account, mark)) left = true
        }
        left
    }

    /** False when [record]'s subtitle has to be tried again. */
    private suspend fun bring(record: ResumeRecord, finder: ChatSubtitleFinder, account: Any, mark: FileSubtitlePicks.Mark): Boolean {
        val id = idOf(record)
        val keys = SubtitlePickKeys.of(record.toMediaItem())
        fun settled(): Boolean {
            picks.settle(id, keys, mark)
            return true
        }
        // The viewer's own choice, whatever it is: it is kept already, the download only holds it.
        if (picks.recall(keys) != null || online(keys)) return settled()
        val prefs = preferences()
        if (prefs.subtitlesOff || prefs.mode == SubtitleMode.OffUnlessChosen) return settled()
        val wanted = prefs.subtitleLanguages.ifEmpty { listOfNotNull(TrackLanguages.normalise(uiLanguage())) }
        val posted = calls.video(record.chatId, record.messageId) ?: return false
        var name = posted.fileName.ifBlank { record.fileName ?: record.title }
        val piece = SplitPieces.pieceOf(name)
        if (piece != null && piece.certain) {
            // One video cut in pieces has one subtitle, which goes with its first piece.
            if (piece.number > 1) return settled()
            name = piece.base
        }
        val found = finder.find(record.chatId, record.messageId, name, posted.caption, wanted)
        val hits = when (found) {
            is ChatSubtitleFound.Hits -> found.hits
            ChatSubtitleFound.None -> return settled()
            else -> return false
        }
        val fitting = hits.filter { fits(it, wanted) }.take(TRIES)
        for (hit in fitting) {
            val loaded = ChatSubtitleLoad.load(calls, record.chatId, hit, name, posted.caption, wanted.firstOrNull())
            if (stamp() != account) return false
            if (loaded is ChatSubtitleLoaded.Ready) {
                return picks.rememberDownload(
                    id,
                    keys.take(1),
                    hit.doc.fileName,
                    FileSubtitlePicks.ChatFile(record.chatId, hit.doc.messageId),
                    loaded.extension,
                    loaded.text,
                    mark,
                )
            }
            if ((loaded as ChatSubtitleLoaded.Refused).reason !in hopeless()) return false
        }
        return settled()
    }

    private fun fits(hit: ChatSubtitles.Hit, wanted: List<String>): Boolean {
        if (hit.forced || !hit.doc.canBeSaved) return false
        val language = hit.language
        // A file that says no language counts when the poster tied it to this video.
        return if (language != null) {
            wanted.any { TrackLanguages.same(it, language) }
        } else {
            hit.nameMatch == ChatSubtitles.NameMatch.Exact || hit.relation == ChatSubtitles.Relation.Album || hit.relation == ChatSubtitles.Relation.Reply
        }
    }

    /** Refusals another try would only repeat. */
    private fun hopeless(): Set<String> = com.tmplayer.i18n.L.let {
        setOf(it.tracksFileTooBig, it.tracksInChatGone, it.tracksFileVobsub, it.onlineNoticeUnreadable)
    }

    companion object {
        private const val TRIES = 3
        private val RETRY_MS = longArrayOf(60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L)

        fun idOf(record: ResumeRecord): String = "${record.chatId}:${record.messageId}"

        /**
         * Whether a subtitle a download brought ([FileSubtitlePicks.Pick.auto]) goes over the video:
         * the viewer's plan asks for one and the video has none of its own in that language. [name]
         * is the file's, [tracks] the languages of the video's subtitle tracks.
         */
        fun applies(plan: SubtitlePlan, audioLanguage: String?, tracks: List<String?>, name: String): Boolean {
            val language = ChatSubtitles.tagsOf(name).language
            fun has(wanted: List<String>): Boolean {
                val all = wanted + listOfNotNull(language)
                return tracks.any { track -> all.any { TrackLanguages.same(track, it) } }
            }
            return when (plan) {
                is SubtitlePlan.Off -> false
                is SubtitlePlan.On -> !has(plan.languages)
                SubtitlePlan.FileDefault -> if (language == null) tracks.isEmpty() else !has(emptyList())
                is SubtitlePlan.IfForeignAudio -> {
                    val audio = TrackLanguages.normalise(audioLanguage)
                    audio != null && audio !in plan.viewerLanguages && !has(plan.languages)
                }
            }
        }
    }
}
