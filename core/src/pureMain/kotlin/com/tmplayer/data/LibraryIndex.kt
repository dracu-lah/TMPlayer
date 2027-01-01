package com.tmplayer.data

import com.tmplayer.online.GenreBook
import com.tmplayer.online.MetaKeep
import com.tmplayer.online.validDay
import com.tmplayer.platform.PlainLock
import com.tmplayer.platform.nowMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * The open profile's videos, as far as the app has listed them, kept on the device for browsing
 * across chats by type, length, language, year, unwatched and genre.
 *
 * It is filled from the pages the app reads anyway ([com.tmplayer.online.KnownMedia.note]); nothing
 * is ever fetched or scanned for it. The entries cannot be read but through [query] and [results],
 * which apply the kids lock and the added chats as they are at that moment, and answer with nothing
 * while either is still unread for the open profile. A screen that keeps a card up asks [shows] again as it draws.
 *
 * On the JVM `LibraryIndexDisk` keeps it between launches; the browser holds one session's.
 */
object LibraryIndex {
    /** The most videos kept, the newest by upload. */
    const val MAX = 20_000

    /** The same on a television with little memory. */
    const val MAX_WEAK_TV = 5_000

    /** Listed videos waiting to be read into entries; past this [note] reads them itself. */
    private const val PENDING_MAX = 2_000

    private const val SHOW_KEY_MAX = 80

    /** The longest name kept: longer than any release name, and it bounds the file. */
    internal const val NAME_MAX = 160

    /** The most cards [search] answers with. */
    const val SEARCH_HITS = 200

    /** How often a long read over the entries looks whether it was cancelled. */
    private const val YIELD_EVERY = 500

    private val lock = PlainLock()
    private val entries = HashMap<String, LibraryEntry>()
    private val pending = ArrayList<MediaItem>()

    /** Deleted before the kept file was read, so the read does not bring them back. */
    private val gone = HashSet<String>()

    /** The same for whole chats left before the kept file was read. */
    private val goneChats = HashSet<Long>()

    private var owner = AccountStamp(0L, null)
    private var epoch = 0L
    private var read = false
    /** Genres of a file not read yet are not to be taken from it ([purgeGenres]). */
    private var dropKeptGenres = false
    private var truncated = false

    var limit: Int = MAX
        set(value) {
            field = value.coerceIn(1, MAX)
        }

    /** Reads the kept file in, once per profile; set by the platform's disk, null in the browser. */
    internal var loader: (suspend () -> Unit)? = null

    /** False in the Google Play build ([com.tmplayer.data] `PlayPolicy`): no genre is kept, answered or asked for. */
    var genresAllowed: Boolean = true
        set(value) {
            field = value
            changed()
        }

