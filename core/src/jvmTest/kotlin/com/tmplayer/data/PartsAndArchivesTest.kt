package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Videos cut into parts and videos packed in archives, as chats really post them (issue 44 and the
 * chats that post their videos in parts): which names are which, the badge each wears, and that a
 * chat paged three searches at a time lists its videos newest first with every part in place.
 */
class PartsAndArchivesTest {

    @After
    fun forget() = VideoCorrections.set(emptyMap())

    private var nextId = 1L

    private fun file(
        fileName: String,
        size: Long = 1_000 * MB,
        mime: String = "application/octet-stream",
        id: Long = nextId++,
        date: Int = (id * 10).toInt(),
    ) = MediaItem(
        chatId = 9,
        messageId = id,
        fileId = id.toInt() + 5_000,
        title = fileName,
        sizeBytes = size,
        durationSec = 0,
        mimeType = mime,
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = date,
        fileName = fileName,
    )

    // ---- names: video, piece or archive --------------------------------------------------------

    @Test
    fun `parts of a cut video are videos, never archives`() {
        listOf(
            "Darkness.2024.2160p.WEB-DL.DDP5.1.HEVC.mkv.001",
            "Darkness.2024.2160p.WEB-DL.DDP5.1.HEVC.mkv.002",
            "Darkness 2024 1080p.mp4.01",
            "Darkness.2024.2160p.WEB-DL.part001",
            "Darkness.2024.2160p.WEB-DL.part7",
            "Darkness.2024.1080p.mkv.part3",
            "Darkness.2024.1080p.part002.mkv",
            "Darkness.2024.1080p.zip.004",
        ).forEach { name ->
            assertTrue(name, MediaText.looksLikeVideo(name, "application/octet-stream") || MediaText.looksLikeVideoArchive(name, 4_000 * MB))
            assertNotNull(name, SplitPieces.pieceOf(name))
            assertFalse(name, SplitPieces.isArchiveVolume(name) && !name.endsWith(".zip.004"))
        }
    }

    @Test
    fun `volumes of an archive are archives, never videos`() {
        listOf(
            "Darkness.2024.1080p.r00",
            "Darkness.2024.1080p.r12",
            "Darkness.2024.1080p.z01",
            "Darkness.2024.1080p.7z.001",
            "Darkness.2024.1080p.tar.gz",
        ).forEach { name ->
            assertFalse(name, MediaText.looksLikeVideo(name, "application/octet-stream"))
            assertNotNull(name, Archives.kindOf(name))
            assertTrue(name, Archives.worthListing(name, 2_000 * MB))
            // Old style volumes (.r00) are pieces of a RAR set now ([SplitPiece.rarVolume]); the rest are not.
            if (SplitPieces.pieceOf(name)?.rarVolume != true) assertNull(name, SplitPieces.pieceOf(name))
        }
        // A RAR set's volume is never a video by itself either, though it is a piece of its set (Q8).
        for (name in listOf("Darkness.2024.1080p.part1.rar", "Darkness.2024.1080p.part02.rar")) {
            assertFalse(name, MediaText.looksLikeVideo(name, "application/octet-stream"))
            assertEquals(name, true, SplitPieces.pieceOf(name)?.rarVolume)
        }
    }

    @Test
    fun `a part with a title that says part 2 of 5 is an ordinary video with a badge`() {
        assertTrue(MediaText.looksLikeVideo("Darkness Part 2 of 5 (2024) 1080p.mkv", ""))
        assertNull(SplitPieces.pieceOf("Darkness Part 2 of 5 (2024) 1080p.mkv"))
        assertEquals("Part 2 of 5", Archives.badge("Darkness Part 2 of 5 (2024) 1080p.mkv"))
        assertEquals("Part 2 of 5", Archives.badge("Darkness.Part.2.of.5.mkv"))
        assertEquals("Part 2 of 5", Archives.badge("Darkness - Part 2/5.mkv"))
    }

    // ---- badges --------------------------------------------------------------------------------

