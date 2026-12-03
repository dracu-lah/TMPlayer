package com.tmplayer.data

import org.json.JSONException
import org.json.JSONObject

/** The viewer's answer when this device and the sync file disagree on the main things (HX96). */
enum class SyncChoice(val code: String) {
    /** Both kept, the newest of each video and line wins: the recommended answer. */
    Merge("merge"),

    /** This device's Continue watching, Watch later and favourites; what only the file had goes, here and on the other devices. */
    KeepHere("here"),

    /** The file's; what only this device had goes from it. */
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
) {
    fun encode(): String = JSONObject()
        .put("device", device.take(SyncConflicts.NAME_MAX))
        .put("at", at)
        .put("here", side(here))
        .put("there", side(there))
        .put("first", firstSync)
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
        )
    }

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
        SyncChoice.TakeThere -> local.copy(removed = local.removed + removalsFor(local, keys(remote), now)) to remote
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
