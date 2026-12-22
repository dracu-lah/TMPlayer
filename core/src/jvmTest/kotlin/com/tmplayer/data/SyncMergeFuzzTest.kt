package com.tmplayer.data

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The merge against random and broken files (HX96): seeded, so a failure names its seed. Whatever
 * the file in Saved Messages holds, reading it never throws, and merging what reads never loses an
 * entry of this device that no newer removal names.
 */
class SyncMergeFuzzTest {

    private val now = 1_780_000_000_000L

    private fun randomDoc(r: Random, account: Long = 1L): SyncDocument {
        fun at() = now - r.nextLong(0, 40L * 24 * 3600_000) + if (r.nextInt(20) == 0) r.nextLong(0, 3 * SyncDocuments.MAX_SKEW_MS) else 0
        fun msg() = r.nextLong(1, 40)
        val resume = List(r.nextInt(0, 25)) {
            val m = msg()
            ResumeRecord(
                chatId = -100L - r.nextInt(3), messageId = m, fileId = 5, title = "Video $m", chatTitle = "", sizeBytes = 1_000,
                durationSec = 600, positionMs = r.nextLong(0, 600_000), durationMs = 600_000, updatedAt = at(),
            )
        }
        val watched = List(r.nextInt(0, 20)) {
            val m = msg()
            WatchedRecord(chatId = -100L, messageId = m, fileId = 0, title = "Video $m", chatTitle = "", sizeBytes = 1, durationSec = 1, watchedAt = at(), manual = r.nextBoolean())
        }
        val later = List(r.nextInt(0, 15)) {
            val m = msg()
            WatchLaterRecord(
                chatId = -100L, messageId = m, fileId = 0, title = "Video $m", fileName = "", chatTitle = "", sizeBytes = 1,
                durationSec = 1, mimeType = "video/mp4", addedAt = at(),
            )
        }
        val favourites = List(r.nextInt(0, 6)) { r.nextLong(1, 10) to at() }.toMap()
        val removed = List(r.nextInt(0, 15)) {
            when (r.nextInt(4)) {
                0 -> SyncRemoval(SyncList.Resume, ProgressKeys.of(-100L - r.nextInt(3), msg()), at())
                1 -> SyncRemoval(SyncList.Watched, ProgressKeys.of(-100L, msg()), at())
                2 -> SyncRemoval(SyncList.WatchLater, ProgressKeys.of(-100L, msg()), at())
                else -> SyncRemoval(SyncList.Favourite, r.nextLong(1, 10).toString(), at())
            }
        }
        return SyncDocument(
            account = account, updatedAt = at(), appVersion = "t", resume = resume, watched = watched, watchLater = later,
            favourites = favourites, removed = removed, device = if (r.nextBoolean()) "Device ${r.nextInt(9)}" else "",
        )
    }

    /** Lists only, in a fixed order, for comparing merges. */
    private fun lists(d: SyncDocument) = listOf(
        d.resume.sortedWith(compareBy({ it.chatId }, { it.messageId })),
        d.watched.sortedBy { it.key },
        d.watchLater.sortedBy { it.id },
        d.favourites.toSortedMap(),
        d.removed.sortedWith(compareBy({ it.list.ordinal }, { it.key })),
    )

    @Test
    fun `the merge is the same in either order and twice is once`() {
        repeat(400) { seed ->
            val r = Random(seed)
            val a = randomDoc(r)
            val b = randomDoc(r)
            val ab = SyncDocuments.merge(a, b, now)
            val ba = SyncDocuments.merge(b, a, now)
            assertEquals(lists(ab), lists(ba), "seed $seed: order")
            assertEquals(lists(ab), lists(SyncDocuments.merge(ab, b, now)), "seed $seed: idempotent")
            // Through the file and back, nothing changes.
            val back = (SyncDocuments.decode(SyncDocuments.encode(ab).bytes, 1L) as SyncRead.Ok).doc
            assertEquals(lists(ab), lists(back), "seed $seed: round trip")
        }
    }