    @Test
    fun `badge names archives and parts in one word or two`() {
        assertEquals("RAR", Archives.badge("Darkness.2024.1080p.part1.rar"))
        assertEquals("RAR", Archives.badge("Darkness.2024.1080p.r00"))
        assertEquals("ZIP", Archives.badge("Darkness.2024.1080p.zip"))
        assertEquals("ZIP", Archives.badge("Darkness.2024.1080p.z01"))
        assertEquals("7z", Archives.badge("Darkness.2024.1080p.7z.001"))
        assertEquals("Archive", Archives.badge("backup.tar.gz"))
        assertEquals("Part 2", Archives.badge("Darkness.2024.1080p.mkv.002"))
        assertEquals("Part 2 of 5", Archives.badge("Darkness.2024.1080p.mkv.002", total = 5))
        assertEquals("Part 7", Archives.badge("Darkness.2024.2160p.part007"))
        assertNull(Archives.badge("Darkness.2024.1080p.mkv"))
        assertNull(Archives.badge("Night.Train.1080"))
        assertNull(Archives.badge(""))
        // A total that cannot be one (below the number, or absurd) is not said.
        assertEquals("Part 6", Archives.badge("Darkness.2024.2160p.part006", total = 3))
        assertEquals("Part 2", Archives.badge("Darkness.2024.mkv.002", total = 5_000))
    }

    @Test
    fun `badge of a tile says how many parts and how many are here`() {
        val whole = (1..5).map { file("Darkness.2024.1080p.mkv.%03d".format(it), size = 3_900 * MB, id = 100L + it) }
        assertEquals("5 parts", Archives.badge(SplitPieces.joined(whole)))
        val gap = listOf(whole[0], whole[1], whole[3], whole[4])
        assertEquals("4 of 5 parts", Archives.badge(SplitPieces.joined(gap)))
        // A piece the grid leaves as an ordinary file wears nothing; a plain video nothing either.
        assertNull(Archives.badge(file("Night.Train.2019.1080p.001", size = 10 * MB)))
        assertNull(Archives.badge(file("Night.Train.2019.1080p.mkv", mime = "video/x-matroska")))
        assertEquals("ZIP", Archives.badge(file("Night.Train.2019.1080p.mkv.zip", size = 2_000 * MB, mime = "application/zip")))
    }

    @Test
    fun `selection says what is mixed in and what cannot be picked`() {
        val whole = (1..3).map { file("Darkness.2024.1080p.mkv.%03d".format(it), size = 3_900 * MB) }
        val cut = SplitPieces.joined(whole)
        val plain = file("Night.Train.2019.1080p.mkv", mime = "video/x-matroska")
        fun archive(id: Long) = ArchiveFile(9, id, id.toInt(), "Colony.1080p.part$id.rar", 2_000 * MB, 0, ArchiveKind.Rar, volume = true)
        val mix = SelectionMix.of(listOf(cut, plain), listOf(archive(1), archive(2)))
        assertEquals(2, mix.archives)
        assertEquals(1, mix.cutVideos)
        assertTrue(mix.any)
        assertEquals(false, SelectionMix.of(listOf(plain), emptyList()).any)
        assertNull(SelectionMix.of(listOf(plain), emptyList()).note)
        assertNotNull(mix.note)
        assertTrue(SelectionMix.pickable(cut))
        assertTrue(SelectionMix.pickable(plain))
        // A lone piece that the listing did not join plays nothing: not tickable.
        assertFalse(SelectionMix.pickable(whole[1]))
    }

    // ---- a cut video sits where its newest piece is --------------------------------------------

    @Test
    fun `a joined video carries the date of its newest piece`() {
        // Listed newest first, as a chat is; an old video lies between the pieces' dates.
        val pieces = (1..4).map { n -> file("Darkness.2024.1080p.mkv.%03d".format(n), size = 3_900 * MB, id = 200L + n, date = 1_000 + n) }
        val old = file("Old.Film.1999.720p.mkv", mime = "video/x-matroska", id = 150, date = 500)
        val listed = SplitPieces.join(pieces.reversed() + old)
        assertEquals(2, listed.size)
        val joined = listed.first()
        assertEquals(4, joined.pieces.size)
        assertEquals(1_004, joined.date)
        assertEquals(listed.map { it.date }, listed.map { it.date }.sortedDescending())
    }

