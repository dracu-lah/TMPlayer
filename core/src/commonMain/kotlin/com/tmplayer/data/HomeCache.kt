package com.tmplayer.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64

/**
 * Home as it was last built, written to the disk in a versioned binary format (`TMHC`) so the next
 * cold start draws built [HomeRow]s on frame 1 with no placeholder strips or filename re-parsing,
 * and then brings them up to date quietly in the background.
 *
 * Both the already-built [HomeRow]s and the raw per-chat items ([Snapshot.loaded], [Snapshot.recent],
 * [Snapshot.partial], [Snapshot.art], [Snapshot.chats]) share a single deduplicated [MediaItem] pool
 * in the binary file, so storing built rows adds negligible size while letting safety rules
 * (kids lock, added chats, size limits, watched/continue changes) re-apply cleanly.
 *
 * TDLib's file ids are kept as they are for the video itself, and the player checks one against
 * the message's size before trusting it ([Td.fileIdFits]). The picture ids are kept only for the
 * client that wrote them ([sameClient], HX97): after a restart or a switch the same number names
 * another file. Telegram's stable id of each picture ([MediaItem.thumbnailKey]) is kept whoever
 * wrote it: it names a copy on the disk ([HomeThumbs]) that the first frame draws sharp.
 *
 * Written whole through a temporary file (a write cut short leaves the old file as it was), read
 * once per process, capped to what the first screen needs ([HomeCacheRules]), and tolerant of older
 * JSON files or corrupt/truncated bytes (falling back gracefully without crashing). Forgotten on
 * sign out ([clear]) and profile removal, scoped per profile via [Accounts.scopedFile].
 */
object HomeCache {

    /**
     * Where it lives; null (a test, a build that never set it) keeps nothing. Set once at start.
     * Each profile keeps its own copy beside it ([Accounts.scopedFile], HX88).
     */
    @Volatile
    var file: File? = null

    init {
        // A removed profile's copy goes with its folders (HX88): "" is the adopted profile's own name.
        Accounts.onPurge { folder ->
            val base = file ?: return@onPurge
            val doomed = Accounts.scopedFile(base, folder.ifEmpty { null })
            synchronized(this) {
                val _ = runCatching { doomed.delete() }
                val _ = runCatching { File(doomed.path + ".tmp").delete() }
                if (readFor?.folder == folder.ifEmpty { null }) readFor = null
            }
        }
    }

    /** What Home had, ready to draw on frame 1. */
    data class Snapshot(
        val loaded: Map<Long, List<MediaItem>>,
        val recent: List<MediaItem>?,
        val partial: Set<Long>,
        val art: Map<String, MediaItem>,
        /** When it was written, in milliseconds since the epoch. */
        val savedAt: Long,
        /**
         * Home's chats as they were picked, so Home draws its rows before the chat list has come
         * (HX8): an account with thousands of chats waited for its whole list first.
         */
        val chats: List<ChatSummary> = emptyList(),
        /**
         * The profile whose Home this is (HX88): the one open when the rows were gathered, which
         * the caller passes in. A snapshot of a profile no longer open is never written or kept.
         */
        val stamp: AccountStamp = Accounts.stamp,
        /** Already-built Home rows ready to render on frame 1 before live rebuilds run. */
        val rows: List<HomeRow> = emptyList(),
        /**
         * The keys of the carousel's pages ([FeaturedPick.key]) as last decided, so the next start
         * has them on its first frame: null is not known, empty is nothing to feature.
         */
        val heroKeys: List<String>? = null,
        /** Home's layout as last drawn ([HomeLayout.drawnOnly]), for the frames before Settings is read. */
        val layout: HomeLayout? = null,
        /** Card shape as Home was last drawn (true is Landscape), for the same frames: null is not known. */
        val cardsLandscape: Boolean? = null,
    ) {
        val isEmpty: Boolean get() = loaded.isEmpty() && recent == null && art.isEmpty() && rows.isEmpty()
    }

    @Volatile
    private var memory: Snapshot? = null

    /** The profile [memory] was read or written for; null before the first read. */
    @Volatile
    private var readFor: AccountStamp? = null

    /**
     * The last snapshot of the open profile, read off the disk the first time and from memory
     * after. Cheap to call from the main thread once [preload] has run; otherwise the first call
     * (and the first after a switch) reads the compact binary file.
     */
    fun load(): Snapshot? {
        if (readFor == Accounts.stamp) return memory
        synchronized(this) {
            val stamp = Accounts.stamp
            if (readFor == stamp) return memory
            val target = file?.let { Accounts.scopedFile(it, stamp) }
            val raw = runCatching {
                target?.takeIf { it.isFile && it.length() in 1..MAX_CACHE_BYTES.toLong() }?.readBytes()
            }.getOrNull()
            memory = raw?.let { runCatching { decode(it) }.getOrNull() }?.copy(stamp = stamp)
            readFor = stamp
            if (target != null) PerfLog.note(readLine(memory, raw, stamp))
            return memory
        }
    }

    /** What [load] found, for `adb logcat -s tm-perf`: once per process and profile. */
    private fun readLine(read: Snapshot?, raw: ByteArray?, stamp: AccountStamp): String {
        val profile = stamp.folder ?: "main"
        return when {
            raw == null -> "home snapshot read: none for profile $profile"
            read == null -> "home snapshot read: unreadable (${raw.size} bytes) for profile $profile"
            else -> "home snapshot read (${describe(read)}, saved ${(System.currentTimeMillis() - read.savedAt) / 1_000} s ago) for profile $profile"
        }
    }

    /** "7 chats, videos 12 12 8, recent 20, art 5, rows 9": each row's count in Home's order. */
    private fun describe(snapshot: Snapshot): String =
        "${snapshot.loaded.size} chats, videos ${snapshot.loaded.values.joinToString(" ") { it.size.toString() }.ifEmpty { "none" }}, " +
            "recent ${snapshot.recent?.size?.toString() ?: "none"}, art ${snapshot.art.size}, rows ${snapshot.rows.size}"

    /** Reads the file now, off the main thread, so Home's first frame finds it in memory. */
    fun preload() {
        load()
    }

