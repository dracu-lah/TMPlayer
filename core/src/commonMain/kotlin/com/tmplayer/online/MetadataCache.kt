package com.tmplayer.online

import com.tmplayer.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Posters and overviews kept on this device, so a title is asked for once and a poster fetched
 * once: the rate limits stay untouched while scrolling, and what was found keeps showing with no
 * connection at all.
 *
 * Answers are keyed by [MetaQuery.cacheKey] (the cleaned title, year, episode, the UI language and, when the name lists any, the audio
 * languages),
 * pictures by their address. Nothing is kept longer than [MAX_TTL_MS], six months, which is
 * TMDB's limit; a "nothing matched" is kept for [MISS_TTL_MS] only, so a show that is new to the
 * providers turns up within the week. [purge] empties it all, which Settings offers.
 */
class MetadataCache(
    private val dir: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val foundTtlMs: Long = FOUND_TTL_MS,
    private val missTtlMs: Long = MISS_TTL_MS,
    private val imageTtlMs: Long = MAX_TTL_MS,
    /** The most the pictures may take on the disk; the ones fetched longest ago go first past it. */
    private val imageCapBytes: Long = IMAGE_CAP_BYTES,
    /** The matcher's rules the misses are written under; a miss from an older one is asked again. */
    private val matcherVersion: Int = MetaMatch.VERSION,
    /** Short TTL for answers whose secondary step (images, find bridge) failed (T1.27). */
    private val incompleteTtlMs: Long = MetaKeep.INCOMPLETE_TTL_MS,
) : MetaCacheStore {
    init {
        require(
            foundTtlMs in 1..MAX_TTL_MS &&
                missTtlMs in 1..MAX_TTL_MS &&
                imageTtlMs in 1..MAX_TTL_MS &&
                incompleteTtlMs in 1..MAX_TTL_MS,
        ) {
            "a metadata cache TTL may not exceed six months"
        }
    }

    private val answers get() = File(dir, "answers")
    private val images get() = File(dir, "images")
    private val extras get() = File(dir, "extras")
    private val seasons get() = File(dir, "seasons")
    private val skips get() = File(dir, "skips")
    private val logos get() = File(dir, "logos")
    private val days get() = File(dir, "episode-days")
    private val asks get() = File(dir, "release-asks.json")

    /** The pictures' bytes on the disk, counted once and then kept up to date, or -1 before the count. */
    private var imageTotal = -1L

    private fun logoKeep(url: String?, recent: Boolean): Long = when {
        url != null -> foundTtlMs
        recent -> minOf(missTtlMs, MetaKeep.LOGO_MISS_NEW_TTL_MS)
        else -> missTtlMs
    }

    /** A title's logo as learnt within [foundTtlMs] (or [missTtlMs] for a title with none), or null to ask. */
    override fun logo(key: String): LogoAnswer? {
        val file = File(logos, name(key) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val url = json.optString("url").ifBlank { null }
        val recent = json.optBoolean("recent")
        if (now() - json.optLong("saved") > logoKeep(url, recent)) {
            drop(file, seen)
            return null
        }
        return LogoAnswer(url, recent)
    }

    override fun logos(limit: Int): List<Pair<String, LogoAnswer>> {
        val files = logos.listFiles { file -> file.isFile && file.name.endsWith(".json") } ?: return emptyList()
        val at = now()
        return files
            .sortedByDescending { it.lastModified() }
            .asSequence()
            .mapNotNull { file ->
                val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return@mapNotNull null
                val key = json.optString("key").ifBlank { null } ?: return@mapNotNull null
                val url = json.optString("url").ifBlank { null }
                // A stale one is left for [logo] to drop when it is asked for.
                val recent = json.optBoolean("recent")
                if (at - json.optLong("saved") > logoKeep(url, recent)) return@mapNotNull null
                key to LogoAnswer(url, recent)
            }
            .take(limit)
            .toList()
    }

    @Synchronized
    override fun putLogo(key: String, answer: LogoAnswer) {
        logos.mkdirs()
        val json = JSONObject().put("key", key).put("saved", now()).put("url", answer.url.orEmpty()).put("recent", answer.recent)
        write(File(logos, name(key) + ".json"), json.toString().toByteArray())
    }

    /**
     * An episode's skip times learnt within [SKIP_FOUND_TTL_MS], or an empty list for one nobody
     * had timed, asked again after [SKIP_MISS_TTL_MS]: the databases are community-run and grow.
     * Null when it has to be asked.
     */
    override fun skipTimes(key: String): List<SkipSegment>? {
        val file = File(skips, name(key) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val list = SkipSegment.listFromJson(json.optJSONArray("segments"))
        val ttl = if (list.isEmpty()) SKIP_MISS_TTL_MS else SKIP_FOUND_TTL_MS
        if (now() - json.optLong("saved") > ttl) {
            drop(file, seen)
            return null
        }
        return list
    }

    @Synchronized
    override fun putSkipTimes(key: String, segments: List<SkipSegment>) {
        skips.mkdirs()
        val json = JSONObject().put("key", key).put("saved", now()).put("segments", SkipSegment.listToJson(segments))
        write(File(skips, name(key) + ".json"), json.toString().toByteArray())
    }

    /** What was learnt the last time, if it is still fresh: a result, or null to ask again. */
    override fun answer(key: String): MetaResult? {
        val file = File(answers, name(key) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val info = json.optJSONObject("info")?.let { MetaInfo.fromJson(it) }
        val age = now() - json.optLong("saved")
        val ttl = when {
            info == null -> missTtlMs
            info.incomplete -> incompleteTtlMs
            else -> foundTtlMs
        }
        if (age > ttl) {
            // Keep stale incomplete answers on disk (within foundTtlMs) so offline fallback can show them.
            if (info == null || !info.incomplete || age > foundTtlMs) {
                drop(file, seen)
            }
            return null
        }
        // A miss made by older matching rules may match now: absent, so it is asked again (found stays).
        if (info == null && (json.opt("matcher") as? Number)?.toInt() != matcherVersion) return null
        return if (info != null) MetaResult.Found(info) else MetaResult.NoMatch
    }

    override fun seasonsUnread(key: String): Boolean {
        val file = File(answers, name(key) + ".json")
        if (!file.isFile) return false
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return false
        return json.has("info") && !json.optBoolean("seasonsRead")
    }

    /** An expired incomplete answer still within [foundTtlMs], kept for offline fallback (T1.27). */
    override fun staleAnswer(key: String): MetaResult? {
        val file = File(answers, name(key) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val info = json.optJSONObject("info")?.let { MetaInfo.fromJson(it) } ?: return null
        if (now() - json.optLong("saved") > foundTtlMs) {
            drop(file, seen)
            return null
        }
        return MetaResult.Found(info)
    }

    @Synchronized
    override fun putAnswer(key: String, result: MetaResult) {
        val info = when (result) {
            is MetaResult.Found -> result.info
            MetaResult.NoMatch -> null
            else -> return
        }
        answers.mkdirs()
        val json = JSONObject().put("key", key).put("saved", now())
        if (info != null) json.put("info", info.toJson()).put("seasonsRead", true) else json.put("matcher", matcherVersion)
        write(File(answers, name(key) + ".json"), json.toString().toByteArray())
    }

    /** A detail page's extras learnt within [foundTtlMs], by [OnlineMetadata]'s extras key. */
    override fun extras(key: String): MetaExtras? {
        val file = File(extras, name(key) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        if (now() - json.optLong("saved") > foundTtlMs) {
            drop(file, seen)
            return null
        }
        return json.optJSONObject("extras")?.let { MetaExtras.fromJson(it) }
    }

    @Synchronized
    override fun putExtras(key: String, value: MetaExtras) {
        extras.mkdirs()
        val json = JSONObject().put("key", key).put("saved", now()).put("extras", value.toJson())
        write(File(extras, name(key) + ".json"), json.toString().toByteArray())
    }

    /**
     * A season's episode list learnt within [SEASON_TTL_MS]: a day, since a running show gains an
     * episode a week and the page should say so without waiting months.
     */
    override fun season(key: String): List<MetaEpisode>? {
        val file = File(seasons, name(key) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        if (now() - json.optLong("saved") > SEASON_TTL_MS) {
            drop(file, seen)
            return null
        }
        val list = json.optJSONArray("episodes") ?: return null
        return MetaSeasonJson.fromJson(list)
    }

    @Synchronized
    override fun putSeason(key: String, episodes: List<MetaEpisode>) {
        seasons.mkdirs()
        val list = MetaSeasonJson.toJson(episodes)
        val json = JSONObject().put("key", key).put("saved", now()).put("episodes", list)
        write(File(seasons, name(key) + ".json"), json.toString().toByteArray())
    }

    override fun episodeDays(id: String): Map<String, Int>? {
        val file = File(days, name(id) + ".json")
        if (!file.isFile) return null
        val seen = file.lastModified()
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val list = json.optJSONObject("days")
        val ttl = if (list == null) MetaKeep.EPISODE_DAYS_RETRY_MS else MetaKeep.EPISODE_DAYS_TTL_MS
        if (now() - json.optLong("saved") > ttl) {
            drop(file, seen)
            return null
        }
        if (list == null) return emptyMap()
        return list.keys().asSequence().mapNotNull { key -> validDay(list.optInt(key, Int.MIN_VALUE))?.let { key to it } }.toMap()
    }

    @Synchronized
    override fun putEpisodeDays(id: String, days: Map<String, Int>?) {
        this.days.mkdirs()
        val json = JSONObject().put("saved", now())
        if (days != null) json.put("days", JSONObject().also { list -> days.forEach { (key, day) -> list.put(key, day) } })
        write(File(this.days, name(id) + ".json"), json.toString().toByteArray())
    }

    @Synchronized
    override fun releaseAsks(day: Int): Int {
        if (!asks.isFile) return 0
        val json = runCatching { JSONObject(asks.readText()) }.getOrNull() ?: return 0
        return if (json.optInt("day") == day) json.optInt("asks").coerceAtLeast(0) else 0
    }

    @Synchronized
    override fun noteReleaseAsk(day: Int): Boolean {
        dir.mkdirs()
        val json = JSONObject().put("day", day).put("asks", releaseAsks(day) + 1)
        return write(asks, json.toString().toByteArray())
    }

    /** A picture fetched within [imageTtlMs], by its address. */
    override fun image(url: String): File? {
        val file = File(images, name(url))
        if (!file.isFile) return null
        val seen = file.lastModified()
        if (now() - seen > imageTtlMs) {
            drop(file, seen)
            return null
        }
        return file
    }

    @Synchronized
    override fun putImage(url: String, bytes: ByteArray): File {
        images.mkdirs()
        val file = File(images, name(url))
        // The picture is read back from this file, so here a failed write is the caller's to know.
        if (!write(file, bytes)) throw java.io.IOException("The picture could not be cached")
        file.setLastModified(now())
        trimImages(keep = file)
        return file
    }

    /**
     * The pictures back under [imageCapBytes], oldest fetched first. Without a cap a library of
     * a few hundred titles in the wide and original sizes a television asks for came to gigabytes
     * that no storage figure in the app accounted for (user, 2026-10-18).
     */
    private fun trimImages(keep: File) {
        // The folder is listed once, then the running total kept: listing and measuring a few
        // hundred files on every poster written held every other poster's read behind it.
        if (imageTotal >= 0) {
            imageTotal += keep.length()
            if (imageTotal <= imageCapBytes) return
        }
        val all = images.listFiles()?.filter { it.isFile } ?: return
        var total = all.sumOf { it.length() }
        imageTotal = total
        if (total <= imageCapBytes) return
        for (f in all.sortedBy { it.lastModified() }) {
            if (total <= imageCapBytes) break
            if (f == keep) continue
            val size = f.length()
            if (f.delete()) total -= size
        }
        imageTotal = total
    }

    /** Every entry past its TTL, deleted. Run once at start, off the main thread. */
    @Synchronized
    override fun prune() {
        answers.listFiles()?.forEach { f ->
            val json = runCatching { JSONObject(f.readText()) }.getOrNull()
            val ttl = if (json?.has("info") == true) foundTtlMs else missTtlMs
            if (json == null || now() - json.optLong("saved") > ttl) f.delete()
        }
        extras.listFiles()?.forEach { f ->
            val json = runCatching { JSONObject(f.readText()) }.getOrNull()
            if (json == null || now() - json.optLong("saved") > foundTtlMs) f.delete()
        }
        seasons.listFiles()?.forEach { f ->
            val json = runCatching { JSONObject(f.readText()) }.getOrNull()
            if (json == null || now() - json.optLong("saved") > SEASON_TTL_MS) f.delete()
        }
        days.listFiles()?.forEach { f -> if (now() - f.lastModified() > MetaKeep.EPISODE_DAYS_TTL_MS) f.delete() }
        images.listFiles()?.forEach { f -> if (now() - f.lastModified() > imageTtlMs) f.delete() }
        images.listFiles()?.maxByOrNull { it.lastModified() }?.let { trimImages(keep = it) }
    }

    /** What the cache holds on the disk, in bytes. */
    @Synchronized
    override fun bytes(): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** What the pictures alone take on the disk, in bytes: the posters and backdrops. */
    @Synchronized
    override fun imageBytes(): Long = images.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /**
     * The pictures only. The answers stay, so every title keeps its match and its overview and a
     * poster is fetched again only when it is next shown (Free up space, user 2026-10-18).
     */
    @Synchronized
    override fun purgeImages() {
        imageTotal = -1
        images.deleteRecursively()
    }

    /** Everything, answers and pictures. */
    @Synchronized
    override fun purge() {
        imageTotal = -1
        dir.deleteRecursively()
    }

    /**
     * Deletes an expired entry, unless a writer put a new one there since it was read ([seen]).
     * Reads take no lock: every write lands by a rename, so a reader sees a whole file or none,
     * and Home's threads no longer queue behind each other's parsing or a picture being written.
     */
    @Synchronized
    private fun drop(file: File, seen: Long) {
        if (file.lastModified() == seen) file.delete()
    }

    /** How [write] puts the temporary file in place. Only a test changes it. */
    internal var move: (File, File) -> Unit = { from, to ->
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /**
     * Writes through a temporary file. A full disk or a folder that went away means "not cached"
     * (HX10), never an exception out of a lookup that a tile or a page is waiting on; false then.
     * Windows refuses to replace a file a reader has open, so the move is tried a few times.
     */
    private fun write(file: File, bytes: ByteArray): Boolean {
        val temp = File(file.parentFile, file.name + ".tmp")
        return runCatching {
            temp.writeBytes(bytes)
            var attempt = 1
            while (true) {
                try {
                    move(temp, file)
                    break
                } catch (e: IOException) {
                    if (attempt++ >= MOVE_ATTEMPTS) throw e
                    Thread.sleep(MOVE_RETRY_MS)
                }
            }
            true
        }.getOrElse {
            com.tmplayer.platform.Logger.w("MetadataCache", "not cached: ${it.message}")
            temp.delete()
            false
        }
    }

    private fun name(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val MOVE_ATTEMPTS = 5
        private const val MOVE_RETRY_MS = 20L

        /** How long a season's episode list is trusted: see [season]. */
        const val SEASON_TTL_MS = MetaKeep.SEASON_TTL_MS

        const val DAY_MS = MetaKeep.DAY_MS
        const val MAX_TTL_MS = MetaKeep.MAX_TTL_MS
        const val FOUND_TTL_MS = MetaKeep.FOUND_TTL_MS
        const val MISS_TTL_MS = MetaKeep.MISS_TTL_MS
        const val SKIP_FOUND_TTL_MS = MetaKeep.SKIP_FOUND_TTL_MS
        const val SKIP_MISS_TTL_MS = MetaKeep.SKIP_MISS_TTL_MS

        /** [imageCapBytes] unless told otherwise: posters and backdrops for some hundreds of titles. */
        const val IMAGE_CAP_BYTES = 150L * 1024 * 1024
    }
}