    /**
     * False while Posters and details is off: no genre is kept or answered, and those it brought are
     * dropped from the file at the next read.
     */
    var genresOn: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) lock.locked {
                drain()
                stripGenres()
            }
            changed()
        }

    private val genres: Boolean get() = genresAllowed && genresOn

    private val changes = MutableStateFlow(0)

    /** Goes up whenever what [query] would answer may have changed, the gates aside. */
    val version: StateFlow<Int> get() = changes

    private val removed = MutableStateFlow(0)

    /** Goes up when a video or a chat is taken out, which the file must hear of at once. */
    val removals: StateFlow<Int> get() = removed

    /**
     * Videos a page listed. [stamp] is the profile the page was asked for: an answer arriving after
     * a switch is dropped. Cheap: the names are read later, off the caller's thread.
     */
    fun note(list: Collection<MediaItem>, stamp: AccountStamp? = null) {
        if (list.isEmpty()) return
        val taken = lock.locked {
            if (stamp != null && stamp != owner) return@locked false
            pending.addAll(list)
            if (pending.size > PENDING_MAX) drain()
            true
        }
        if (taken) changed()
    }

    /** Messages Telegram says are deleted. */
    fun remove(chatId: Long, messageIds: Collection<Long>) {
        if (messageIds.isEmpty()) return
        val dropped = lock.locked {
            drain()
            var any = !read
            for (messageId in messageIds) {
                val id = "$chatId:$messageId"
                if (entries.remove(id) != null) any = true
                if (!read) gone.add(id)
            }
            any
        }
        changed()
        if (dropped) removed.update { it + 1 }
    }

    /** A chat the account left: nothing of it is kept. [stamp] is the profile that left it. */
    fun removeChat(chatId: Long, stamp: AccountStamp? = null) {
        var dropped = false
        val taken = lock.locked {
            if (stamp != null && stamp != owner) return@locked false
            drain()
            dropped = entries.values.removeAll { it.chatId == chatId } || !read
            if (!read) goneChats.add(chatId)
            true
        }
        if (taken) changed()
        if (dropped) removed.update { it + 1 }
    }

    /** The chats videos are held of. */
    internal fun chatIds(): Set<Long> = lock.locked {
        drain()
        entries.values.mapTo(HashSet()) { it.chatId }
    }

    /** Genre bits by [LibraryEntry.id], learnt [at] epoch seconds. An id not held is skipped. */
    fun setGenres(bits: Map<String, Long>, at: Int) {
        if (!genres) return
        val any = lock.locked {
            drain()
            var changed = false
            for ((id, mask) in bits) {
                val entry = entries[id] ?: continue
                // The same answer again only moves its date, at most once a day.
                if (entry.genres == GenreBook.clean(mask) && entry.genresAt != 0 && at - entry.genresAt < MetaKeep.DAY_MS / 1000) continue
                entries[id] = entry.copy(genres = GenreBook.clean(mask), genresAt = at)
                changed = true
            }
            changed
        }
        if (any) changed()
    }

    /**
     * The release days of the video [id], learnt [at] epoch seconds: [released] the title's or its
     * season's, [aired] the episode's own. A null keeps what is held unless [replaces]. Kept and
     * dropped as genres are.
     */
    fun setReleased(id: String, released: Int?, aired: Int?, at: Int, replaces: Boolean = false) {
        if (!genres) return
        val any = lock.locked {
            drain()
            val entry = entries[id] ?: return@locked false
            val title = if (replaces) released else released ?: entry.released
            val own = if (replaces) aired else aired ?: entry.aired
            val stamp = if (title == null && own == null) 0 else at
            // The same answer again only moves its date, at most once a day.
            if (title == entry.released && own == entry.aired &&
                (stamp == 0 || entry.releasedAt != 0 && at - entry.releasedAt < MetaKeep.DAY_MS / 1000)
            ) return@locked false
            entries[id] = entry.copy(released = title, aired = own, releasedAt = stamp)
            true
        }
        if (any) changed()
    }

    /** Drops the genres and release days, the kept file's too, read or not yet. */
    fun purgeGenres() {
        lock.locked {
            drain()
            stripGenres()
            if (!read) dropKeptGenres = true
        }
        // A removal is saved at once, which reads the file first and writes it without them.
        removed.update { it + 1 }
        changed()
    }

    private fun stripGenres() {
        for (entry in entries.entries) {
            if (entry.value.genresAt != 0 || entry.value.releasedAt != 0) entry.setValue(entry.value.withoutAnswers())
        }
    }

    private fun LibraryEntry.withoutAnswers() = copy(genres = 0, genresAt = 0, released = null, aired = null, releasedAt = 0)

    /** How many videos are held, matched by an online answer, with a release day and with a year, for the log. */
    internal fun shares(): String = lock.locked {
        drain()
        val all = entries.values
        "videos ${all.size}, matched ${all.count { it.genresAt != 0 || it.releasedAt != 0 }}, " +
            "with day ${all.count { it.released != null || it.aired != null }}, with year ${all.count { it.year > 0 }}"
    }

    /** Whether a card of [chatId] may still be drawn: ask as it is drawn, the lock can go on over it. */
    fun shows(chatId: Long): Boolean = gatesRead(owner()) && KidsLock.allows(gate(), chatId)

    /** The one way to read the index. Never call it before Home's first frame: it may read the file. */
    suspend fun query(query: LibraryQuery): LibraryResult = gated(LibraryResult.NONE) { held, allowed, cut ->
        LibraryFilter.run(held, if (genres) query else query.copy(genre = null), allowed, cut)
    }

    /**
     * The New releases row ([Releases]) over [chatIds], the chats Recently added reads, under the
     * same gates as [query]. [done] is what was watched or stands in Continue watching; [minBytes]
     * and [maxBytes] the size setting. The same rule about Home's first frame.
     */
    suspend fun releases(
        chatIds: Set<Long>,
        done: Set<String> = emptySet(),
        minBytes: Long = SizeFilter.FLOOR,
        maxBytes: Long = SizeFilter.CEILING,
        limit: Int = Releases.LIMIT,
        today: Int = today(),
    ): List<NewRelease> = gated(emptyList()) { held, allowed, _ ->
        val shown = held.filter { KidsLock.allows(allowed, it.chatId) }
        Releases.cards(shown, today, chatIds, done, VideoCorrections.current, { SizeFilter.passes(it, minBytes, maxBytes) }, limit)
    }

    /** The release date of each video that has one, by [LibraryEntry.id], for [VideoSort.Released]. Gated as [query]. */
    suspend fun releaseDates(today: Int = today()): Map<String, ReleaseDate> = gated(emptyMap()) { held, allowed, _ ->
        Releases.dates(held.filter { !it.sensitive && KidsLock.allows(allowed, it.chatId) }, today, VideoCorrections.current)
    }

    /**
     * The shows of [chatIds] with an upload in the past [recentDays] days, each with every episode
     * held, the latest upload's first: whose episode dates may be asked. Gated as [releases].
     */
    suspend fun recentShows(chatIds: Set<Long>, recentDays: Int, today: Int = today()): List<List<LibraryEntry>> =
        gated(emptyList()) { held, allowed, _ ->
            val since = (today - recentDays).toLong() * (MetaKeep.DAY_MS / 1000)
            held.filter { !it.sensitive && it.showKey.isNotEmpty() && it.chatId in chatIds && KidsLock.allows(allowed, it.chatId) }
                .groupBy { it.showKey }.values
                .filter { files -> files.any { it.date >= since } }
                .sortedByDescending { files -> files.maxOf { it.date } }
        }

    private fun today(): Int = (nowMillis() / MetaKeep.DAY_MS).toInt()

    /**
     * [work] over every entry held, as the viewer files it and without the answers that are not
     * kept, with the gate to apply; [none] where nothing may be answered.
     */
    private suspend fun <T> gated(none: T, work: (held: List<LibraryEntry>, allowed: Set<Long>?, cut: Boolean) -> T): T {
        loader?.invoke()
        ChatGate.awaitBrowsing()
        return withContext(Dispatchers.Default) {
            // A lock or a switch that lands while filtering makes the answer stale: filtered again.
            repeat(3) {
                val whose = owner()
                if (!gatesRead(whose)) return@withContext none
                val allowed = gate()
                var at = 0L
                var cut = false
                val held = lock.locked {
                    drain()
                    at = epoch
                    cut = truncated
                    entries.values.toList()
                }
                val named = renamed(held, VideoCorrections.current)
                val answered = if (genres) named
                else named.map { if (it.genres == 0L && it.releasedAt == 0) it else it.withoutAnswers() }
                val result = work(answered, allowed, cut)
                if (gatesRead(whose) && allowed == gate() && at == epoch()) return@withContext result
            }
            none
        }
    }

    /**
     * The genres known in one chat, for its Sort and filter: how many of its videos are held, and
     * the genre bits by [LibraryEntry.id] of those that have any. Nothing while the chat may not be
     * shown or genres are not kept.
     */
    suspend fun chatGenres(chatId: Long): Pair<Int, Map<String, Long>> {
        loader?.invoke()
        ChatGate.awaitBrowsing()
        return withContext(Dispatchers.Default) {
            if (!genres || !shows(chatId)) return@withContext 0 to emptyMap<String, Long>()
            val held = lock.locked {
                drain()
                entries.values.filter { it.chatId == chatId }
            }
            held.size to held.filter { it.genres != 0L }.associate { it.id to it.genres }
        }
    }

    /**
     * Kept videos whose names, or the viewer's own title for them, answer [query]: the best matches
     * first, then the newest, at most [SEARCH_HITS]. The same gates as [query]; [wholeAccount] is
     * the one-off search of every chat, under the kids lock alone. Ids in [except] are left out.
     */
    suspend fun search(query: SearchQuery, wholeAccount: Boolean = false, except: Set<String> = emptySet()): List<MediaItem> {
        if (query.isEmpty) return emptyList()
        val prepared = query.prepared
        if (!query.filterOnly && prepared.words.isEmpty()) return emptyList()
        loader?.invoke()
        ChatGate.awaitBrowsing()
        return withContext(Dispatchers.Default) {
            val whose = owner()
            if (!gatesRead(whose)) return@withContext emptyList()
            fun gateNow() = if (wholeAccount) ChatGate.allowed.value else gate()
            val allowed = gateNow()
            var at = 0L
            val held = lock.locked {
                drain()
                at = epoch
                entries.values.toList()
            }
            val corrections = VideoCorrections.current
            val found = ArrayList<Pair<Int, LibraryEntry>>()
            var read = 0
            for (entry in held) {
                if (++read % YIELD_EVERY == 0) ensureActive()
                if (entry.name.isEmpty() || entry.id in except || !KidsLock.allows(allowed, entry.chatId)) continue
                var score = Fuzzy.score(entry.folded, prepared)
                corrections[entry.id]?.title?.let { score = maxOf(score, Fuzzy.score(Fuzzy.fold(it), prepared)) }
                // The first part of a cut video is kept, not the set: alone it would not be the video.
                if (score > 0 && !SplitPieces.neverPlaysAlone(entry.name)) found.add(score to entry)
            }
            // A lock or a switch that landed while reading: nothing, and the next letter asks again.
            if (!gatesRead(whose) || allowed != gateNow() || at != epoch()) return@withContext emptyList()
            found.sortWith(compareByDescending<Pair<Int, LibraryEntry>> { it.first }.thenByDescending { it.second.date })
            found.take(SEARCH_HITS).map { it.second.asItem() }
        }
    }

    /** Reads the kept file and folds its names, so the first letter typed finds them already read. */
    suspend fun warmSearch() {
        loader?.invoke()
        withContext(Dispatchers.Default) {
            val held = lock.locked {
                drain()
                entries.values.toList()
            }
            var read = 0
            for (entry in held) {
                if (++read % YIELD_EVERY == 0) ensureActive()
                entry.folded
            }
        }
    }

    /** [query], answered again after every change of the index, the kids lock or the added chats. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun results(query: LibraryQuery): Flow<LibraryResult> =
        combine<Any?, List<Any?>>(
            changes,
            ChatGate.allowed,
            ChatGate.loaded,
            ChatGate.readFor,
            AddedChats.ids,
            AddedChats.loaded,
            AddedChats.readFor,
            VideoCorrections.state,
        ) { it.toList() }.mapLatest { query(query) }.distinctUntilChanged()

    /**
     * Whether the entries of [whose] may be answered: its profile is still the open one, and both
     * gates hold that profile's own values. The stamp moves before [switchTo] and before the
     * stores are read again, so until then nothing is answered.
     */
    private fun gatesRead(whose: AccountStamp): Boolean =
        whose == ProfileTurn.now && ChatGate.loaded.value && AddedChats.loaded.value &&
            ChatGate.readFor.value == whose && AddedChats.readFor.value == whose

    /**
     * [held] filed under the title the viewer gave ([VideoCorrection.title]), as a chat's shelf
     * reads it. Laid over each answer and never stored, so undoing a rename goes back to the name.
     */
    private fun renamed(held: List<LibraryEntry>, corrections: Map<String, VideoCorrection>): List<LibraryEntry> =
        if (corrections.isEmpty()) held
        else held.map { entry -> corrections[entry.id]?.title?.let { entry.filedAs(MediaName.parse(it)) } ?: entry }

    /** The [LibraryEntry.showKey] a video named [name] is filed under; empty for one that is no episode. */
    fun showKeyOf(name: ParsedName): String =
        if (name.episode == null) "" else SeriesShelf.foldAccents(name.titleKey).take(SHOW_KEY_MAX)

    private fun LibraryEntry.filedAs(name: ParsedName): LibraryEntry {
        val number = name.episode
        val show = showKeyOf(name)
        return copy(
            showKey = show,
            season = if (show.isEmpty()) 0 else name.season ?: 1,
            episode = if (show.isEmpty()) 0 else number ?: 0,
            year = name.year ?: 0,
        )
    }

    private fun gate(): Set<Long>? = AddedChats.gate(ChatGate.allowed.value, AddedChats.ids.value)

    /** Another profile opened: nothing of the last one's stays in memory. */
    internal fun switchTo(stamp: AccountStamp) {
        val moved = lock.locked {
            if (owner == stamp) return@locked false
            owner = stamp
            reset()
            true
        }
        if (moved) changed()
    }

    /** An empty index for [stamp] that reads no file: for tests outside this module. */
    fun resetForTest(stamp: AccountStamp) {
        switchTo(stamp)
        clear()
        loader = null
    }

    /** Sign out. */
    internal fun clear() {
        lock.locked { reset() }
        changed()
    }

    internal fun epoch(): Long = lock.locked { epoch }

    /** The profile the entries are. */
    internal fun owner(): AccountStamp = lock.locked { owner }

    /** [owner] and [epoch], taken together. */
    internal fun turn(): Pair<AccountStamp, Long> = lock.locked { owner to epoch }

    internal fun isRead(): Boolean = lock.locked { read }

    /** The kept file, read while the profile was at [at]; what was listed since wins over it. */
    internal fun load(at: Long, kept: LibraryFile?) {
        lock.locked {
            if (at != epoch || read) return@locked
            drain()
            val oldest = nowMillis() / 1000 - MetaKeep.MAX_TTL_MS / 1000
            kept?.entries?.forEach { stored ->
                val entry = decadeRead(stored)
                // A genre or a release day is an online answer: kept no longer than the answers themselves.
                var old = if (entry.genresAt != 0 && (dropKeptGenres || entry.genresAt < oldest)) entry.copy(genres = 0, genresAt = 0) else entry
                if (old.releasedAt != 0 && (dropKeptGenres || old.releasedAt < oldest)) old = old.copy(released = null, aired = null, releasedAt = 0)
                if (old.id in gone || old.chatId in goneChats) return@forEach
                val now = entries[old.id]
                if (now == null) entries[old.id] = old
                else {
                    var merged: LibraryEntry = now
                    if (merged.genresAt == 0) merged = merged.copy(genres = old.genres, genresAt = old.genresAt)
                    if (merged.releasedAt == 0) merged = merged.copy(released = old.released, aired = old.aired, releasedAt = old.releasedAt)
                    entries[old.id] = merged
                }
            }
            truncated = truncated || kept?.truncated == true
            trim()
            gone.clear()
            goneChats.clear()
            read = true
            dropKeptGenres = false
            if (!genres) stripGenres()
        }
    }

    /**
     * A row filed before a decade ("1970s") stayed in a title has that decade as its year and its
     * show under the cut title. Its stored name says better, with nothing asked of Telegram. The
     * caption is not kept, so only what the cut explains changes, and only such a name is parsed.
     */
    private fun decadeRead(row: LibraryEntry): LibraryEntry {
        if (row.year == 0 || row.year % 10 != 0) return row
        val year = row.year.toString()
        val at = row.name.indexOf(year)
        val after = if (at < 0) null else row.name.getOrNull(at + year.length)
        if (after == null || !(after.isLetter() || after in "'\u2019-")) return row
        val name = MediaName.parse(row.name)
        if (name.year == row.year) return row
        val show = showKeyOf(name)
        val cut = row.showKey.isNotEmpty() && show.startsWith(row.showKey + " ")
        return row.copy(year = name.year ?: 0, showKey = if (cut) show else row.showKey)
    }

    /** What to write, whose it is, and the [epoch] it belongs to. */
    internal fun snapshot(): LibrarySnapshot = lock.locked {
        drain()
        LibrarySnapshot(owner, epoch, LibraryFile(entries.values.toList(), truncated))
    }

    private fun reset() {
        entries.clear()
        pending.clear()
        gone.clear()
        goneChats.clear()
        read = false
        dropKeptGenres = false
        truncated = false
        epoch++
    }

    private fun changed() = changes.update { it + 1 }

    private fun drain() {
        if (pending.isEmpty()) return
        for (item in pending) {
            // A later piece of a video cut into byte pieces is not a video of its own.
            if ((item.splitPiece?.number ?: 1) > 1 || item.messageId <= 0L) continue
            val id = item.id
            val old = entries[id]
            entries[id] = entryOf(item).let {
                if (old == null) it
                else it.copy(genres = old.genres, genresAt = old.genresAt, released = old.released, aired = old.aired, releasedAt = old.releasedAt)
            }
            gone.remove(id)
        }
        pending.clear()
        trim()
    }

    private fun trim() {
        if (entries.size <= limit) return
        val newest = entries.values.sortedWith(compareByDescending<LibraryEntry> { it.date }.thenByDescending { it.messageId })
        for (old in newest.drop(limit)) entries.remove(old.id)
        truncated = true
    }

    /** A name as it is kept and written: one line of the file, and not longer than [NAME_MAX]. */
    internal fun keptName(text: String): String {
        val cut = text.take(NAME_MAX).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        return if (cut.none { it < ' ' }) cut else buildString { for (c in cut) append(if (c < ' ') ' ' else c) }
    }

    internal fun entryOf(item: MediaItem): LibraryEntry {
        val name = keptName(item.fileName.ifBlank { item.title })
        return LibraryEntry(
            chatId = item.chatId,
            messageId = item.messageId,
            showKey = "",
            season = 0,
            episode = 0,
            lengthSec = item.durationSec.coerceAtLeast(0),
            date = item.date,
            year = 0,
            languages = item.traits.languages,
            sensitive = item.sensitive,
            name = name,
            title = keptName(item.title).takeIf { it != name }.orEmpty(),
            sizeBytes = item.sizeBytes.coerceAtLeast(0),
        ).filedAs(item.parsedName)
    }
}

