package com.tmplayer.data

import com.tmplayer.data.RarFixtures.Entry
import com.tmplayer.i18n.L
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A video stored over a RAR set's volumes (`Name.part1.rar` to `.partN.rar`, Q8): followed volume
 * to volume, played up to a volume not in hand, and named when it cannot play.
 */
class RarVolumesTest {

    private class Bytes(val data: ByteArray) : ZipSource {
        override val size get() = data.size.toLong()
        override suspend fun read(offset: Long, length: Int): ByteArray? {
            if (offset < 0 || offset > data.size) return null
            return data.copyOfRange(offset.toInt(), minOf(data.size.toLong(), offset + length).toInt())
        }
    }

    private fun payload(size: Int, seed: Int = 1) = Random(seed).nextBytes(size)

    private val builders: Map<String, (Array<out Entry>) -> ByteArray> = mapOf(
        "RAR 4" to { entries -> RarFixtures.rar4(*entries) },
        "RAR 5" to { entries -> RarFixtures.rar5(*entries) },
    )

    /**
     * [video] stored over [cuts].size + 1 volumes, as WinRAR writes them: an .nfo first in volume
     * one, then the video's part in each volume, flagged as going on and coming from.
     */
    private fun volumes(build: (Array<out Entry>) -> ByteArray, video: ByteArray, cuts: List<Int>, method: Int = 0, encrypted: Boolean = false): List<ByteArray> {
        val bounds = listOf(0) + cuts + video.size
        val count = bounds.size - 1
        return (0 until count).map { index ->
            val part = video.copyOfRange(bounds[index], bounds[index + 1])
            val entry = Entry(
                "Release.2160p/Release.2160p.mkv",
                part,
                unpacked = video.size.toLong(),
                method = method,
                encrypted = encrypted,
                splitBefore = index > 0,
                splitAfter = index < count - 1,
            )
            if (index == 0) build(arrayOf(Entry("Release.2160p/info.nfo", payload(300, 9)), entry)) else build(arrayOf(entry))
        }
    }

    private fun played(joined: ByteArray, windows: List<ArchiveSlice>): ByteArray =
        windows.fold(ByteArray(0)) { out, w -> out + joined.copyOfRange(w.start.toInt(), (w.start + w.length).toInt()) }

    @Test
    fun `a stored video over every volume plays joined, its bytes exactly`() = builders.forEach { (version, build) ->
        runBlocking {
            val video = payload(150_000, 3)
            val sets = volumes(build, video, listOf(60_000, 120_000))
            val joined = sets.reduce { a, b -> a + b }
            val opened = ArchiveWindows.open(Bytes(joined), sets.map { it.size.toLong() })
            val plays = assertIs<ArchiveWindows.Opened.Plays>(opened, version)
            assertEquals(3, plays.windows.size, version)
            assertContentEquals(video, played(joined, plays.windows), version)
            assertEquals("Release.2160p.mkv", plays.name, version)
            assertNull(plays.notice, version)
        }
    }

    @Test
    fun `a set whose later volumes are not in hand plays up to them and says which`() = builders.forEach { (version, build) ->
        runBlocking {
            val video = payload(150_000, 4)
            val sets = volumes(build, video, listOf(50_000, 100_000)).take(2)
            val joined = sets.reduce { a, b -> a + b }
            val plays = assertIs<ArchiveWindows.Opened.Plays>(ArchiveWindows.open(Bytes(joined), sets.map { it.size.toLong() }), version)
            assertContentEquals(video.copyOf(100_000), played(joined, plays.windows), version)
            assertEquals(L.playerRarPartMissing(3), plays.notice, version)
        }
    }

    @Test
    fun `the first volume alone, stored, plays its part (The Pirates in Deon's Chat)`() = builders.forEach { (version, build) ->
        runBlocking {
            val video = payload(90_000, 5)
            val first = volumes(build, video, listOf(45_000)).first()
            val verdict = ZipArchive.inspect(Bytes(first))
            assertEquals(ZipVerdict.Kind.Playable, verdict.kind, version)
            assertEquals(2, verdict.missingPart, version)
            val plays = assertIs<ArchiveWindows.Opened.Plays>(ArchiveWindows.open(Bytes(first)), version)
            assertContentEquals(video.copyOf(45_000), played(first, plays.windows), version)
            assertEquals(L.playerRarPartMissing(2), plays.notice, version)
        }
    }