    @Test
    fun `parts among normal videos in any order arrange newest first`() {
        val items = ArrayList<MediaItem>()
        var id = 1L
        fun add(name: String, size: Long = 1_500 * MB, mime: String = "video/x-matroska") = items.add(file(name, size, mime, id = id, date = (id * 100).toInt())).also { id++ }
        add("Alpha.2018.1080p.BluRay.mkv")
        (1..4).forEach { add("Darkness.2024.2160p.WEB-DL.HEVC.mkv.%03d".format(it), 3_900 * MB, "application/octet-stream") }
        add("Bravo.2020.720p.mkv")
        // Posted out of order, with another set's parts between them.
        listOf(3, 1, 2).forEach { add("Eclipse.2023.1080p.WEB.part%03d".format(it), 3_900 * MB, "application/octet-stream") }
        add("Charlie.2021.1080p.mkv")
        add("Delta.2022.1080p.mkv.001", 100 * MB, "application/octet-stream")
        val listed = items.sortedByDescending { it.messageId }
        val files = SeriesShelf.arrange(listed).filterIsInstance<ShelfEntry.File>().map { it.item }
        // One entry per video: 4 plain + the two cut videos (the lone Delta piece is a set of one).
        assertEquals(6, files.size)
        assertEquals(files.map { it.date }, files.map { it.date }.sortedDescending())
        val darkness = files.single { it.fileName.startsWith("Darkness") }
        assertEquals(listOf(1, 2, 3, 4), darkness.pieces.map { it.splitPiece!!.number })
        val eclipse = files.single { it.fileName.startsWith("Eclipse") }
        assertEquals(listOf(1, 2, 3), eclipse.pieces.map { it.splitPiece!!.number })
        assertEquals(eclipse.pieces.maxOf { it.date }, eclipse.date)
    }

    // ---- a chat paged three searches at a time -------------------------------------------------

    private enum class Kind { Video, Document, Animation }

    private class Msg(val id: Long, val kind: Kind, val item: MediaItem?)

    /**
     * A chat of [count] messages, newest at the top. Documents dominate (PDFs, archives, the parts
     * of cut videos), videos are sparse, as in a chat that posts its long videos as files; every
     * [bursts] messages a run of cut-video parts is posted.
     */
    private fun chat(count: Int = 900): List<Msg> {
        val out = ArrayList<Msg>()
        var set = 0
        var part = 0
        for (n in 1..count) {
            val id = n.toLong() * 1_048_576
            val msg = when {
                n % 97 in 40..46 -> {
                    // A cut video's parts, seven in a row.
                    if (n % 97 == 40) set++
                    part = n % 97 - 39
                    val name = "Darkness.S%02d.2024.2160p.WEB-DL.HEVC.mkv.%03d".format(set, part)
                    Msg(id, Kind.Document, file(name, 3_900 * MB, "application/octet-stream", id = id, date = n * 60))
                }
                n % 5 == 0 -> Msg(id, Kind.Video, file("Clip.$n.1080p.mp4", 800 * MB, "video/mp4", id = id, date = n * 60))
                n % 11 == 0 -> Msg(id, Kind.Animation, file("anim$n.mp4", 3 * MB, "video/mp4", id = id, date = n * 60))
                n % 7 == 0 -> Msg(id, Kind.Document, null)
                n % 3 == 0 -> Msg(id, Kind.Document, file("Feature.$n.2021.1080p.mkv", 2_000 * MB, "video/x-matroska", id = id, date = n * 60))
                else -> Msg(id, Kind.Document, null)
            }
            out += msg
        }
        return out
    }

    /** One filter's page as TDLib answers it: the newest [limit] messages at or before [from] (0 is the newest), and where the next page starts. */
    private fun ask(messages: List<Msg>, kind: Kind, from: Long, limit: Int): PageHorizon.Read {
        val matching = messages.filter { it.kind == kind }
            .filter { from == 0L || it.id <= from }
            .sortedByDescending { it.id }
        val page = matching.take(limit)
        val more = matching.size > limit
        val next = if (more) page.last().id else 0L
        return PageHorizon.Read(page.mapNotNull { it.item }, next, done = !more)
    }

    private fun lanesOf(c: MediaCursors) = listOf(
        PageHorizon.Lane(c.video, c.videoDone),
        PageHorizon.Lane(c.document, c.documentDone),
        PageHorizon.Lane(c.animation, c.animationDone),
    )