    /**
     * Writes [whole] over the last one of its own profile in versioned binary format. Skipped when
     * nothing changed or nothing is left to draw once [HomeCacheRules.capped] has dropped the empty
     * rows, and dropped when its profile is no longer the open one: checked under the lock the
     * write holds, and the file is the snapshot's profile's, never the one open at the moment of writing.
     */
    fun save(whole: Snapshot) {
        val base = file ?: return
        val cappedItems = HomeCacheRules.capped(whole)
        val snapshot = capDrawn(capBuiltRows(cappedItems))
        if (snapshot.isEmpty) {
            PerfLog.note("home snapshot not saved: empty")
            return
        }
        val before = memory
        if (
            before != null &&
            before.stamp == snapshot.stamp &&
            before.loaded == snapshot.loaded &&
            before.recent == snapshot.recent &&
            before.partial == snapshot.partial &&
            before.art == snapshot.art &&
            before.chats == snapshot.chats &&
            before.rows == snapshot.rows &&
            before.heroKeys == snapshot.heroKeys &&
            before.layout == snapshot.layout &&
            before.cardsLandscape == snapshot.cardsLandscape
        ) {
            PerfLog.note("home snapshot not saved: unchanged")
            return
        }
        val encoded = runCatching { encodeBinary(snapshot) }.getOrElse {
            PerfLog.note("home snapshot not saved: ${if (it === CacheTooBig) "over the file's limits" else it::class.simpleName}")
            return
        }
        synchronized(this) {
            if (!snapshot.stamp.isCurrent) {
                PerfLog.note("home snapshot not saved: stale profile ${snapshot.stamp.folder ?: "main"}")
                return
            }
            memory = snapshot
            readFor = snapshot.stamp
            val target = Accounts.scopedFile(base, snapshot.stamp)
            val written = runCatching {
                target.parentFile?.mkdirs()
                val temp = File(target.parentFile, target.name + ".tmp")
                temp.writeBytes(encoded)
                temp.renameTo(target) || run {
                    val _ = target.delete()
                    temp.renameTo(target)
                }
            }
            if (!written.getOrDefault(false)) {
                PerfLog.note("home snapshot not saved: ${written.exceptionOrNull()?.javaClass?.simpleName ?: "rename failed"}")
                return
            }
        }
        PerfLog.note("home snapshot saved (${describe(snapshot)}, ${encoded.size / 1024} KiB)")
    }

    /** [Snapshot.heroKeys] and [Snapshot.layout] cut to what [decodeBinary] reads back. */
    private fun capDrawn(snapshot: Snapshot): Snapshot {
        fun fits(key: String) = key.length <= MAX_KEY_CHARS
        return snapshot.copy(
            heroKeys = snapshot.heroKeys?.filter(::fits)?.take(MAX_HERO_KEYS),
            layout = snapshot.layout?.let { layout ->
                layout.copy(
                    order = layout.order.filter(::fits).take(MAX_LIST_ITEMS),
                    off = layout.off.filter(::fits).take(MAX_LIST_ITEMS).toSet(),
                )
            },
        )
    }

    private fun capBuiltRows(snapshot: Snapshot): Snapshot {
        if (snapshot.rows.isEmpty()) return snapshot
        // Unwatched is read from the library after Home is up, never drawn from the last session.
        val kept = snapshot.rows
            .mapNotNull(::writable)
            .filter { it !is HomeRow.Unwatched && it.hasContent() }
            .take(MAX_BUILT_ROWS)
            .map { row ->
                when (row) {
                    is HomeRow.Continue -> if (row.more.size > HomeCacheRules.WHOLE_ROW_CARDS) {
                        row.copy(more = row.more.take(HomeCacheRules.WHOLE_ROW_CARDS))
                    } else {
                        row
                    }
                    is HomeRow.Chat -> if (row.more.size > HomeCacheRules.WHOLE_ROW_CARDS) {
                        row.copy(more = row.more.take(HomeCacheRules.WHOLE_ROW_CARDS))
                    } else {
                        row
                    }
                    is HomeRow.WatchLater -> if (row.more.size > HomeCacheRules.WHOLE_ROW_CARDS) {
                        row.copy(more = row.more.take(HomeCacheRules.WHOLE_ROW_CARDS))
                    } else {
                        row
                    }
                    is HomeRow.Listed, is HomeRow.MyChannels, is HomeRow.Folders -> row
                    is HomeRow.NewEpisodes -> row
                    is HomeRow.Unwatched -> row
                    is HomeRow.Releases -> row.copy(chatIds = row.chatIds.take(MAX_LIST_ITEMS))
                    is HomeRow.FolderVideos -> row.copy(
                        chatIds = row.chatIds.take(MAX_LIST_ITEMS),
                        more = row.more.take(HomeCacheRules.WHOLE_ROW_CARDS),
                    )
                    is HomeRow.Recent -> if (row.chatIds.size > MAX_LIST_ITEMS) {
                        row.copy(chatIds = row.chatIds.take(MAX_LIST_ITEMS))
                    } else {
                        row
                    }
                }
            }
        return if (kept == snapshot.rows) snapshot else snapshot.copy(rows = kept)
    }

    /**
     * [row] as it may be written: New releases never keeps a card that is 18+ or in a chat the kids
     * lock holds now, since the next start may not be allowed to show it.
     */
    private fun writable(row: HomeRow): HomeRow? {
        if (row !is HomeRow.Releases) return row
        val allowed = ChatGate.allowed.value
        val entries = row.entries.filter { entry -> HomeRows.filesOf(entry).all { !it.sensitive && KidsLock.allows(allowed, it.chatId) } }
        return when {
            entries.isEmpty() -> null
            entries.size == row.entries.size -> row
            else -> row.copy(entries = entries)
        }
    }

    /** Drops what was read, so the next [load] reads the file again: a new process, in a test. */
    fun clearMemoryForTest() {
        synchronized(this) {
            memory = null
            readFor = null
        }
    }

    /** Forgets the open profile's, on the disk and in memory, and its kept thumbnails ([HomeThumbs]): for sign out. */
    fun clear() {
        val stamp = Accounts.stamp
        val _ = synchronized(this) {
            memory = null
            readFor = stamp
            runCatching { file?.let { Accounts.scopedFile(it, stamp) }?.delete() }
        }
        HomeThumbs.clear(stamp.folder)
        val _ = runCatching { PreviewStore.clear(stamp.folder) }
    }

    // ---- binary format (TMHC v3) --------------------------------------------------------------

    private const val BINARY_MAGIC = 0x544D4843 // "TMHC"
    private const val BINARY_VERSION: Byte = 8
    /** Still read: version 7 has no New releases row ([ROW_RELEASES]) and no [HomeRow.Recent.beside]. */
    private const val BINARY_VERSION_NO_RELEASES: Byte = 7
    /** Still read: version 6 ends at the rows, without [Snapshot.heroKeys], [Snapshot.layout] and [Snapshot.cardsLandscape]. */
    private const val BINARY_VERSION_NO_HERO: Byte = 6
    /** Still read: version 5 is the same, without the folder video rows ([ROW_FOLDER_VIDEOS]). */
    private const val BINARY_VERSION_COLOR: Byte = 5
    /** Still read: version 4 has no [ChatFolderSummary.color] after each folder. */
    private const val BINARY_VERSION_NO_COLOR: Byte = 4
    /** Still read: version 3 also has no [MediaItem.largeCoverFileId] after each item. */
    private const val BINARY_VERSION_NO_COVER: Byte = 3
    private const val BINARY_HEADER_BYTES = 9 // 4-byte magic + 1-byte version + 4-byte FNV-1a checksum

    private const val MAX_CACHE_BYTES = 4 * 1024 * 1024
    private const val MAX_POOL_ITEMS = 8_192
    private const val MAX_LIST_ITEMS = 2_048
    private const val MAX_BUILT_ROWS = 64
    private const val MAX_HERO_KEYS = 16
    private const val CARDS_UNKNOWN = 0
    private const val CARDS_PORTRAIT = 1
    private const val CARDS_LANDSCAPE = 2
    /** Under [MAX_STRING_BYTES] in any script, so a kept key always writes. */
    private const val MAX_KEY_CHARS = 4_096
    private const val MAX_STRING_BYTES = 65_536
    private const val MAX_MINI_BYTES = 65_536
    private const val MAX_ITEM_DEPTH = 2

    private const val ROW_CONTINUE = 1
    private const val ROW_CHAT = 2
    private const val ROW_WATCH_LATER = 3
    private const val ROW_LISTED = 4
    private const val ROW_NEW_EPISODES = 5
    private const val ROW_RECENT = 6
    private const val ROW_MY_CHANNELS = 7
    private const val ROW_FOLDERS = 8
    private const val ROW_FOLDER_VIDEOS = 9
    private const val ROW_RELEASES = 10

    private const val ENTRY_FILE = 1
    private const val ENTRY_SHOW = 2

    private object CorruptBinaryCache : RuntimeException("corrupt home cache")

    /** A snapshot past what [decodeBinary] reads back: not written, as a file it would refuse. */
    private object CacheTooBig : RuntimeException("home cache over its limits")

    private fun fnv1a32(bytes: ByteArray, from: Int, to: Int): Int {
        var h = -0x7ee3623b
        for (i in from until to) {
            h = (h xor (bytes[i].toInt() and 0xFF)) * 0x01000193
        }
        return h
    }

    /** Encodes [snapshot] (including built [Snapshot.rows]) into versioned binary `TMHC` bytes. */
    fun encodeBinary(snapshot: Snapshot): ByteArray {
        val poolList = ArrayList<MediaItem>(256)
        val poolIndex = LinkedHashMap<MediaItem, Int>(256)
        fun intern(item: MediaItem): Int = poolIndex.getOrPut(item) {
            val idx = poolList.size
            poolList += item
            idx
        }
        fun internEntry(entry: ShelfEntry) {
            when (entry) {
                is ShelfEntry.File -> {
                    val _ = intern(entry.item)
                }
                is ShelfEntry.Show -> {
                    entry.series.seasons.forEach { season ->
                        season.episodes.forEach { ep ->
                            val _ = intern(ep.item)
                            ep.copies.forEach { val _ = intern(it) }
                            ep.alsoIn.forEach { val _ = intern(it) }
                        }
                    }
                    entry.series.packs.forEach { val _ = intern(it.item) }
                }
            }
        }

        snapshot.loaded.values.forEach { list -> list.forEach { val _ = intern(it) } }
        snapshot.recent?.forEach { val _ = intern(it) }
        snapshot.art.values.forEach { val _ = intern(it) }
        val rows = snapshot.rows.filterNot { it is HomeRow.Unwatched }.mapNotNull(::writable)
        rows.forEach { row ->
            when (row) {
                is HomeRow.Chat -> {
                    row.entries.forEach(::internEntry)
                    row.more.forEach { val _ = intern(it) }
                }
                is HomeRow.Recent -> {
                    row.entries.forEach(::internEntry)
                    row.beside?.forEach(::internEntry)
                }
                is HomeRow.Releases -> row.entries.forEach(::internEntry)
                is HomeRow.FolderVideos -> {
                    row.entries.forEach(::internEntry)
                    row.more.forEach { val _ = intern(it) }
                }
                is HomeRow.NewEpisodes -> row.episodes.forEach { val _ = intern(it.item) }
                is HomeRow.Continue, is HomeRow.WatchLater, is HomeRow.Listed, is HomeRow.MyChannels, is HomeRow.Folders, is HomeRow.Unwatched -> Unit
            }
        }

        val out = BinWriter(32 * 1024)
        out.writeInt(BINARY_MAGIC)
        out.writeByte(BINARY_VERSION.toInt())
        out.writeInt(0) // checksum placeholder at offset 5..8

        out.writeString(FileIdScope.token)
        out.writeLong(snapshot.savedAt)

        // MediaItem pool
        out.writeCount(poolList.size, MAX_POOL_ITEMS)
        for (item in poolList) {
            out.writeMediaItem(item, depth = 0)
        }

        // loaded: Map<Long, List<MediaItem>>
        out.writeCount(snapshot.loaded.size, MAX_LIST_ITEMS)
        for ((chatId, items) in snapshot.loaded) {
            out.writeLong(chatId)
            out.writeCount(items.size, MAX_LIST_ITEMS)
            for (item in items) out.writeInt(intern(item))
        }

        // recent: List<MediaItem>?
        val recent = snapshot.recent
        if (recent == null) {
            out.writeByte(0)
        } else {
            out.writeByte(1)
            out.writeCount(recent.size, MAX_LIST_ITEMS)
            for (item in recent) out.writeInt(intern(item))
        }

        // partial: Set<Long>
        out.writeCount(snapshot.partial.size, MAX_LIST_ITEMS)
        for (chatId in snapshot.partial) out.writeLong(chatId)

        // art: Map<String, MediaItem>
        out.writeCount(snapshot.art.size, MAX_LIST_ITEMS)
        for ((key, item) in snapshot.art) {
            out.writeString(key)
            out.writeInt(intern(item))
        }

        // chats: List<ChatSummary>
        out.writeCount(snapshot.chats.size, MAX_LIST_ITEMS)
        for (chat in snapshot.chats) {
            out.writeLong(chat.id)
            out.writeString(chat.title)
            out.writeString(chat.kind.name, 64)
            out.writeBoolean(chat.isPinned)
        }

        // rows: List<HomeRow>
        out.writeCount(rows.size, MAX_BUILT_ROWS)
        for (row in rows) {
            out.writeHomeRow(row, ::intern)
        }

        fun writeKeys(keys: Collection<String>, max: Int) {
            out.writeCount(keys.size, max)
            keys.forEach { out.writeString(it) }
        }
        val hero = snapshot.heroKeys
        out.writeBoolean(hero != null)
        if (hero != null) writeKeys(hero, MAX_HERO_KEYS)
        val layout = snapshot.layout
        out.writeBoolean(layout != null)
        if (layout != null) {
            out.writeBoolean(layout.carousel)
            writeKeys(layout.order, MAX_LIST_ITEMS)
            writeKeys(layout.off, MAX_LIST_ITEMS)
        }
        out.writeByte(when (snapshot.cardsLandscape) { null -> CARDS_UNKNOWN; false -> CARDS_PORTRAIT; true -> CARDS_LANDSCAPE })

        val bytes = out.toByteArray()
        if (bytes.size > MAX_CACHE_BYTES) throw CacheTooBig
        val checksum = fnv1a32(bytes, BINARY_HEADER_BYTES, bytes.size)
        ByteBuffer.wrap(bytes).putInt(5, checksum)
        return bytes
    }

    /**
     * Decodes a snapshot from disk bytes: handles versioned binary `TMHC` frames and falls back
     * gracefully to legacy v1 UTF-8 JSON for seamless first-launch upgrades. Returns null on any
     * corrupt, truncated, wrong-version, or garbage input without throwing.
     */
    fun decode(bytes: ByteArray): Snapshot? {
        if (bytes.isEmpty() || bytes.size > MAX_CACHE_BYTES) return null
        if (bytes.size >= BINARY_HEADER_BYTES && ByteBuffer.wrap(bytes, 0, 4).getInt() == BINARY_MAGIC) {
            return decodeBinary(bytes)
        }
        val firstNonWs = bytes.firstOrNull { b ->
            val c = b.toInt() and 0xFF
            c != ' '.code && c != '\n'.code && c != '\r'.code && c != '\t'.code
        }
        if (firstNonWs == '{'.code.toByte()) {
            return runCatching { decode(bytes.decodeToString()) }.getOrNull()
        }
        return null
    }

    /** Decodes a versioned binary `TMHC` snapshot, or null on any corruption/truncation/version mismatch. */
    fun decodeBinary(bytes: ByteArray): Snapshot? {
        if (bytes.size < BINARY_HEADER_BYTES || bytes.size > MAX_CACHE_BYTES) return null
        return try {
            val reader = BinReader(bytes)
            if (reader.readInt() != BINARY_MAGIC) return null
            val version = reader.readByte()
            if (version !in BINARY_VERSION_NO_COVER..BINARY_VERSION) return null
            reader.largeCovers = version >= BINARY_VERSION_NO_COLOR
            reader.folderColors = version >= BINARY_VERSION_COLOR
            reader.releases = version > BINARY_VERSION_NO_RELEASES
            val expectedChecksum = reader.readInt()
            val actualChecksum = fnv1a32(bytes, BINARY_HEADER_BYTES, bytes.size)
            if (expectedChecksum != actualChecksum) return null

            val token = reader.readString()
            val keepIds = token == FileIdScope.token
            val savedAt = reader.readLong()

            val poolCount = reader.readCount(MAX_POOL_ITEMS)
            val pool = ArrayList<MediaItem>(poolCount)
            repeat(poolCount) {
                pool += reader.readMediaItem(keepIds, depth = 0)
            }

            val chatCount = reader.readCount(MAX_LIST_ITEMS)
            val loaded = LinkedHashMap<Long, List<MediaItem>>(chatCount * 2)
            repeat(chatCount) {
                val chatId = reader.readLong()
                val itemCount = reader.readCount(MAX_LIST_ITEMS)
                val list = ArrayList<MediaItem>(itemCount)
                repeat(itemCount) { list += reader.readPoolItem(pool) }
                loaded[chatId] = list
            }

            val hasRecent = reader.readByte().toInt()
            val recent: List<MediaItem>? = when (hasRecent) {
                0 -> null
                1 -> {
                    val count = reader.readCount(MAX_LIST_ITEMS)
                    val list = ArrayList<MediaItem>(count)
                    repeat(count) { list += reader.readPoolItem(pool) }
                    list
                }
                else -> return null
            }

            val partialCount = reader.readCount(MAX_LIST_ITEMS)
            val partial = HashSet<Long>(partialCount * 2)
            repeat(partialCount) { partial += reader.readLong() }

            val artCount = reader.readCount(MAX_LIST_ITEMS)
            val art = LinkedHashMap<String, MediaItem>(artCount * 2)
            repeat(artCount) {
                val key = reader.readString()
                art[key] = reader.readPoolItem(pool)
            }

            val homeChatsCount = reader.readCount(MAX_LIST_ITEMS)
            val chats = ArrayList<ChatSummary>(homeChatsCount)
            repeat(homeChatsCount) {
                val id = reader.readLong()
                val title = reader.readString()
                val kindName = reader.readString(64)
                val pinned = reader.readBoolean()
                val kind = ChatKind.entries.firstOrNull { it.name == kindName }
                if (kind != null) {
                    com.tmplayer.online.ChatLanguageHints.note(id, title)
                    chats += ChatSummary(
                        id = id,
                        title = title,
                        miniThumbnail = null,
                        photoFileId = 0,
                        kind = kind,
                        isPinned = pinned,
                    )
                }
            }

            val rowCount = reader.readCount(MAX_BUILT_ROWS)
            val rows = ArrayList<HomeRow>(rowCount)
            repeat(rowCount) {
                reader.readHomeRow(pool)?.let(rows::add)
            }

            fun readKeys(max: Int): List<String> {
                val count = reader.readCount(max)
                val keys = ArrayList<String>(count)
                repeat(count) { keys += reader.readString() }
                return keys
            }
            var heroKeys: List<String>? = null
            var layout: HomeLayout? = null
            var cardsLandscape: Boolean? = null
            if (version > BINARY_VERSION_NO_HERO) {
                if (reader.readBoolean()) heroKeys = readKeys(MAX_HERO_KEYS)
                if (reader.readBoolean()) {
                    val carousel = reader.readBoolean()
                    val order = readKeys(MAX_LIST_ITEMS)
                    layout = HomeLayout(carousel = carousel, order = order, off = readKeys(MAX_LIST_ITEMS).toSet())
                }
                // A file without the byte, or with one this build does not know: not known, so Portrait.
                cardsLandscape = when (if (reader.hasRemaining()) reader.readByte().toInt() else CARDS_UNKNOWN) {
                    CARDS_PORTRAIT -> false
                    CARDS_LANDSCAPE -> true
                    else -> null
                }
            }

            if (reader.hasRemaining()) return null
            Snapshot(
                loaded = loaded,
                recent = recent,
                partial = partial,
                art = art,
                savedAt = savedAt,
                chats = chats,
                rows = rows,
                heroKeys = heroKeys,
                layout = layout,
                cardsLandscape = cardsLandscape,
            )
        } catch (_: Throwable) {
            // CorruptBinaryCache from a lying count or length, or anything else garbage can cause.
            null
        }
    }

    private class BinWriter(initialSize: Int) {
        private val stream = ByteArrayOutputStream(initialSize)
        private val scratch = ByteArray(8)
        private val scratchBuf = ByteBuffer.wrap(scratch)

        fun writeByte(v: Int) = stream.write(v and 0xFF)
        fun writeBoolean(v: Boolean) = writeByte(if (v) 1 else 0)

        fun writeInt(v: Int) {
            scratchBuf.putInt(0, v)
            stream.write(scratch, 0, 4)
        }

        fun writeLong(v: Long) {
            scratchBuf.putLong(0, v)
            stream.write(scratch, 0, 8)
        }

        /** A count the reader takes up to [max]; more would make the whole file unreadable. */
        fun writeCount(n: Int, max: Int) {
            if (n > max) throw CacheTooBig
            writeInt(n)
        }

        fun writeBytes(bytes: ByteArray?, max: Int) {
            if (bytes == null) {
                writeInt(-1)
                return
            }
            writeCount(bytes.size, max)
            if (bytes.isNotEmpty()) stream.write(bytes, 0, bytes.size)
        }

        fun writeString(value: String, max: Int = MAX_STRING_BYTES) {
            val encoded = value.encodeToByteArray()
            writeCount(encoded.size, max)
            if (encoded.isNotEmpty()) stream.write(encoded, 0, encoded.size)
        }

        fun writeNullableString(value: String?, max: Int = MAX_STRING_BYTES) {
            if (value == null) writeInt(-1) else writeString(value, max)
        }

        fun writeMediaItem(item: MediaItem, depth: Int) {
            writeLong(item.chatId)
            writeLong(item.messageId)
            writeInt(item.fileId)
            writeString(item.title)
            writeLong(item.sizeBytes)
            writeInt(item.durationSec)
            writeString(item.mimeType, 256)
            writeInt(item.thumbnailFileId)
            writeBytes(item.miniThumbnail, MAX_MINI_BYTES)
            writeInt(item.date)
            writeString(item.fileName)
            writeString(item.locality.name, 64)
            writeBoolean(item.canBeSaved)
            writeString(item.caption)
            writeInt(item.width)
            writeInt(item.height)
            writeInt(item.topicId)
            writeString(item.extra?.name.orEmpty(), 64)
            writeLong(item.albumId)
            writeInt(item.startSec)
            writeInt(item.albumPhotoFileId)
            writeBoolean(item.hasCover)
            writeString(item.thumbnailKey, 512)
            writeBoolean(item.sensitive)
            if (depth >= MAX_ITEM_DEPTH) {
                writeInt(0)
                writeInt(0)
                writeInt(0)
            } else {
                writeCount(item.versions.size, MAX_LIST_ITEMS)
                for (v in item.versions) writeMediaItem(v, depth + 1)
                writeCount(item.parts.size, MAX_LIST_ITEMS)
                for (p in item.parts) writeMediaItem(p, depth + 1)
                writeCount(item.pieces.size, MAX_LIST_ITEMS)
                for (p in item.pieces) writeMediaItem(p, depth + 1)
            }
            writeInt(item.largeCoverFileId)
        }

        fun writeResumeRecord(r: ResumeRecord) {
            writeLong(r.chatId)
            writeLong(r.messageId)
            writeInt(r.fileId)
            writeString(r.title)
            writeString(r.chatTitle)
            writeLong(r.sizeBytes)
            writeInt(r.durationSec)
            writeLong(r.positionMs)
            writeLong(r.durationMs)
            writeLong(r.updatedAt)
            writeNullableString(r.localPath)
            writeNullableString(r.state?.encode(), 2_048)
            writeNullableString(r.fileName)
            writeNullableString(r.caption)
        }

        fun writeWatchLaterRecord(r: WatchLaterRecord) {
            writeLong(r.chatId)
            writeLong(r.messageId)
            writeInt(r.fileId)
            writeString(r.title)
            writeString(r.fileName)
            writeString(r.chatTitle)
            writeLong(r.sizeBytes)
            writeInt(r.durationSec)
            writeString(r.mimeType, 256)
            writeLong(r.addedAt)
            writeString(r.series)
        }

        fun writeShelfEntry(entry: ShelfEntry, intern: (MediaItem) -> Int) {
            when (entry) {
                is ShelfEntry.File -> {
                    writeByte(ENTRY_FILE)
                    writeInt(intern(entry.item))
                }
                is ShelfEntry.Show -> {
                    writeByte(ENTRY_SHOW)
                    val s = entry.series
                    writeString(s.key)
                    writeString(s.title)
                    writeCount(s.seasons.size, MAX_LIST_ITEMS)
                    for (season in s.seasons) {
                        writeInt(season.number)
                        writeCount(season.episodes.size, MAX_LIST_ITEMS)
                        for (ep in season.episodes) {
                            writeInt(intern(ep.item))
                            writeInt(ep.season)
                            writeInt(ep.episode)
                            writeInt(ep.part)
                            writeCount(ep.copies.size, MAX_LIST_ITEMS)
                            for (c in ep.copies) writeInt(intern(c))
                            writeCount(ep.alsoIn.size, MAX_LIST_ITEMS)
                            for (a in ep.alsoIn) writeInt(intern(a))
                        }
                    }
                    writeCount(s.packs.size, MAX_LIST_ITEMS)
                    for (pack in s.packs) {
                        writeInt(intern(pack.item))
                        writeInt(pack.season)
                        val end = pack.seasonEnd
                        if (end == null) {
                            writeByte(0)
                        } else {
                            writeByte(1)
                            writeInt(end)
                        }
                    }
                }
            }
        }

        fun writeHomeRow(row: HomeRow, intern: (MediaItem) -> Int) {
            when (row) {
                is HomeRow.Continue -> {
                    writeByte(ROW_CONTINUE)
                    writeBoolean(row.onPhone)
                    writeCount(row.records.size, MAX_LIST_ITEMS)
                    for (r in row.records) writeResumeRecord(r)
                    writeCount(row.more.size, MAX_LIST_ITEMS)
                    for (r in row.more) writeResumeRecord(r)
                }
                is HomeRow.Chat -> {
                    writeByte(ROW_CHAT)
                    writeLong(row.chatId)
                    writeString(row.title)
                    writeBoolean(row.loaded)
                    writeBoolean(row.complete)
                    writeInt(row.fetched)
                    writeCount(row.entries.size, MAX_LIST_ITEMS)
                    for (e in row.entries) writeShelfEntry(e, intern)
                    writeCount(row.more.size, MAX_LIST_ITEMS)
                    for (m in row.more) writeInt(intern(m))
                }
                is HomeRow.FolderVideos -> {
                    writeByte(ROW_FOLDER_VIDEOS)
                    writeInt(row.folderId)
                    writeString(row.title)
                    writeString(row.folderName)
                    writeBoolean(row.loaded)
                    writeBoolean(row.complete)
                    writeInt(row.fetched)
                    writeCount(row.entries.size, MAX_LIST_ITEMS)
                    for (e in row.entries) writeShelfEntry(e, intern)
                    writeCount(row.more.size, MAX_LIST_ITEMS)
                    for (m in row.more) writeInt(intern(m))
                    writeCount(row.chatIds.size, MAX_LIST_ITEMS)
                    for (id in row.chatIds) writeLong(id)
                }
                is HomeRow.WatchLater -> {
                    writeByte(ROW_WATCH_LATER)
                    writeCount(row.records.size, MAX_LIST_ITEMS)
                    for (r in row.records) writeWatchLaterRecord(r)
                    writeCount(row.more.size, MAX_LIST_ITEMS)
                    for (r in row.more) writeWatchLaterRecord(r)
                }
                is HomeRow.MyChannels -> {
                    writeByte(ROW_MY_CHANNELS)
                    writeString(row.name.orEmpty())
                    // An 18+ channel is never written: the next start may not be allowed to show it.
                    val saved = row.channels.filterNot { it.isSensitive }
                    writeCount(saved.size, MAX_LIST_ITEMS)
                    for (chat in saved) {
                        writeLong(chat.id)
                        writeString(chat.title)
                        writeBoolean(chat.isOwned)
                    }
                }
                is HomeRow.Folders -> {
                    writeByte(ROW_FOLDERS)
                    writeCount(row.folders.size, MAX_LIST_ITEMS)
                    for (folder in row.folders) {
                        writeInt(folder.id)
                        writeString(folder.title)
                        writeString(folder.icon)
                        writeInt(folder.color)
                    }
                }
                is HomeRow.Listed -> {
                    writeByte(ROW_LISTED)
                    writeString(row.listId)
                    writeString(row.name)
                    writeInt(row.count)
                    writeCount(row.records.size, MAX_LIST_ITEMS)
                    for (r in row.records) writeWatchLaterRecord(r)
                }
                is HomeRow.Unwatched -> error("Unwatched is never kept")
                is HomeRow.NewEpisodes -> {
                    writeByte(ROW_NEW_EPISODES)
                    writeCount(row.episodes.size, MAX_LIST_ITEMS)
                    for (ep in row.episodes) {
                        writeInt(intern(ep.item))
                        writeString(ep.show)
                        writeString(ep.code)
                    }
                }
                is HomeRow.Recent -> {
                    writeByte(ROW_RECENT)
                    writeBoolean(row.loaded)
                    writeBoolean(row.starredOnly)
                    writeBoolean(row.asRow)
                    writeBoolean(row.noneChosen)
                    writeCount(row.chatIds.size, MAX_LIST_ITEMS)
                    for (id in row.chatIds) writeLong(id)
                    writeCount(row.entries.size, MAX_LIST_ITEMS)
                    for (e in row.entries) writeShelfEntry(e, intern)
                    val beside = row.beside
                    writeBoolean(beside != null)
                    if (beside != null) {
                        writeCount(beside.size, MAX_LIST_ITEMS)
                        for (e in beside) writeShelfEntry(e, intern)
                    }
                }
                is HomeRow.Releases -> {
                    writeByte(ROW_RELEASES)
                    writeCount(row.chatIds.size, MAX_LIST_ITEMS)
                    for (id in row.chatIds) writeLong(id)
                    writeCount(row.entries.size, MAX_LIST_ITEMS)
                    for (e in row.entries) writeShelfEntry(e, intern)
                }
            }
        }

        fun toByteArray(): ByteArray = stream.toByteArray()
    }

    private class BinReader(private val bytes: ByteArray) {
        private val buf = ByteBuffer.wrap(bytes)

        fun hasRemaining(): Boolean = buf.hasRemaining()

        private fun ensure(needed: Int) {
            if (needed < 0 || buf.remaining() < needed) throw CorruptBinaryCache
        }

        fun readByte(): Byte {
            ensure(1)
            return buf.get()
        }

        fun readBoolean(): Boolean = when (readByte().toInt()) {
            0 -> false
            1 -> true
            else -> throw CorruptBinaryCache
        }

        fun readInt(): Int {
            ensure(4)
            return buf.getInt()
        }

        fun readLong(): Long {
            ensure(8)
            return buf.getLong()
        }

        fun readCount(max: Int): Int {
            val n = readInt()
            if (n < 0 || n > max) throw CorruptBinaryCache
            return n
        }

        fun readBytes(maxLen: Int): ByteArray? {
            val len = readInt()
            if (len == -1) return null
            if (len < 0 || len > maxLen || buf.remaining() < len) throw CorruptBinaryCache
            val out = ByteArray(len)
            if (len > 0) buf.get(out)
            return out
        }

        fun readString(maxBytes: Int = MAX_STRING_BYTES): String {
            val len = readInt()
            if (len < 0 || len > maxBytes || buf.remaining() < len) throw CorruptBinaryCache
            if (len == 0) return ""
            val start = buf.position()
            buf.position(start + len)
            return bytes.decodeToString(start, start + len)
        }

        fun readNullableString(maxBytes: Int = MAX_STRING_BYTES): String? {
            val len = readInt()
            if (len == -1) return null
            if (len < 0 || len > maxBytes || buf.remaining() < len) throw CorruptBinaryCache
            if (len == 0) return ""
            val start = buf.position()
            buf.position(start + len)
            return bytes.decodeToString(start, start + len)
        }

        fun readPoolItem(pool: List<MediaItem>): MediaItem {
            val idx = readInt()
            if (idx !in pool.indices) throw CorruptBinaryCache
            return pool[idx]
        }

        /** Whether the file read carries [MediaItem.largeCoverFileId]. */
        var largeCovers = true

        /** Whether the file read carries [HomeRow.Recent.beside]. */
        var releases = true

        /** Whether the file read carries [ChatFolderSummary.color]. */
        var folderColors = true

        fun readMediaItem(keepIds: Boolean, depth: Int): MediaItem {
            if (depth > MAX_ITEM_DEPTH) throw CorruptBinaryCache
            val chatId = readLong()
            val messageId = readLong()
            val fileId = readInt()
            val title = readString()
            val sizeBytes = readLong()
            val durationSec = readInt()
            val mimeType = readString(256)
            val rawThumbId = readInt()
            val mini = readBytes(MAX_MINI_BYTES)
            val date = readInt()
            val fileName = readString()
            readString(64)
            val canBeSaved = readBoolean()
            val caption = readString()
            val width = readInt()
            val height = readInt()
            val topicId = readInt()
            val extraName = readString(64)
            val albumId = readLong()
            val startSec = readInt()
            val rawAlbumPhotoId = readInt()
            val hasCover = readBoolean()
            val rawThumbKey = readString(512)
            val sensitive = readBoolean()

            val versionsCount = readCount(MAX_LIST_ITEMS)
            val versions = if (versionsCount == 0) emptyList() else List(versionsCount) { readMediaItem(keepIds, depth + 1) }
            val partsCount = readCount(MAX_LIST_ITEMS)
            val parts = if (partsCount == 0) emptyList() else List(partsCount) { readMediaItem(keepIds, depth + 1) }
            val piecesCount = readCount(MAX_LIST_ITEMS)
            val pieces = if (piecesCount == 0) emptyList() else List(piecesCount) { readMediaItem(keepIds, depth + 1) }
            val rawLargeCoverId = if (largeCovers) readInt() else 0

            val pictureKey = rawThumbKey.takeIf(HomeThumbs::validKey).orEmpty()
            return MediaItem(
                chatId = chatId,
                messageId = messageId,
                fileId = fileId,
                title = title,
                sizeBytes = sizeBytes,
                durationSec = durationSec,
                mimeType = mimeType,
                thumbnailFileId = if (keepIds) rawThumbId else 0,
                miniThumbnail = mini,
                date = date,
                fileName = fileName,
                // Not what was written down: a copy may be gone since, so no badge until
                // this run has read the disk (or the live row says so).
                onDevice = false,
                canBeSaved = canBeSaved,
                caption = caption,
                width = width,
                height = height,
                versions = versions,
                topicId = topicId,
                parts = parts,
                extra = ExtraKind.entries.firstOrNull { it.name == extraName },
                albumId = albumId,
                pieces = pieces,
                startSec = startSec,
                albumPhotoFileId = if (keepIds) rawAlbumPhotoId else 0,
                hasCover = hasCover,
                largeCoverFileId = if (keepIds) rawLargeCoverId else 0,
                pictureKey = pictureKey,
                sensitive = sensitive,
            ).also {
                if (!it.canBeSaved && it.pictureKey.isNotEmpty()) HomeThumbs.forget(it.pictureKey)
            }
        }

        fun readResumeRecord(): ResumeRecord {
            val chatId = readLong()
            val messageId = readLong()
            val fileId = readInt()
            val title = readString()
            val chatTitle = readString()
            val sizeBytes = readLong()
            val durationSec = readInt()
            val positionMs = readLong()
            val durationMs = readLong()
            val updatedAt = readLong()
            val localPath = readNullableString()
            val stateEncoded = readNullableString(2_048)
            val fileName = readNullableString()
            val caption = readNullableString()
            return ResumeRecord(
                chatId = chatId,
                messageId = messageId,
                fileId = fileId,
                title = title,
                chatTitle = chatTitle,
                sizeBytes = sizeBytes,
                durationSec = durationSec,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAt = updatedAt,
                localPath = localPath,
                state = stateEncoded?.takeIf { it.isNotBlank() }?.let(ResumeState::decode),
                fileName = fileName,
                caption = caption,
            )
        }

        fun readWatchLaterRecord(): WatchLaterRecord = WatchLaterRecord(
            chatId = readLong(),
            messageId = readLong(),
            fileId = readInt(),
            title = readString(),
            fileName = readString(),
            chatTitle = readString(),
            sizeBytes = readLong(),
            durationSec = readInt(),
            mimeType = readString(256),
            addedAt = readLong(),
            series = readString(),
        )

        fun readShelfEntry(pool: List<MediaItem>): ShelfEntry? = when (readByte().toInt()) {
            ENTRY_FILE -> ShelfEntry.File(readPoolItem(pool))
            ENTRY_SHOW -> {
                val key = readString()
                val title = readString()
                val seasonCount = readCount(MAX_LIST_ITEMS)
                val seasons = ArrayList<SeriesSeason>(seasonCount)
                repeat(seasonCount) {
                    val number = readInt()
                    val epCount = readCount(MAX_LIST_ITEMS)
                    val episodes = ArrayList<SeriesEpisode>(epCount)
                    repeat(epCount) {
                        val epItem = readPoolItem(pool)
                        val seasonNum = readInt()
                        val epNum = readInt()
                        val part = readInt()
                        val copyCount = readCount(MAX_LIST_ITEMS)
                        val copies = if (copyCount == 0) {
                            listOf(epItem)
                        } else {
                            List(copyCount) { readPoolItem(pool) }
                        }
                        val alsoCount = readCount(MAX_LIST_ITEMS)
                        val alsoIn = if (alsoCount == 0) emptyList() else List(alsoCount) { readPoolItem(pool) }
                        episodes += SeriesEpisode(
                            item = epItem,
                            season = seasonNum,
                            episode = epNum,
                            copies = copies,
                            alsoIn = alsoIn,
                            part = part,
                        )
                    }
                    if (episodes.isNotEmpty()) seasons += SeriesSeason(number, episodes)
                }
                val packCount = readCount(MAX_LIST_ITEMS)
                val packs = ArrayList<SeriesPack>(packCount)
                repeat(packCount) {
                    val packItem = readPoolItem(pool)
                    val season = readInt()
                    val hasEnd = readBoolean()
                    val seasonEnd = if (hasEnd) readInt() else null
                    packs += SeriesPack(packItem, season, seasonEnd)
                }
                if (seasons.isEmpty()) null else ShelfEntry.Show(Series(key, title, seasons, packs))
            }
            else -> throw CorruptBinaryCache
        }

        fun readHomeRow(pool: List<MediaItem>): HomeRow? = when (readByte().toInt()) {
            ROW_CONTINUE -> {
                val onPhone = readBoolean()
                val recCount = readCount(MAX_LIST_ITEMS)
                val records = List(recCount) { readResumeRecord() }
                val moreCount = readCount(MAX_LIST_ITEMS)
                val more = if (moreCount == 0) emptyList() else List(moreCount) { readResumeRecord() }
                if (records.isEmpty()) null else HomeRow.Continue(records, more, onPhone)
            }
            ROW_CHAT -> {
                val chatId = readLong()
                val title = readString()
                val loaded = readBoolean()
                val complete = readBoolean()
                val fetched = readInt().coerceAtLeast(0)
                val entryCount = readCount(MAX_LIST_ITEMS)
                val entries = ArrayList<ShelfEntry>(entryCount)
                repeat(entryCount) { readShelfEntry(pool)?.let(entries::add) }
                val moreCount = readCount(MAX_LIST_ITEMS)
                val more = if (moreCount == 0) emptyList() else List(moreCount) { readPoolItem(pool) }
                if (!loaded || entries.isEmpty()) null else HomeRow.Chat(chatId, title, entries, true, more, complete, fetched)
            }
            ROW_FOLDER_VIDEOS -> {
                val folderId = readInt()
                val title = readString()
                val folderName = readString()
                val loaded = readBoolean()
                val complete = readBoolean()
                val fetched = readInt().coerceAtLeast(0)
                val entryCount = readCount(MAX_LIST_ITEMS)
                val entries = ArrayList<ShelfEntry>(entryCount)
                repeat(entryCount) { readShelfEntry(pool)?.let(entries::add) }
                val moreCount = readCount(MAX_LIST_ITEMS)
                val more = if (moreCount == 0) emptyList() else List(moreCount) { readPoolItem(pool) }
                val idCount = readCount(MAX_LIST_ITEMS)
                val chatIds = List(idCount) { readLong() }
                if (!loaded || entries.isEmpty()) {
                    null
                } else {
                    HomeRow.FolderVideos(folderId, title, folderName, entries, true, chatIds, more, complete, fetched)
                }
            }
            ROW_WATCH_LATER -> {
                val recCount = readCount(MAX_LIST_ITEMS)
                val records = List(recCount) { readWatchLaterRecord() }
                val moreCount = readCount(MAX_LIST_ITEMS)
                val more = if (moreCount == 0) emptyList() else List(moreCount) { readWatchLaterRecord() }
                if (records.isEmpty()) null else HomeRow.WatchLater(records, more)
            }
            ROW_LISTED -> {
                val listId = readString()
                val name = readString()
                val count = readInt().coerceAtLeast(0)
                val recCount = readCount(MAX_LIST_ITEMS)
                val records = List(recCount) { readWatchLaterRecord() }
                if (records.isEmpty()) null else HomeRow.Listed(listId, name, records, count)
            }
            ROW_NEW_EPISODES -> {
                val epCount = readCount(MAX_LIST_ITEMS)
                val episodes = List(epCount) {
                    NewEpisode(item = readPoolItem(pool), show = readString(), code = readString())
                }
                if (episodes.isEmpty()) null else HomeRow.NewEpisodes(episodes)
            }
            ROW_RECENT -> {
                val loaded = readBoolean()
                val starredOnly = readBoolean()
                val asRow = readBoolean()
                val noneChosen = readBoolean()
                val chatIdCount = readCount(MAX_LIST_ITEMS)
                val chatIds = if (chatIdCount == 0) emptyList() else List(chatIdCount) { readLong() }
                val entryCount = readCount(MAX_LIST_ITEMS)
                val entries = ArrayList<ShelfEntry>(entryCount)
                repeat(entryCount) { readShelfEntry(pool)?.let(entries::add) }
                var beside: List<ShelfEntry>? = null
                if (releases && readBoolean()) {
                    val count = readCount(MAX_LIST_ITEMS)
                    val read = ArrayList<ShelfEntry>(count)
                    repeat(count) { readShelfEntry(pool)?.let(read::add) }
                    beside = read.ifEmpty { null }
                }
                if ((!loaded || entries.isEmpty()) && !noneChosen) null
                else HomeRow.Recent(entries, loaded, starredOnly, chatIds, asRow, noneChosen, beside)
            }
            ROW_RELEASES -> {
                val idCount = readCount(MAX_LIST_ITEMS)
                val chatIds = List(idCount) { readLong() }
                val entryCount = readCount(MAX_LIST_ITEMS)
                val entries = ArrayList<ShelfEntry>(entryCount)
                repeat(entryCount) { readShelfEntry(pool)?.let(entries::add) }
                if (entries.isEmpty()) null else HomeRow.Releases(entries, chatIds)
            }
            ROW_MY_CHANNELS -> {
                val name = readString().ifEmpty { null }
                val count = readCount(MAX_LIST_ITEMS)
                // No picture ids, as for the chats above: the letter stands until the chat list is in.
                val channels = List(count) {
                    val id = readLong()
                    val title = readString()
                    ChatSummary(id, title, miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, isOwned = readBoolean())
                }
                if (channels.isEmpty()) null else HomeRow.MyChannels(channels, name)
            }
            ROW_FOLDERS -> {
                val folders = List(readCount(MAX_LIST_ITEMS)) { ChatFolderSummary(readInt(), readString(), readString(), if (folderColors) readInt() else -1) }
                if (folders.isEmpty()) null else HomeRow.Folders(folders)
            }
            else -> throw CorruptBinaryCache
        }
    }

    // ---- legacy JSON v1 format (upgrade fallback & ChatGridDisk item helpers) -----------------

    private const val JSON_VERSION = 1

    fun encode(snapshot: Snapshot): String = JSONObject()
        .put("v", JSON_VERSION)
        .put("ids", FileIdScope.token)
        .put("saved", snapshot.savedAt)
        .put("chats", JSONArray(snapshot.loaded.map { (chatId, items) -> JSONObject().put("id", chatId).put("items", items.toJson()) }))
        .put("recent", snapshot.recent?.toJson() ?: JSONObject.NULL)
        .put("partial", JSONArray(snapshot.partial.toList()))
        .put("art", JSONArray(snapshot.art.map { (key, item) -> JSONObject().put("key", key).put("item", item.toJson()) }))
        .put("homeChats", JSONArray(snapshot.chats.map { it.toJson() }))
        .toString()

    /** Anything unreadable is dropped: it is a cache, and Home builds itself from Telegram anyway. */
    fun decode(text: String): Snapshot? {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optInt("v") != JSON_VERSION) return null
        val keepIds = sameClient(json)
        val loaded = LinkedHashMap<Long, List<MediaItem>>()
        objects(json.optJSONArray("chats")).forEach { chat ->
            loaded[chat.optLong("id")] = items(chat.optJSONArray("items"), keepIds)
        }
        val recent = if (json.isNull("recent")) null else items(json.optJSONArray("recent"), keepIds)
        val partial = json.optJSONArray("partial")?.let { list -> (0 until list.length()).mapTo(HashSet()) { list.optLong(it) } }.orEmpty()
        val art = LinkedHashMap<String, MediaItem>()
        objects(json.optJSONArray("art")).forEach { entry ->
            val item = entry.optJSONObject("item")?.let { item(it, keepIds) } ?: return@forEach
            art[entry.optString("key")] = item
        }
        val chats = objects(json.optJSONArray("homeChats")).mapNotNull(::chat)
        return Snapshot(loaded, recent, partial, art, json.optLong("saved"), chats)
    }