    @Test
    fun `nothing of this device is lost unless a removal newer than it says so`() {
        repeat(400) { seed ->
            val r = Random(seed + 10_000)
            val here = randomDoc(r)
            val file = randomDoc(r)
            val merged = SyncDocuments.merge(file, here, now)
            val apply = SyncDocuments.apply(here, merged)
            val removals = (here.removed + file.removed).groupBy { it.list to it.key }.mapValues { (_, all) -> all.maxOf { it.at } }
            fun clamp(at: Long) = if (at > now + SyncDocuments.MAX_SKEW_MS) now else at
            for (place in here.resume) {
                val key = ProgressKeys.of(place.chatId, place.messageId)
                if (key !in apply.resumeOut) continue
                // A watched mark no older than the place ends it too.
                if ((here.watched + file.watched).any { it.key == key && clamp(it.watchedAt) >= clamp(place.updatedAt) }) continue
                val removal = removals[SyncList.Resume to key] ?: error("seed $seed: $key dropped with no removal")
                assertTrue(clamp(removal) > clamp(place.updatedAt), "seed $seed: $key dropped by an older removal")
            }
            for (mark in here.watched) {
                if (mark.key !in apply.watchedOut) continue
                val removal = removals[SyncList.Watched to mark.key] ?: error("seed $seed: mark ${mark.key} dropped with no removal")
                assertTrue(clamp(removal) > clamp(mark.watchedAt), "seed $seed: mark dropped by an older removal")
            }
            // Every place of the merge is the newest either side held for that video.
            for (place in merged.resume) {
                val key = ProgressKeys.of(place.chatId, place.messageId)
                val newest = (here.resume + file.resume).filter { ProgressKeys.of(it.chatId, it.messageId) == key }.maxOf { clamp(it.updatedAt) }
                assertEquals(newest, place.updatedAt, "seed $seed: $key is not the newest place")
            }
        }
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    @Test
    fun `a broken, cut, flipped or foreign file never throws, and what reads still merges`() {
        val valid = SyncDocuments.encode(randomDoc(Random(1))).bytes
        val mine = randomDoc(Random(2))
        val shapes = mutableListOf<ByteArray>()
        val r = Random(3)
        repeat(200) {
            // Cut short, bits flipped, random bytes, random bytes with a gzip head.
            shapes += valid.copyOf(r.nextInt(0, valid.size))
            shapes += valid.copyOf().also { b -> repeat(r.nextInt(1, 8)) { b[r.nextInt(b.size)] = r.nextInt(256).toByte() } }
            shapes += r.nextBytes(r.nextInt(0, 400))
            shapes += byteArrayOf(0x1f, 0x8b.toByte()) + r.nextBytes(r.nextInt(0, 200))
        }
        val json = listOf(
            "{}", "[]", "null", "{\"format\":\"tmplayer-sync\"}", "{\"format\":\"tmplayer-sync\",\"version\":\"1\"}",
            "{\"format\":\"tmplayer-sync\",\"version\":1,\"resume\":{},\"watched\":7,\"watchLater\":[null,1,\"x\"],\"favourites\":[{\"chat\":\"a\"}],\"removed\":[{\"list\":\"resume\",\"key\":\"a_b\",\"at\":1}]}",
            "{\"format\":\"tmplayer-sync\",\"version\":1e308,\"account\":-1}",
            "{\"format\":\"tmplayer-sync\",\"version\":1,\"account\":99}",
            "{\"format\":\"tmplayer-sync\",\"version\":1,\"device\":{\"x\":1},\"updatedAt\":\"soon\",\"resume\":[{\"chat\":1,\"message\":2,\"file\":3,\"title\":\"x\",\"updatedAt\":9e18}]}",
            "[".repeat(100_000),
        )
        for (text in json) {
            shapes += text.encodeToByteArray()
            shapes += gzip(text.encodeToByteArray())
        }
        for ((i, bytes) in shapes.withIndex()) {
            val read = runCatching { SyncDocuments.decode(bytes, 1L) }.getOrElse { throw AssertionError("shape $i threw", it) }
            if (read !is SyncRead.Ok) continue
            val merged = SyncDocuments.merge(read.doc, mine, now)
            val apply = SyncDocuments.apply(mine, merged)
            // A file that reads but says nothing of removals takes nothing away here.
            if (read.doc.removed.isEmpty()) {
                val marked = (read.doc.watched + mine.watched).mapTo(HashSet()) { it.key }
                assertTrue((apply.resumeOut.keys - marked).isEmpty() && apply.watchedOut.isEmpty() && apply.favouritesOut.isEmpty(), "shape $i")
            }
            SyncDocuments.encode(merged)
        }
    }
}