    /** What the 1.29.0 listing did: every search read each page, and each page was appended as it came. */
    private fun pagedAsBefore(messages: List<Msg>, limit: Int): List<MediaItem> {
        var c = MediaCursors()
        var listed = emptyList<MediaItem>()
        var pages = 0
        while (!c.allDone && pages++ < 200) {
            val reads = Kind.entries.mapIndexed { i, kind ->
                val done = lanesOf(c)[i].done
                if (done) null else ask(messages, kind, lanesOf(c)[i].next, limit)
            }
            val found = reads.filterNotNull().flatMap { it.items }.distinctBy { it.messageId }.sortedByDescending { it.messageId }
            listed = (listed + found).distinctBy { it.messageId }
            c = c.copy(
                video = reads[0]?.next ?: c.video, document = reads[1]?.next ?: c.document, animation = reads[2]?.next ?: c.animation,
                videoDone = c.videoDone || reads[0]?.done == true, documentDone = c.documentDone || reads[1]?.done == true,
                animationDone = c.animationDone || reads[2]?.done == true,
            )
        }
        return listed
    }

    /** The listing as it now pages: [PageHorizon] decides who is asked and what a page lists. Returns every page too. */
    private fun paged(messages: List<Msg>, limit: Int): Pair<List<MediaItem>, List<List<MediaItem>>> {
        var c = MediaCursors()
        var listed = emptyList<MediaItem>()
        val pages = ArrayList<List<MediaItem>>()
        var guard = 0
        while (!c.allDone && guard++ < 400) {
            val lanes = lanesOf(c)
            val asked = PageHorizon.toAsk(lanes)
            val reads = Kind.entries.mapIndexed { i, kind -> if (asked[i]) ask(messages, kind, lanes[i].next, limit) else null }
            val settled = PageHorizon.settle(lanes, asked, reads)
            pages += settled.items
            listed = PageHorizon.append(listed, settled.items)
            c = c.copy(
                video = settled.lanes[0].next, document = settled.lanes[1].next, animation = settled.lanes[2].next,
                videoDone = settled.lanes[0].done, documentDone = settled.lanes[1].done, animationDone = settled.lanes[2].done,
            )
        }
        assertTrue("paging ended", c.allDone)
        return listed to pages
    }

    @Test
    fun `the listing of 1_29_0 put old documents above newer videos`() {
        val messages = chat()
        val listed = pagedAsBefore(messages, 40)
        // Reproduces issue 44: the same videos, not in order.
        assertEquals(messages.mapNotNull { it.item }.size, listed.size)
        assertFalse(listed.map { it.messageId } == listed.map { it.messageId }.sortedDescending())
    }

    @Test
    fun `every page lists only what is final, so the list only grows at its foot`() {
        val messages = chat()
        val everything = messages.mapNotNull { it.item }.sortedByDescending { it.messageId }
        val (listed, pages) = paged(messages, 40)
        // Nothing missing, nothing twice, newest first.
        assertEquals(everything.map { it.messageId }, listed.map { it.messageId })
        // Each page is wholly older than the page before it: nothing is ever slipped in above.
        var floor = Long.MAX_VALUE
        for (page in pages) {
            if (page.isEmpty()) continue
            // TDLib answers the message a page starts from again (offset 0): that one only repeats.
            assertTrue("a page reaches above the last: ${page.first().messageId} > $floor", page.first().messageId <= floor)
            floor = minOf(floor, page.minOf { it.messageId })
        }
    }