    private fun ChatSummary.toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("t", title)
        .put("k", kind.name)
        .put("pin", isPinned)

    private fun chat(json: JSONObject): ChatSummary? {
        val kind = ChatKind.entries.firstOrNull { it.name == json.optString("k") } ?: return null
        com.tmplayer.online.ChatLanguageHints.note(json.optLong("id"), json.optString("t"))
        return ChatSummary(
            id = json.optLong("id"),
            title = json.optString("t"),
            miniThumbnail = null,
            photoFileId = 0,
            kind = kind,
            isPinned = json.optBoolean("pin"),
        )
    }

    /** One video in JSON spelling, for the other caches on the disk ([ChatGridDisk]). */
    internal fun itemJson(item: MediaItem): JSONObject = item.toJson()

    /**
     * One video read back from [itemJson], or null when it cannot be read. [keepIds] is whether its
     * picture ids are the live client's ([sameClient]); otherwise they are dropped.
     */
    internal fun itemOf(json: JSONObject, keepIds: Boolean): MediaItem? = item(json, keepIds)

    /**
     * Whether the file ids in [json] were handed out by the client running now (HX97).
     */
    internal fun sameClient(json: JSONObject): Boolean = json.optString("ids") == FileIdScope.token

    private fun List<MediaItem>.toJson(): JSONArray = JSONArray(map { it.toJson() })

