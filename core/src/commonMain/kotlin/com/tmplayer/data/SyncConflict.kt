package com.tmplayer.data

import org.json.JSONException
import org.json.JSONObject

/** The viewer's answer when this device and the sync file disagree on the main things (HX96). */
enum class SyncChoice(val code: String) {
    /** Both kept, the newest of each video and line wins: the recommended answer. */
    Merge("merge"),

    /** This device's Continue watching, Watch later and favourites; what only the file had goes, here and on the other devices. */
    KeepHere("here"),

    /** The file's; what only this device had goes, here and on the other devices. */
    TakeThere("there"),
    ;

    companion object {
        fun ofCode(code: String?): SyncChoice? = entries.firstOrNull { it.code == code }
    }
}

/** How many entries one side holds in each of the lists the viewer is asked about. */
data class SyncSide(val resume: Int = 0, val watchLater: Int = 0, val favourites: Int = 0) {
    val total: Int get() = resume + watchLater + favourites
}

/**
 * The viewer's answer kept until the sync that applies it goes through (HX96 review): a failed try
 * does not lose it, and the question is not asked again. [fileAt] is the time of the file it
 * answered ([SyncConflict.at]): once another device has written the file since, the answer no
 * longer fits what was shown, and the question is asked again. [answeredAt] tells the backup taken
 * for this answer ([SyncAnswerBackup]) from an older one.
 */
data class SyncAnswer(val choice: SyncChoice, val fileAt: Long, val answeredAt: Long) {
    fun encode(): String = "${choice.code}|$fileAt|$answeredAt"

    companion object {
        fun decode(text: String?): SyncAnswer? {
            val parts = text?.takeIf { it.length <= 100 }?.split('|') ?: return null
            if (parts.size != 3) return null
            return SyncAnswer(
                choice = SyncChoice.ofCode(parts[0]) ?: return null,
                fileAt = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null,
                answeredAt = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null,
            )
        }
    }
}

/**
 * This device and the sync file disagree on the main things (HX96): the question put to the viewer,
 * with what each side holds. [device] is the name of the device that wrote the file last (blank
 * when a build that did not write it did), [at] when it did. Kept in the settings until answered, so
 * the question survives the app closing.
 */