    @Test
    fun `parts are whole and in order after paging, and the cut videos sit by their newest part`() {
        val messages = chat()
        val (listed, _) = paged(messages, 40)
        val files = SeriesShelf.arrange(listed).filterIsInstance<ShelfEntry.File>().map { it.item }
        val cut = files.filter { it.pieces.isNotEmpty() }
        assertTrue(cut.isNotEmpty())
        cut.forEach { video ->
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), video.pieces.map { it.splitPiece!!.number })
            assertTrue(SplitPieces.report(video.pieces).complete)
        }
        assertEquals(files.map { it.date }, files.map { it.date }.sortedDescending())
    }

    @Test
    fun `a search that fails does not hold the page back`() {
        val messages = chat(300)
        val lanes = listOf(PageHorizon.Lane(0, false), PageHorizon.Lane(0, false), PageHorizon.Lane(0, false))
        val asked = PageHorizon.toAsk(lanes)
        assertEquals(listOf(true, true, true), asked)
        val reads = listOf(ask(messages, Kind.Video, 0, 40), null, ask(messages, Kind.Animation, 0, 40))
        val settled = PageHorizon.settle(lanes, asked, reads)
        assertTrue(settled.items.isNotEmpty())
        // The failed search keeps its place, to be asked again.
        assertEquals(lanes[1], settled.lanes[1])
        assertFalse(settled.again[1])
    }

    @Test
    fun `an unfinished search that read videos past the line is asked again from it`() {
        val messages = chat(900)
        val lanes = listOf(PageHorizon.Lane(0, false), PageHorizon.Lane(0, false), PageHorizon.Lane(0, false))
        val asked = PageHorizon.toAsk(lanes)
        val reads = Kind.entries.map { ask(messages, it, 0, 40) }
        val settled = PageHorizon.settle(lanes, asked, reads)
        val line = settled.lanes.filterNot { it.done }.maxOf { it.next }
        assertTrue(settled.items.all { it.messageId >= line })
        settled.lanes.forEachIndexed { i, lane -> if (settled.again[i]) assertEquals(line, lane.next) }
        assertTrue(settled.again.any { it })
    }

    @Test
    fun `append puts a kept listing from an older version in order`() {
        val a = file("a.mkv", id = 5)
        val b = file("b.mkv", id = 9)
        val c = file("c.mkv", id = 7)
        assertEquals(listOf(9L, 7L, 5L), PageHorizon.append(listOf(a, b), listOf(c)).map { it.messageId })
        assertEquals(listOf(9L, 5L), PageHorizon.append(listOf(b), listOf(a, a)).map { it.messageId })
        assertEquals(listOf(5L), PageHorizon.append(listOf(a), emptyList()).map { it.messageId })
        assertEquals(emptyList<Long>(), PageHorizon.append(emptyList(), emptyList()).map { it.messageId })
    }

    // Ritu Jain's chat (2026-12-07): a file host renamed the pieces to a hash and kept the release
    // name in the caption, so they were listed as archives that cannot be played.
    private val hashed = "GDFlix.com cc7d3ef76033c94781e1103ca389a68b.zip.003"
    private val released = "Hope 2026 1080p AMZN WEB-DL [Hindi AAC 2.0 + Korean DDP 5.1] H.265 (KyoGo-Mack).zip.003"

    @Test
    fun hashNamedPieceTakesTheReleaseNameFromItsCaption() {
        // Large hash named pieces are videos by size now; the caption still gives them the release name.
        assertTrue(MediaText.looksLikeVideoArchive(hashed, 1_600 * MB))
        assertEquals(released, MediaText.archiveName(hashed, released))
        assertTrue(MediaText.looksLikeVideoArchive(MediaText.archiveName(hashed, released), 1_600 * MB))
        // The caption's first line is the name; a note under it changes nothing.
        assertEquals(released, MediaText.archiveName(hashed, "$released\nSent by a friend"))
    }

    // A lossless songs chat (2026-12-07): an album ZIP whose name carries source and quality words was
    // listed as a video tile and said "no video" when opened.
    @Test
    fun anAlbumZipIsNotAVideoInABox() {
        assertFalse(MediaText.looksLikeVideoArchive("Kadhal_Kottai_Original_Motion_Picture_Soundtrack_AMAZON_UHD.zip", 184 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Some.Artist.Discography.FLAC.UHD.zip", 900 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Greatest Hits Album 24bit UHD.zip.001", 900 * MB))
        // A release that names a real resolution or a video extension stays a video, whatever else it says.
        assertTrue(MediaText.looksLikeVideoArchive("Concert.Songs.Live.2026.1080p.WEB-DL.zip", 900 * MB))
        assertTrue(MediaText.looksLikeVideoArchive("Soundtrack.Making.Of.mkv.zip", 900 * MB))
    }

    @Test
    fun pieceNamesGroupAsOneVideoOnceNamedFromTheCaption() {
        val names = (1..3).map { n ->
            val suffix = ".zip.00$n"
            MediaText.archiveName("GDFlix.com cc7d3ef76033c94781e1103ca389a68b$suffix", released.dropLast(8) + suffix)
        }
        val keys = names.mapNotNull { SplitPieces.pieceOf(it)?.key }.toSet()
        assertEquals(1, keys.size)
    }

    @Test
    fun archiveNameKeepsTheFileNameUnlessTheCaptionIsTheSameKindOfName() {
        // Already a release name: kept.
        assertEquals(released, MediaText.archiveName(released, "Other 2024 1080p WEB-DL.zip.003"))
        // No caption, an empty one, or a caption that is no name.
        assertEquals(hashed, MediaText.archiveName(hashed, null))
        assertEquals(hashed, MediaText.archiveName(hashed, "   "))
        assertEquals(hashed, MediaText.archiveName(hashed, "Great video, enjoy"))
        // A different piece number or archive kind in the caption is not this file's name.
        assertEquals(hashed, MediaText.archiveName(hashed, released.dropLast(3) + "004"))
        assertEquals(hashed, MediaText.archiveName(hashed, released.dropLast(8) + ".rar.003"))
        // A caption name that reads like no release (a backup) is not believed.
        assertEquals(hashed, MediaText.archiveName(hashed, "phone backup.zip.003"))
        // Not an archive at all, or empty.
        assertEquals("movie.mkv", MediaText.archiveName("movie.mkv", released))
        assertEquals("", MediaText.archiveName("", released))
    }

    @Test
    fun archiveNameSurvivesGarbageCaptions() {
        val long = "a".repeat(5_000) + ".zip.003"
        assertEquals(hashed, MediaText.archiveName(hashed, long))
        assertEquals(hashed, MediaText.archiveName(hashed, "\u0000\uFFFF\n\n\r\n.zip.003"))
        assertEquals(hashed, MediaText.archiveName(hashed, "\uD83D"))
    }

    private companion object {
        const val MB = 1024L * 1024
    }

    @Test
    fun `a RAR set with no release name is a video when its pieces are large`() {
        assertTrue(MediaText.looksLikeVideoArchive("Family Trip (2025).part1.rar", 1_900 * MB))
        assertTrue(MediaText.looksLikeVideoArchive("Family Trip (2025).part2.rar", 1_900 * MB))
        assertTrue(MediaText.looksLikeVideoArchive("Name.rar.001", 1_000 * MB))
        // Mark S's 2.1 GB set of 3 pieces of 700 MB.
        for (n in 1..3) assertTrue(MediaText.looksLikeVideoArchive("Mark S Trip.part$n.rar", 700 * MB))
        // A small first piece, and a plain lone archive, stay archive rows.
        assertFalse(MediaText.looksLikeVideoArchive("Backup.part1.rar", 20 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Backup.rar", 2_000 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Soundtrack_FLAC.part1.rar", 2_000 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Name.r00", 2_000 * MB))
    }

    @Test
    fun `a small or photo set is no video`() {
        assertFalse(MediaText.looksLikeVideoArchive("Holiday.part1.rar", 149 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Holiday.part2.rar", 5 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Name_rar.002", 3 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Holiday.part2.rar", 100 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Holiday Photos.part1.rar", 2_000 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Backup.part2.rar", 900 * MB))
        assertFalse(MediaText.looksLikeVideoArchive("Scanned Documents.part2.rar", 900 * MB))
    }

    @Test
    fun `a month and a year is no hash`() {
        for (word in listOf("Dec2023", "Feb2024", "jan2025", "Mar24")) assertFalse(word, MediaText.isHashToken(word))
        assertTrue(MediaText.isHashToken("356d77"))
        assertTrue(MediaText.isHashToken("f16e1c"))
        assertFalse(MediaText.isHashToken("123456"))
        assertFalse(MediaText.isHashToken("abcdef"))
    }

    @Test
    fun `the first volume of a set is never told to open the first part`() {
        fun file(name: String, size: Long) = ArchiveFile(1, 1, 1, name, size, 0, ArchiveKind.Rar, volume = Archives.isVolume(name), locked = false)
        assertEquals(ArchiveWhy.Compressed, Archives.why(file("Backup.part1.rar", 20 * MB)))
        assertEquals(ArchiveWhy.Volume, Archives.why(file("Backup.part2.rar", 20 * MB)))
    }

    @Test
    fun `unnamed archive garbage never throws`() {
        listOf("", ".part.rar", ".part1.rar", "x.part99999.rar", "x.part0.rar", "a.rar.000").forEach { name ->
            listOf(0L, -1L, Long.MAX_VALUE, Long.MIN_VALUE).forEach { size ->
                MediaText.looksLikeVideoArchive(name, size)
                Archives.why(ArchiveFile(1, 1, 1, name, size, 0, ArchiveKind.Rar, volume = true, locked = false))
            }
        }
    }
}
