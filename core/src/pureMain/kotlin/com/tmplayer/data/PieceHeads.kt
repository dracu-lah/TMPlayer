package com.tmplayer.data

import com.tmplayer.platform.Background
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Whether a later "Name.part002.mkv" opens as a video container of its own, read once from the
 * file's first bytes and remembered: true is a whole video, false a byte piece of a cut one. Every
 * reader of [SplitPieces.wholeVideos] asks here, so lists, Home's cache and the players agree. A file
 * never read, or whose read failed, has no answer and joins by its name and size.
 *
 * A file is its message and size: the same post keeps its answer across restarts.
 */
object PieceHeads {

    private const val MAX = 2_000
    private const val MAX_TEXT = 100_000
    private const val PAGE_WAIT_MS = 1_500L
    private const val HEAD_MARK = 8
    private const val AGAIN = 20
    private val RETRY = 10.minutes

    private val answers = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val whole = MutableStateFlow<Set<String>>(emptySet())
    private val tried = MutableStateFlow<Map<String, TimeMark>>(emptyMap())
    private val reads = Semaphore(3)
    private val failed = MutableStateFlow<Map<String, Pair<MediaItem, suspend (MediaItem) -> ByteArray?>>>(emptyMap())

    /** The files found to be whole videos. A screen that draws an arrangement collects it: it changes only when a card does. */
    val wholeParts: StateFlow<Set<String>> = whole.asStateFlow()

    /** Every answer, for the disk. */
    val state: StateFlow<Map<String, Boolean>> = answers.asStateFlow()

    private fun key(item: MediaItem) = "${item.chatId}:${item.messageId}:${item.sizeBytes}"

    fun answer(item: MediaItem): Boolean? = answers.value[key(item)]

    /**
     * Reads, through [head], one later part of each upload in [items] that has no answer yet, a few at
     * a time. Waits a moment for them, then leaves the rest to finish on their own: a slow
     * connection holds up a page once at most, and a read that failed is not asked again for a while, or until [lineBack].
     */
    suspend fun ask(items: List<MediaItem>, waitMs: Long = PAGE_WAIT_MS, head: suspend (MediaItem) -> ByteArray?) {
        val jobs = items.filter { SplitPieces.namedAsPartVideo(it) }
            .groupBy { it.chatId to it.splitPiece?.key }.values
            // Two uploads cut to one name are two sets, each with a head of its own.
            .flatMap { SplitPieces.uploads(it) }
            .map { upload -> upload.filter { it.durationSec <= 0 && (it.splitPiece?.number ?: 0) > 1 } }
            .filter { set -> set.none { answer(it) != null } }
            .mapNotNull { set -> set.minByOrNull { it.splitPiece?.number ?: 0 } }
            .filter { claim(key(it)) }
            .map { item -> Background.scope.launch { read(item, head) } }
        if (jobs.isNotEmpty()) withTimeoutOrNull(waitMs) { jobs.joinAll() }
    }

    private suspend fun read(item: MediaItem, head: suspend (MediaItem) -> ByteArray?) {
        val bytes = reads.withPermit { runCatchingCancellable { head(item) }.getOrNull() }
        // Too few bytes to hold either mark say nothing.
        if (bytes != null && bytes.size >= HEAD_MARK) {
            put(key(item), ArchiveSniff.videoHead(bytes))
        } else {
            failed.update { bounded(it + (key(item) to (item to head))) }
        }
    }

    /** The line is back: the latest reads that failed are asked again, one at a time. */
    fun lineBack(): Job? {
        val again = failed.getAndUpdate { emptyMap() }.values.toList().takeLast(AGAIN)
        if (again.isEmpty()) return null
        return Background.scope.launch {
            for ((item, head) in again) if (answer(item) == null) read(item, head)
        }
    }

    private fun claim(key: String): Boolean {
        val before = tried.getAndUpdate { held ->
            if (held[key]?.let { it.elapsedNow() < RETRY } == true) held else bounded(held + (key to TimeSource.Monotonic.markNow()))
        }
        return before[key]?.let { it.elapsedNow() < RETRY } != true
    }

    private fun put(key: String, isWhole: Boolean) {
        answers.update { bounded(it + (key to isWhole)) }
        if (isWhole) whole.update { it + key }
    }

    /** The newest [MAX] of [map], which keeps the order its keys were added in. */
    private fun <V> bounded(map: Map<String, V>): Map<String, V> =
        if (map.size <= MAX) map else map.entries.drop(map.size - MAX).associate { it.key to it.value }

    fun encode(all: Map<String, Boolean> = answers.value): String =
        all.entries.joinToString("\n") { "${it.key} ${if (it.value) 1 else 0}" }

    /** What [encode] wrote; any line that is not one is skipped, and an absurd file says nothing. */
    fun decode(text: String): Map<String, Boolean> {
        if (text.length > MAX_TEXT) return emptyMap()
        val out = LinkedHashMap<String, Boolean>()
        for (line in text.lineSequence()) {
            val match = LINE.matchEntire(line) ?: continue
            out[match.groupValues[1]] = match.groupValues[2] == "1"
        }
        return bounded(out)
    }

    /** Takes what a file held, under anything read since the start. */
    fun restore(text: String) {
        val read = decode(text)
        answers.update { bounded(read + it) }
        whole.update { held -> held + read.filterValues { it }.keys }
    }

    fun clear() {
        answers.value = emptyMap()
        whole.value = emptySet()
        tried.value = emptyMap()
        failed.value = emptyMap()
    }

    private val LINE = Regex("""(-?\d{1,19}:\d{1,19}:\d{1,19}) ([01])""")
}