data class SyncConflict(
    val device: String,
    val at: Long,
    val here: SyncSide,
    val there: SyncSide,
    /** This device had never synced before (or turned sync on again): the first sync with local history. */
    val firstSync: Boolean,
    /**
     * What only this device holds and what only the file holds (HX96 review): what "Use the other
     * device" and "Use this device" would take away from every device, said before either is done.
     * Null for a question stored by a build that did not count it.
     */
    val onlyHere: SyncSide? = null,
    val onlyThere: SyncSide? = null,
) {
    /** What [choice] takes away from all the devices, or null when it takes nothing or is not known. */
    fun removes(choice: SyncChoice): SyncSide? = when (choice) {
        SyncChoice.Merge -> null
        SyncChoice.KeepHere -> onlyThere
        SyncChoice.TakeThere -> onlyHere
    }

    fun encode(): String = JSONObject()
        .put("device", device.take(SyncConflicts.NAME_MAX))
        .put("at", at)
        .put("here", side(here))
        .put("there", side(there))
        .put("first", firstSync)
        .apply { onlyHere?.let { put("onlyHere", side(it)) } }
        .apply { onlyThere?.let { put("onlyThere", side(it)) } }
        .toString()

    private fun side(s: SyncSide) = JSONObject().put("resume", s.resume).put("later", s.watchLater).put("favourites", s.favourites)

    companion object {
        /** Null for anything that is not a conflict this build wrote: a missing, cut or garbage line. */
        fun decode(text: String?): SyncConflict? {
            if (text.isNullOrBlank() || text.length > 4_000) return null
            val root = try {
                JSONObject(text)
            } catch (_: JSONException) {
                return null
            } catch (_: StackOverflowError) {
                return null
            }
            fun count(o: JSONObject?, name: String) = ((o?.opt(name) as? Number)?.toLong() ?: 0L).coerceIn(0L, 1_000_000L).toInt()
            fun side(name: String): SyncSide? {
                val o = root.opt(name) as? JSONObject ?: return null
                return SyncSide(count(o, "resume"), count(o, "later"), count(o, "favourites"))
            }
            return SyncConflict(
                device = (root.opt("device") as? String).orEmpty().take(SyncConflicts.NAME_MAX),
                at = (root.opt("at") as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L,
                here = side("here") ?: return null,
                there = side("there") ?: return null,
                firstSync = root.opt("first") as? Boolean ?: false,
                onlyHere = side("onlyHere"),
                onlyThere = side("onlyThere"),
            )
        }
    }
}

/**
 * When to ask, and what each answer does to the two sides before the usual merge. Pure, so every
 * rule is tested without Telegram ([ResumeSync] reads and writes).
 *
 * Asked about: Continue watching, Watch later and favourite chats, the lists a viewer sees first.
 * Watched marks, bookmarks, corrections and named lists are always merged: losing one of those
 * to a choice about rows would surprise.
 *
 * - The first sync on a device that has lists of its own, when the file holds something this
 *   device lacks and this device holds something the file lacks.
 * - Any later sync, when each side holds [BIG] or more entries the other lacks (a device away for
 *   weeks, or the file deleted and started again by another device).
 *
 * Entries the other side says it removed are no difference: the merge already knows what to do.
 */
object SyncConflicts {

    /** Entries only one side has, on each side, for a later sync to ask. */
    const val BIG = 10

    /** A device name is kept to this. */
    const val NAME_MAX = 40

    fun check(local: SyncDocument, remote: SyncDocument, base: SyncBase): SyncConflict? {
        val here = keys(local)
        val there = keys(remote)
        if (here.isEmpty() || there.isEmpty()) return null
        val removedThere = remote.removed.mapTo(HashSet()) { it.list to it.key }
        val removedHere = local.removed.mapTo(HashSet()) { it.list to it.key }
        val onlyHere = here.filter { it !in there && it !in removedThere }
        val onlyThere = there.filter { it !in here && it !in removedHere }
        val first = base.at <= 0L
        val ask = if (first) onlyHere.isNotEmpty() && onlyThere.isNotEmpty() else onlyHere.size >= BIG && onlyThere.size >= BIG
        if (!ask) return null
        return SyncConflict(
            device = remote.device.trim().take(NAME_MAX),
            at = remote.updatedAt.coerceAtLeast(0L),
            here = side(local),
            there = side(remote),
            firstSync = first,
            onlyHere = sideOf(onlyHere),
            onlyThere = sideOf(onlyThere),
        )
    }

    private fun sideOf(keys: List<Pair<SyncList, String>>) = SyncSide(
        resume = keys.count { it.first == SyncList.Resume },
        watchLater = keys.count { it.first == SyncList.WatchLater },
        favourites = keys.count { it.first == SyncList.Favourite },
    )

    /**
     * The two sides for a sync while a question waits (HX96 review): what loses nothing comes in.
     * Of the main lists only the entries both sides hold (the newest of each wins); every other
     * list joins; no removal of either side is taken in or written. What only one side holds is
     * the question's, and stays out until it is answered.
     */
    fun pullOnly(local: SyncDocument, remote: SyncDocument): Pair<SyncDocument, SyncDocument> {
        val here = keys(local)
        return local.copy(removed = emptyList()) to remote.copy(
            resume = remote.resume.filter { (SyncList.Resume to ProgressKeys.of(it.chatId, it.messageId)) in here },
            watchLater = remote.watchLater.filter { (SyncList.WatchLater to it.id) in here },
            favourites = remote.favourites.filterKeys { (SyncList.Favourite to it.toString()) in here },
            removed = emptyList(),
        )
    }

    /**
     * What a backup before a destructive answer keeps ([SyncAnswerBackup]): the main lists of both
     * sides, the newest of each entry, no removals, nothing else. Restoring it puts back whatever
     * either answer took away.
     */
    fun snapshot(local: SyncDocument, remote: SyncDocument, now: Long): SyncDocument {
        fun main(doc: SyncDocument) = SyncDocument(account = doc.account, resume = doc.resume, watchLater = doc.watchLater, favourites = doc.favourites)
        return SyncDocuments.merge(main(local), main(remote), now).copy(account = local.account, updatedAt = now)
    }

    /**
     * [snapshot] as a restore offers it to the merge: every entry dated just now, the order kept
     * (the newest first, a millisecond apart), so it is newer than the removals the answer wrote.
     */
    fun restored(snapshot: SyncDocument, now: Long): SyncDocument = SyncDocument(
        account = snapshot.account,
        updatedAt = now,
        resume = snapshot.resume.sortedByDescending { it.updatedAt }.mapIndexed { i, r -> r.copy(updatedAt = now - i) },
        watchLater = snapshot.watchLater.sortedByDescending { it.addedAt }.mapIndexed { i, l -> l.copy(addedAt = now - i) },
        favourites = snapshot.favourites.mapValues { now },
    )

    /**
     * The two sides as the merge is to see them for [choice]: [SyncChoice.KeepHere] puts a removal in
     * the file for each main entry only it has, [SyncChoice.TakeThere] one in this device's side for
     * each main entry only this device has. The merge and its apply then do the rest, and the other
     * devices follow at their next sync. Each removal is newer than the entry it removes, never more
     * than a clock's slack ahead of [now].
     */
    fun resolve(choice: SyncChoice, local: SyncDocument, remote: SyncDocument, now: Long): Pair<SyncDocument, SyncDocument> = when (choice) {
        SyncChoice.Merge -> local to remote
        SyncChoice.KeepHere -> local to remote.copy(removed = remote.removed + removalsFor(remote, keys(local), now))
        SyncChoice.TakeThere -> {
            // What the file holds is what was chosen: this device's own noted removals of it give way.
            val there = keys(remote)
            local.copy(removed = local.removed.filter { (it.list to it.key) !in there } + removalsFor(local, there, now)) to remote
        }
    }

    /** A removal for every main entry of [doc] whose key is not in [keep]. */
    private fun removalsFor(doc: SyncDocument, keep: Set<Pair<SyncList, String>>, now: Long): List<SyncRemoval> {
        val limit = now + SyncDocuments.MAX_SKEW_MS
        fun at(entry: Long) = maxOf(now, entry + 1).coerceAtMost(limit)
        return buildList {
            for (r in doc.resume) {
                val key = ProgressKeys.of(r.chatId, r.messageId)
                if ((SyncList.Resume to key) !in keep) add(SyncRemoval(SyncList.Resume, key, at(r.updatedAt)))
            }
            for (l in doc.watchLater) if ((SyncList.WatchLater to l.id) !in keep) add(SyncRemoval(SyncList.WatchLater, l.id, at(l.addedAt)))
            for ((id, starred) in doc.favourites) {
                if ((SyncList.Favourite to id.toString()) !in keep) add(SyncRemoval(SyncList.Favourite, id.toString(), at(starred)))
            }
        }
    }

    private fun keys(doc: SyncDocument): Set<Pair<SyncList, String>> = buildSet {
        doc.resume.forEach { add(SyncList.Resume to ProgressKeys.of(it.chatId, it.messageId)) }
        doc.watchLater.forEach { add(SyncList.WatchLater to it.id) }
        doc.favourites.keys.forEach { add(SyncList.Favourite to it.toString()) }
    }

    private fun side(doc: SyncDocument) = SyncSide(doc.resume.size, doc.watchLater.size, doc.favourites.size)
}