    private fun MediaItem.toJson(): JSONObject = JSONObject()
        .put("c", chatId)
        .put("m", messageId)
        .put("f", fileId)
        .put("t", title)
        .put("s", sizeBytes)
        .put("d", durationSec)
        .put("mt", mimeType)
        .put("th", thumbnailFileId)
        .put("mini", miniThumbnail?.let { Base64.getEncoder().encodeToString(it) } ?: "")
        .put("dt", date)
        .put("fn", fileName)
        .put("loc", locality.name)
        .put("save", canBeSaved)
        .put("sens", sensitive)
        .put("cap", caption)
        .put("w", width)
        .put("h", height)
        .put("topic", topicId)
        .put("extra", extra?.name ?: "")
        .put("album", albumId)
        .put("start", startSec)
        .apply {
            if (albumPhotoFileId != 0) put("aph", albumPhotoFileId)
            if (hasCover) put("cov", true)
            if (largeCoverFileId != 0) put("lc", largeCoverFileId)
            if (thumbnailKey.isNotEmpty()) put("tk", thumbnailKey)
            if (versions.isNotEmpty()) put("versions", versions.toJson())
            if (parts.isNotEmpty()) put("parts", parts.toJson())
            if (pieces.isNotEmpty()) put("pieces", pieces.toJson())
        }