    @Test
    fun `a later volume without the first says the set starts elsewhere`() = builders.forEach { (version, build) ->
        runBlocking {
            val second = volumes(build, payload(90_000, 6), listOf(30_000, 60_000))[1]
            val verdict = ZipArchive.inspect(Bytes(second))
            assertEquals(ZipVerdict.Kind.Volumes, verdict.kind, version)
            assertEquals(L.playerRarFirstMissing, verdict.reason, version)
            val refused = assertIs<ArchiveWindows.Opened.Refused>(ArchiveWindows.open(Bytes(second), listOf(second.size.toLong())), version)
            assertEquals(L.playerRarFirstMissing, refused.reason, version)
        }
    }

    @Test
    fun `a compressed or locked set is named, never played`() = builders.forEach { (version, build) ->
        runBlocking {
            val packed = volumes(build, payload(60_000, 7), listOf(30_000), method = 3)
            val compressed = ArchiveWindows.open(Bytes(packed.reduce { a, b -> a + b }), packed.map { it.size.toLong() })
            assertEquals(L.playerRarCompressed, assertIs<ArchiveWindows.Opened.Refused>(compressed, version).reason, version)
            val locked = volumes(build, payload(60_000, 8), listOf(30_000), encrypted = true)
            val refused = ArchiveWindows.open(Bytes(locked.reduce { a, b -> a + b }), locked.map { it.size.toLong() })
            assertEquals(L.playerRarEncrypted, assertIs<ArchiveWindows.Opened.Refused>(refused, version).reason, version)
            assertFalse(refused.retryable)
        }
    }

    @Test
    fun `a whole RAR named as a set's first volume plays as one`() = runBlocking {
        val video = payload(40_000, 10)
        val whole = RarFixtures.rar5(Entry("Film.1080p.mkv", video))
        val plays = assertIs<ArchiveWindows.Opened.Plays>(ArchiveWindows.open(Bytes(whole), listOf(whole.size.toLong())))
        assertContentEquals(video, played(whole, plays.windows))
    }

    @Test
    fun `sizes that do not fit, parts that do not add up, and garbage are unreadable, never a crash`() = runBlocking {
        val video = payload(80_000, 11)
        val sets = volumes(builders.getValue("RAR 5"), video, listOf(40_000))
        val joined = sets.reduce { a, b -> a + b }
        // Volume sizes larger than the bytes, none at all, a zero.
        for (sizes in listOf(listOf(joined.size.toLong(), 1L), emptyList(), listOf(0L, joined.size.toLong()), listOf(-5L))) {
            assertIs<ArchiveWindows.Opened.Refused>(ArchiveWindows.open(Bytes(joined), sizes), "$sizes")
        }
        // The two volumes handed in the wrong order: the second has no start.
        val swapped = sets[1] + sets[0]
        assertIs<ArchiveWindows.Opened.Refused>(ArchiveWindows.open(Bytes(swapped), listOf(sets[1].size.toLong(), sets[0].size.toLong())))
        // A second volume that holds another file: the video cannot be followed.
        val other = RarFixtures.rar5(Entry("Other.mkv", payload(40_000), unpacked = 80_000, splitBefore = true))
        val mixed = sets[0] + other
        assertIs<ArchiveWindows.Opened.Refused>(ArchiveWindows.open(Bytes(mixed), listOf(sets[0].size.toLong(), other.size.toLong())))
        // A last volume whose part is short of the video.
        val short = RarFixtures.rar5(Entry("Release.2160p/Release.2160p.mkv", payload(10_000), unpacked = 80_000, splitBefore = true))
        val cut = sets[0] + short
        assertIs<ArchiveWindows.Opened.Refused>(ArchiveWindows.open(Bytes(cut), listOf(sets[0].size.toLong(), short.size.toLong())))
        // Random bytes as volumes.
        val random = Random(12)
        repeat(300) {
            val a = RarFixtures.rar5(Entry("a.mkv", ByteArray(0))).copyOf(8) + random.nextBytes(random.nextInt(0, 400))
            val b = random.nextBytes(random.nextInt(1, 400))
            ArchiveWindows.open(Bytes(a + b), listOf(a.size.toLong(), b.size.toLong()))
        }
        assertTrue(true)
    }

