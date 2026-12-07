package com.tmplayer.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64

/**
 * Home as it was last built, written to the disk so the next cold start draws it at once, with no
 * placeholder strips, and then brings it up to date in the background (user, 2026-10-21: "cache
 * once added; it's cached until refreshed").
 *
 * What is kept is what Telegram answered, before Home's rules ([HomeRows]) are applied: each
 * chat's newest videos, the search across chats, the chats that had more, and the videos behind
 * Continue watching and Watch later. The rules run again over it on every frame, so a video since
 * watched, a size limit since changed or a chat the kids lock now hides is right from the cached
 * copy too. The videos keep their blurred previews, so the first frame has pictures, and the
 * online posters are on the disk already ([com.tmplayer.online.MetadataCache]).
 *
 * TDLib's file ids are kept as they are for the video itself, and the player checks one against
 * the message's size before trusting it ([Td.fileIdFits]). The picture ids are kept only for the
 * client that wrote them ([sameClient], HX97): after a restart or a switch the same number names
 * another file. Telegram's stable id of each picture ([MediaItem.thumbnailKey]) is kept whoever
 * wrote it: it names a copy on the disk ([HomeThumbs]) that the first frame draws sharp. Telegram's lighter copies and seek thumbnails are left out; the refresh a
 * moment later brings them back.
 *
 * One JSON file, written whole through a temporary file (a write cut short leaves the old file
 * as it was), read once per process, capped to what the first screen needs ([HomeCacheRules]).
 * Forgotten on sign out ([clear]) and when Telegram says the session is gone, since it is one
 * account's videos; each profile has its own file, and it never travels in a backup or the sync
 * file (it is the device's, like the other caches).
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

    /** What Home had, ready to draw. */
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
    ) {
        val isEmpty: Boolean get() = loaded.isEmpty() && recent == null && art.isEmpty()
    }

    @Volatile
    private var memory: Snapshot? = null

    /** The profile [memory] was read or written for; null before the first read. */
    @Volatile
    private var readFor: AccountStamp? = null

    /**
     * The last snapshot of the open profile, read off the disk the first time and from memory
     * after. Cheap to call from the main thread once [preload] has run; otherwise the first call
     * (and the first after a switch) reads the file.
     */
    fun load(): Snapshot? {
        if (readFor == Accounts.stamp) return memory
        synchronized(this) {
            val stamp = Accounts.stamp
            if (readFor == stamp) return memory
            val target = file?.let { Accounts.scopedFile(it, stamp) }
            val text = runCatching { target?.takeIf { it.isFile }?.readText() }.getOrNull()
            memory = text?.let { runCatching { decode(it) }.getOrNull() }?.copy(stamp = stamp)
            readFor = stamp
            if (target != null) PerfLog.note(readLine(memory, text, stamp))
            return memory
        }
    }

    /** What [load] found, for `adb logcat -s tm-perf`: once per process and profile. */
    private fun readLine(read: Snapshot?, text: String?, stamp: AccountStamp): String {
        val profile = stamp.folder ?: "main"
        return when {
            text == null -> "home snapshot read: none for profile $profile"
            read == null -> "home snapshot read: unreadable (${text.length} chars) for profile $profile"
            else -> "home snapshot read (${describe(read)}, saved ${(System.currentTimeMillis() - read.savedAt) / 1_000} s ago) for profile $profile"
        }
    }

    /** "7 chats, videos 12 12 8, recent 20, art 5": each row's count in Home's order. */
    private fun describe(snapshot: Snapshot): String =
        "${snapshot.loaded.size} chats, videos ${snapshot.loaded.values.joinToString(" ") { it.size.toString() }.ifEmpty { "none" }}, " +
            "recent ${snapshot.recent?.size?.toString() ?: "none"}, art ${snapshot.art.size}"

    /** Reads the file now, off the main thread, so Home's first frame finds it in memory. */
    fun preload() {
        load()
    }

    /**
     * Writes [whole] over the last one of its own profile. Skipped when nothing changed or nothing
     * is left to draw once [HomeCacheRules.capped] has dropped the empty rows, and
     * dropped when its profile is no longer the open one: checked under the lock the write holds,
     * and the file is the snapshot's profile's, never the one open at the moment of writing.
     */
    fun save(whole: Snapshot) {
        val base = file ?: return
        // Only what the first screen needs ([HomeCacheRules.capped]): a big account reads and
        // writes as little as a small one.
        val snapshot = HomeCacheRules.capped(whole)
        // Nothing worth drawing (only rows still unanswered): the last good copy stays.
        if (snapshot.isEmpty) {
            PerfLog.note("home snapshot not saved: empty")
            return
        }
        val before = memory
        if (before != null && before.stamp == snapshot.stamp && before.loaded == snapshot.loaded && before.recent == snapshot.recent &&
            before.partial == snapshot.partial && before.art == snapshot.art && before.chats == snapshot.chats
        ) {
            PerfLog.note("home snapshot not saved: unchanged")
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
                temp.writeText(encode(snapshot))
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
        PerfLog.note("home snapshot saved (${describe(snapshot)})")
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

    // ---- the format ---------------------------------------------------------------------------

    private const val VERSION = 1

    fun encode(snapshot: Snapshot): String = JSONObject()
        .put("v", VERSION)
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
        if (json.optInt("v") != VERSION) return null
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

    /** A chat as Home's rows need it: no picture, which the chat list brings once it is in. */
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

    /** One video in this file's spelling, for the other caches on the disk ([ChatGridDisk]). */
    internal fun itemJson(item: MediaItem): JSONObject = item.toJson()

    /**
     * One video read back from [itemJson], or null when it cannot be read. [keepIds] is whether its
     * picture ids are the live client's ([sameClient]); otherwise they are dropped.
     */
    internal fun itemOf(json: JSONObject, keepIds: Boolean): MediaItem? = item(json, keepIds)

    /**
     * Whether the file ids in [json] were handed out by the client running now (HX97). A cache read
     * back by a later run, or after a profile switch, holds another client's numbers, and the same
     * number there names another file: the card of a video drew a chat's profile picture, and a
     * chat's circle a video's frame. Such a cache keeps its inline previews (bytes, not ids), so the
     * first frame still has pictures, and the refresh a moment later brings the sharp ones.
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
        .put("cap", caption)
        .put("w", width)
        .put("h", height)
        .put("topic", topicId)
        .put("extra", extra?.name ?: "")
        .put("album", albumId)
        .put("start", startSec)
        .apply {
            // Only for an album's video: most items never carry these keys, so a big cache stays as small as it was.
            if (albumPhotoFileId != 0) put("aph", albumPhotoFileId)
            if (hasCover) put("cov", true)
            // Telegram's stable id of the picture, kept across restarts ([HomeThumbs]).
            if (thumbnailKey.isNotEmpty()) put("tk", thumbnailKey)
            if (versions.isNotEmpty()) put("versions", versions.toJson())
            if (parts.isNotEmpty()) put("parts", parts.toJson())
            if (pieces.isNotEmpty()) put("pieces", pieces.toJson())
        }

    private fun items(list: JSONArray?, keepIds: Boolean): List<MediaItem> = objects(list).mapNotNull { item(it, keepIds) }

    private fun item(json: JSONObject, keepIds: Boolean): MediaItem? = runCatching {
        val locality = MediaItem.Locality.entries.firstOrNull { it.name == json.optString("loc") } ?: MediaItem.Locality.Remote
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
            onDevice = locality != MediaItem.Locality.Remote,
            locality = locality,
            canBeSaved = json.optBoolean("save", true),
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
            // A cache written before albums read as one post has neither key: both read as none.
            albumPhotoFileId = if (keepIds) json.optInt("aph") else 0,
            hasCover = json.optBoolean("cov"),
            // Stable across restarts and profiles, unlike the ids above: kept whoever wrote it, and
            // only ever used as a name once it reads as one ([HomeThumbs.validKey]).
            pictureKey = json.optString("tk").takeIf(HomeThumbs::validKey).orEmpty(),
        ).also {
            // A row saved before protected content was kept off the disk: [MediaItem.thumbnailKey]
            // reads empty for it, and a copy a past version kept is removed.
            if (!it.canBeSaved && it.pictureKey.isNotEmpty()) HomeThumbs.forget(it.pictureKey)
        }
    }.getOrNull()

    private fun objects(list: JSONArray?): List<JSONObject> =
        if (list == null) emptyList() else (0 until list.length()).mapNotNull { list.optJSONObject(it) }
}