    private fun items(list: JSONArray?, keepIds: Boolean): List<MediaItem> = objects(list).mapNotNull { item(it, keepIds) }

    private fun item(json: JSONObject, keepIds: Boolean): MediaItem? = runCatching {
        MediaItem(
            chatId = json.getLong("c"),
            messageId = json.getLong("m"),
            fileId = json.getInt("f"),
            title = json.optString("t"),
            sizeBytes = json.optLong("s"),
            durationSec = json.optInt("d"),
            mimeType = json.optString("mt"),
            thumbnailFileId = if (keepIds) json.optInt("th") else 0,
            miniThumbnail = json.optString("mini").takeIf { it.isNotEmpty() }?.let { Base64.getDecoder().decode(it) },
            date = json.optInt("dt"),
            fileName = json.optString("fn"),
            onDevice = false,
            canBeSaved = json.optBoolean("save", true),
            sensitive = json.optBoolean("sens", false),
            caption = json.optString("cap"),
            width = json.optInt("w"),
            height = json.optInt("h"),
            versions = items(json.optJSONArray("versions"), keepIds),
            topicId = json.optInt("topic"),
            parts = items(json.optJSONArray("parts"), keepIds),
            extra = ExtraKind.entries.firstOrNull { it.name == json.optString("extra") },
            albumId = json.optLong("album"),
            pieces = items(json.optJSONArray("pieces"), keepIds),
            startSec = json.optInt("start"),
            albumPhotoFileId = if (keepIds) json.optInt("aph") else 0,
            hasCover = json.optBoolean("cov"),
            largeCoverFileId = if (keepIds) json.optInt("lc") else 0,
            pictureKey = json.optString("tk").takeIf(HomeThumbs::validKey).orEmpty(),
        ).also {
            if (!it.canBeSaved && it.pictureKey.isNotEmpty()) HomeThumbs.forget(it.pictureKey)
        }
    }.getOrNull()

    private fun objects(list: JSONArray?): List<JSONObject> =
        if (list == null) emptyList() else (0 until list.length()).mapNotNull { list.optJSONObject(it) }
}