    @Test
    fun `a whole stored video beats a small split sample beside it`() = builders.forEach { (version, build) ->
        runBlocking {
            val film = payload(120_000, 13)
            val archive = build(
                arrayOf(Entry("Sample/sample.mkv", payload(2_000, 14), unpacked = 5_000, splitAfter = true), Entry("Film.2160p.mkv", film)),
            )
            val verdict = ZipArchive.inspect(Bytes(archive))
            assertEquals(ZipVerdict.Kind.Playable, verdict.kind, version)
            assertEquals("Film.2160p.mkv", verdict.entry?.name, version)
            assertEquals(0, verdict.missingPart, version)
            val plays = assertIs<ArchiveWindows.Opened.Plays>(ArchiveWindows.open(Bytes(archive), listOf(archive.size.toLong())), version)
            assertContentEquals(film, played(archive, plays.windows), version)
            assertNull(plays.notice, version)
        }
    }

    @Test
    fun `a volume of unknown size ends the set there, as a gap does`() = builders.forEach { (version, build) ->
        runBlocking {
            val video = payload(150_000, 15)
            val sets = volumes(build, video, listOf(50_000, 100_000))
            val joined = sets.reduce { a, b -> a + b }
            val sizes = listOf(sets[0].size.toLong(), sets[1].size.toLong(), 0L)
            val plays = assertIs<ArchiveWindows.Opened.Plays>(ArchiveWindows.open(Bytes(joined), sizes), version)
            assertContentEquals(video.copyOf(100_000), played(joined, plays.windows), version)
            assertEquals(L.playerRarPartMissing(3), plays.notice, version)
            // The first volume of unknown size leaves nothing to start from.
            assertIs<ArchiveWindows.Opened.Refused>(ArchiveWindows.open(Bytes(joined), listOf(0L, sets[1].size.toLong())), version)
        }
    }

    // ---- names: a RAR set is one video, a set's volume opens in the player -------------------------

    @Test
    fun `a RAR set's volumes are pieces of one video and open in the player`() {
        val piece = SplitPieces.pieceOf("Saw.VI.2009.2160p.UHD.BluRay.part01.rar")
        assertEquals("Saw.VI.2009.2160p.UHD.BluRay.rar", piece?.base)
        assertEquals(1, piece?.number)
        assertEquals(true, piece?.rarVolume)
        assertEquals(11, SplitPieces.pieceOf("Saw.VI.2009.2160p.UHD.BluRay.part11.rar")?.number)
        assertTrue(Archives.opensAsContainer("Saw.VI.2009.2160p.UHD.BluRay.part02.rar"))
        assertNull(Archives.blockedOnOpen("Saw.VI.2009.2160p.UHD.BluRay.part02.rar"))
        assertTrue(ArchiveWindows.isRarVolume("Saw.VI.part3.rar"))
        assertFalse(ArchiveWindows.isRarVolume("Saw.VI.2160p.rar"))
        assertFalse(ArchiveWindows.isRarVolume("Saw.VI.2160p.rar.001"))
        // Old style volumes are not followed: named, as before.
        assertNull(SplitPieces.pieceOf("Saw.VI.2160p.r00"))
        assertFalse(Archives.opensAsContainer("Saw.VI.2160p.r00"))
        // A title with "Part" in it is no volume.
        assertNull(SplitPieces.pieceOf("Indie Top Part2-part1.rar"))
    }

    @Test
    fun `a release-named set is listed as one video with its small last part (T5)`() {
        val gb = 1_540_000_000L
        val names = (1..4).map { "Saw.VI.2009.2160p.UHD.BluRay.part$it.rar" }
        val items = names.mapIndexed { index, name ->
            MediaItem(
                chatId = 1, messageId = 10L + index, fileId = 100 + index, title = name, sizeBytes = if (index == 3) 187_000_000 else gb,
                durationSec = 0, mimeType = "application/x-rar-compressed", thumbnailFileId = 0, miniThumbnail = null, date = 1_000 + index, fileName = name,
            )
        }
        names.forEachIndexed { index, name -> assertTrue(MediaText.looksLikeVideoArchive(name, items[index].sizeBytes), name) }
        val joined = SplitPieces.join(items)
        assertEquals(1, joined.size)
        assertEquals(4, joined.single().pieces.size)
        assertEquals(L.gridPartsCount(4), Archives.badge(joined.single()))
        // A part missing says which, as for any cut video.
        val gap = SplitPieces.join(items.filterIndexed { index, _ -> index != 1 })
        assertEquals(L.gridPieceMissing(number = 2, total = 4), SplitPieces.missingLine(gap.single()))
    }
}