internal data class LibrarySnapshot(val owner: AccountStamp, val epoch: Long, val file: LibraryFile)

/** The index as it is kept. */
internal data class LibraryFile(val entries: List<LibraryEntry>, val truncated: Boolean)

/**
 * The index as text: a header with the version and the count, one line per video, an end line.
 * Anything that is not exactly that (cut, garbage, a newer version) reads as null, and the file
 * is dropped and filled again as pages are read.
 */
internal object LibraryCodec {
    private const val MAGIC = "TMLI"
    private const val VERSION = 3
    private const val END = "end"
    private const val FIELDS = 18

    /** Version 2 kept no release days. */
    private const val FIELDS_2 = 15

    /** Version 1 kept no names or sizes; its videos are named as they are listed again. */
    private const val FIELDS_1 = 12

    fun encode(file: LibraryFile): String = buildString { encodeTo(file) { append(it) } }

    /** [encode], handed to [write] one line at a time, so a large index is never one large string. */
    fun encodeTo(file: LibraryFile, write: (String) -> Unit) {
        write("$MAGIC\t$VERSION\t${file.entries.size}\t${if (file.truncated) 1 else 0}\n")
        val line = StringBuilder()
        for (e in file.entries) {
            line.clear()
            line.append(e.chatId).append('\t').append(e.messageId).append('\t').append(e.season).append('\t')
            line.append(e.episode).append('\t').append(e.lengthSec).append('\t').append(e.date).append('\t')
            line.append(e.year).append('\t').append(e.languages.joinToString(",")).append('\t')
            line.append(if (e.sensitive) 1 else 0).append('\t').append(e.genres).append('\t').append(e.genresAt).append('\t')
            for (c in e.showKey) line.append(if (c < ' ') ' ' else c)
            line.append('\t').append(e.name).append('\t').append(e.title).append('\t').append(e.sizeBytes).append('\t')
            line.append(e.released ?: "").append('\t').append(e.aired ?: "").append('\t').append(e.releasedAt).append('\n')
            write(line.toString())
        }
        write("$END\n")
    }

    fun decode(text: String): LibraryFile? = decode(text.splitToSequence('\n'))

    fun decode(source: Sequence<String>): LibraryFile? {
        val lines = source.iterator()
        if (!lines.hasNext()) return null
        val head = lines.next().split('\t')
        if (head.size != 4 || head[0] != MAGIC) return null
        val fields = when (head[1].toIntOrNull()) {
            VERSION -> FIELDS
            2 -> FIELDS_2
            1 -> FIELDS_1
            else -> return null
        }
        val count = head[2].toIntOrNull() ?: return null
        if (count !in 0..LibraryIndex.MAX) return null
        val entries = ArrayList<LibraryEntry>(count)
        repeat(count) {
            if (!lines.hasNext()) return null
            entries.add(entry(lines.next(), fields) ?: return null)
        }
        if (!lines.hasNext() || lines.next() != END) return null
        return LibraryFile(entries, head[3] == "1")
    }

    private fun entry(line: String, fields: Int): LibraryEntry? {
        val f = line.split('\t', limit = fields)
        if (f.size != fields) return null
        return LibraryEntry(
            chatId = f[0].toLongOrNull() ?: return null,
            messageId = f[1].toLongOrNull() ?: return null,
            season = f[2].toIntOrNull() ?: return null,
            episode = f[3].toIntOrNull() ?: return null,
            lengthSec = f[4].toIntOrNull() ?: return null,
            date = f[5].toIntOrNull() ?: return null,
            year = f[6].toIntOrNull() ?: return null,
            languages = if (f[7].isEmpty()) emptyList() else f[7].split(','),
            sensitive = when (f[8]) {
                "0" -> false
                "1" -> true
                else -> return null
            },
            genres = GenreBook.clean(f[9].toLongOrNull() ?: 0L),
            genresAt = f[10].toIntOrNull() ?: 0,
            showKey = f[11],
            name = if (fields > FIELDS_1) LibraryIndex.keptName(f[12]) else "",
            title = if (fields > FIELDS_1) LibraryIndex.keptName(f[13]) else "",
            sizeBytes = if (fields > FIELDS_1) f[14].toLongOrNull()?.coerceAtLeast(0) ?: return null else 0,
            // A day that is not one reads as none; the rest of the video stands.
            released = if (fields == FIELDS) f[15].toIntOrNull()?.let(::validDay) else null,
            aired = if (fields == FIELDS) f[16].toIntOrNull()?.let(::validDay) else null,
            releasedAt = if (fields == FIELDS) f[17].toIntOrNull() ?: 0 else 0,
        )
    }
}
