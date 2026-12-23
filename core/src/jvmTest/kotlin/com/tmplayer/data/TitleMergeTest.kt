package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One card per title across years, and the viewer's own "Same video as..." (MG-1). */
class TitleMergeTest {

    private val mb = 1L shl 20

    private fun file(message: Long, name: String, length: Int = 0, size: Long = 900 * mb, chat: Long = 1, sensitive: Boolean = false) =
        MediaItem(
            chatId = chat, messageId = message, fileId = message.toInt(), title = name, sizeBytes = size + message,
            durationSec = length, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
            date = message.toInt(), fileName = name, sensitive = sensitive,
        )

    private val small = file(1, "Silver_Mist_2017_Malayalam_720p_BluRay_x265_HEVC_AAC_2_CH_700MB_#X.mkv")
    private val big = file(2, "Silver_Mist_2017_Malayalam_1080p_BluRay_x265_HEVC_AAC_2_CH_1_4GB_#X.mkv")
    private val odd = file(3, "SILVER_MIST_2018_Malayalam_proper_HDRip_SUNNXT_1080P_X265_HEVC_AAC.mkv")
    private val subbed = file(4, "Silver_Mist_2017_Malayalam_BluRay_720p_x264_DD5_1_1_2GB_ESub.mkv")
    private val four = listOf(subbed, odd, big, small)

    @After
    fun clear() = VideoCorrections.set(emptyMap())

    private fun cards(items: List<MediaItem>) = SeriesShelf.foldFilmCopies(items)

    private fun matched(vararg ids: Pair<MediaItem, Pair<String, Int>>): (MediaItem) -> TitleMatch? {
        val by = ids.associate { it.first.id to TitleMatch(it.second.first, it.second.second) }
        return { by[it.id] }
    }

    private fun keys(items: List<MediaItem>, match: (MediaItem) -> TitleMatch? = { null }): Int {
        val claims = items.map { TitleMerge.Claim(it, SeriesShelf.candidateKey(it)) }
        val merged = TitleMerge.merge(claims, VideoCorrections.current, match = match)
        return claims.map { merged.key(it) ?: it.item.id }.toSet().size
    }

    @Test
    fun `copies a year apart are one card saying the year most files name`() {
        val card = cards(four).single()
        assertEquals(4, card.versions.size)
        assertEquals(2017, card.titleYear ?: card.parsedName.year)
        assertEquals(1, SeriesShelf.arrange(four).size)
        assertEquals(1, SameVideo.group(four).size)
        assertEquals(3, VideoCopies.versionsAmong(small, four).size)
    }

    @Test
    fun `a third year of the name, or years further apart, keep the cards apart`() {
        val old = file(5, "Silver_Mist_1990_1080p_BluRay.mkv")
        assertEquals(3, cards(four + old).size)
        val remake = file(6, "Silver_Mist_2021_1080p_BluRay.mkv")
        assertEquals(2, cards(listOf(big, remake)).size)
    }

    @Test
    fun `two videos that only carry a year each are not merged`() {
        assertEquals(2, cards(listOf(file(1, "Holiday 2019.mp4"), file(2, "Holiday 2020.mp4"))).size)
        assertEquals(2, cards(listOf(file(1, "Iron Harbour 2 (2019) 1080p.mkv"), file(2, "Iron Harbour 3 (2020) 1080p.mkv"))).size)
    }

    @Test
    fun `different lengths stay two cards`() {
        assertEquals(2, cards(listOf(file(1, "Silver Mist 2017 1080p.mkv", 7200), file(2, "Silver Mist 2018 1080p.mkv", 5400))).size)
    }

    @Test
    fun `the match decides where both sides have one`() {
        val remake = file(7, "Silver_Mist_2016_1080p_BluRay.mkv")
        assertEquals(1, keys(listOf(big, odd), matched(big to ("a" to 2017), odd to ("a" to 2017))))
        assertEquals(2, keys(listOf(big, odd), matched(big to ("a" to 2017), odd to ("b" to 2018))))
        // A third year of the name does not stop two files matched to one title.
        assertEquals(2, keys(listOf(remake, big, odd), matched(remake to ("c" to 2016), big to ("a" to 2017), odd to ("a" to 2017))))
    }

    @Test
    fun `no year joins only a longer name, or by the same match`() {
        val oneWord = listOf(file(1, "Silvermist 1080p.mkv"), file(2, "Silvermist 2017 1080p.mkv"))
        assertEquals(2, keys(oneWord))
        assertEquals(1, keys(oneWord, matched(oneWord[0] to ("a" to 2017), oneWord[1] to ("a" to 2017))))
        val longer = listOf(file(1, "Quiet Orchard 1080p.mkv"), file(2, "Quiet Orchard 2017 1080p.mkv"))
        assertEquals(1, cards(longer).size)
        // Two dated videos of the name: the file with no year belongs to neither for sure.
        assertEquals(3, cards(longer + file(3, "Quiet Orchard 2001 1080p.mkv")).size)
    }

    @Test
    fun `no year beside a show of the name stays alone`() {
        val show = listOf(file(3, "Quiet Orchard S01E01.mkv"), file(4, "Quiet Orchard S01E02.mkv"))
        val films = listOf(file(1, "Quiet Orchard 1080p.mkv"), file(2, "Quiet Orchard 2017 1080p.mkv"))
        assertEquals(3, SeriesShelf.arrange(films + show).size)
    }

    @Test
    fun `an 18+ copy and an extra never go under a plain card`() {
        assertEquals(2, cards(listOf(big, odd.copy(sensitive = true))).size)
        assertEquals(2, cards(listOf(big, file(9, "Silver Mist 2018 Trailer 1080p.mkv", size = 40 * mb))).size)
    }

    @Test
    fun `parts stay two videos`() {
        val parts = listOf(file(1, "Silver Mist 2017 Part 1 1080p.mkv", 5400), file(2, "Silver Mist 2018 Part 2 1080p.mkv", 5400))
        assertEquals(2, cards(parts).size)
    }

    @Test
    fun `continue watching and watched fold the same way`() {
        val records = records(listOf(big, odd), 7200)
        assertEquals(1, HomeRows.foldCopies(records).size)
        assertEquals(2, HomeRows.copiesOf(records[0], records).size)
    }

    private fun records(items: List<MediaItem>, length: Int) = items.mapIndexed { index, item ->
        ResumeRecord(
            chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title, chatTitle = "",
            sizeBytes = item.sizeBytes, durationSec = length, positionMs = 1_000, durationMs = 9_000, updatedAt = index.toLong(),
            fileName = item.fileName,
        )
    }

    private val write: suspend (List<MediaItem>, (VideoCorrection) -> VideoCorrection) -> Unit = { files, change ->
        files.forEach { VideoCorrections.put(it.id, change(VideoCorrections.current[it.id] ?: VideoCorrection())) }
    }

    @Test
    fun `not the same video on an automatic card gives each year its own card again`() = kotlinx.coroutines.runBlocking {
        val wrong = file(3, "Silver_Mist_2018_480p_HDRip.mkv", size = 300 * mb)
        val list = listOf(subbed, wrong, big, small)
        HandMerge.split(cards(list).single(), write)
        val after = cards(list)
        assertEquals(listOf(listOf(wrong.id), listOf(small.id, big.id, subbed.id).sorted()), after.map { card -> VideoCorrections.filesOf(card).map { it.id }.sorted() }.sortedBy { it.size })
        after.forEach { HandMerge.rejoin(it, write) }
        assertEquals(1, cards(list).size)
    }

    @Test
    fun `not the same video on a one year card with a cut name sets the lead apart`() = kotlinx.coroutines.runBlocking {
        val full = "The Quiet Orchard Of The Far Northern Valley Extended Cut (2019) 1080p.mkv"
        val cut = full.take(full.indexOf("(2019") + 4)
        val list = listOf(file(1, full), file(2, cut))
        val card = cards(list).single()
        HandMerge.split(card, write)
        assertEquals(2, cards(list).size)
        HandMerge.rejoin(card, write)
        assertEquals(1, cards(list).size)
        assertEquals(emptyMap<String, VideoCorrection>(), VideoCorrections.current)
    }

    @Test
    fun `a join binds the picked files and sweeps in no others`() = kotlinx.coroutines.runBlocking {
        val lectures = (1L..3L).map { file(it, "Night Lecture 1 1080p.mkv", size = it * 500 * mb) }
        val other = file(9, "Daybreak 1080p.mkv", 7000)
        val one = lectures[0].copy(durationSec = 6000)
        HandMerge.join(one, other, write)
        val list = listOf(one, lectures[1], lectures[2], other)
        val joined = cards(list).first { card -> VideoCorrections.filesOf(card).any { it.id == other.id } }
        assertEquals(2, VideoCorrections.filesOf(joined).size)
        assertEquals(2, HomeRows.foldCopies(records(list, 0)).size)
    }

    @Test
    fun `a one word name without a match never merges across years`() {
        assertEquals(2, cards(listOf(file(1, "Holiday 2019 1080p.mkv"), file(2, "Holiday 2020 1080p.mkv"))).size)
    }

    @Test
    fun `records a year apart fold only on equal known lengths`() {
        val unknown = records(listOf(big, odd), 0)
        assertEquals(2, HomeRows.foldCopies(unknown).size)
        assertEquals(1, HomeRows.copiesOf(unknown[0], unknown).size)
    }

    @Test
    fun `pieces a year apart never make one cut`() {
        val whole = listOf(file(1, "Quiet Orchard 2017 1080p.mkv"), file(2, "Quiet Orchard 2017 720p.mkv"), file(3, "Quiet Orchard 2018 1080p.mkv"))
        val pieces = listOf(file(4, "Quiet Orchard 2017 CD1 1080p.mkv"), file(5, "Quiet Orchard 2018 CD2 1080p.mkv"))
        assertEquals(0, cards(whole + pieces).count { it.parts.size > 1 })
    }

    @Test
    fun `undated files matched to two titles join nothing`() {
        val files = listOf(file(1, "Quiet Orchard 1080p.mkv"), file(2, "Quiet Orchard 720p.mkv"), file(3, "Quiet Orchard 2017 1080p.mkv"))
        assertEquals(2, keys(files, matched(files[0] to ("a" to 2001), files[1] to ("b" to 2002))))
    }

    @Test
    fun `a match year outside the pair never reaches a third year`() {
        val third = file(5, "Silver Mist 2015 1080p.mkv")
        val match = matched(big to ("a" to 2015), odd to ("a" to 2015))
        assertEquals(2, keys(listOf(third, big, odd), match))
    }

    @Test
    fun `joined by hand is one card and splitting puts it back`() = kotlinx.coroutines.runBlocking {
        val a = file(1, "Night Train 2019 1080p.mkv", 6000)
        val b = file(2, "Nachtzug 1080p.mkv", 7000)
        val copy = file(3, "Night Train 2019 720p.mkv", 6000)
        assertEquals(listOf(b.id), HandMerge.candidates(a, listOf(a, b.copy(fileName = "Night Train Nachtzug 1080p.mkv"), copy)).map { it.id })
        HandMerge.join(cards(listOf(a, copy)).single(), b, write)
        val card = cards(listOf(a, b, copy)).single()
        assertEquals(3, card.versions.size)
        assertEquals(1, SeriesShelf.arrange(listOf(a, b, copy)).size)
        HandMerge.split(card, write)
        assertEquals(emptyMap<String, VideoCorrection>(), VideoCorrections.current)
    }

    @Test
    fun `a join an older app left out of the sync file is kept on a tie`() {
        val whole = SyncCorrection(-100, 5, VideoCorrection(same = "-100:5", title = "Night Train").encode(), 1_000)
        val stripped = whole.copy(text = VideoCorrection(title = "Night Train").encode())
        val merged = SyncDocuments.merge(SyncDocument(corrections = listOf(whole)), SyncDocument(corrections = listOf(stripped)), 2_000)
        assertEquals(whole.text, merged.corrections.single().text)
    }

    @Test
    fun `the hand join is one line an older app skips, and garbage reads as none`() {
        val text = VideoCorrection(same = "-100:5", title = "Night Train").encode()
        assertEquals("same=-100:5\ntitle=Night Train", text)
        assertEquals("-100:5", VideoCorrection.decode(text).same)
        for (bad in listOf("same=", "same=abc", "same=1:2:3", "same=" + "9".repeat(5_000))) assertNull(VideoCorrection.decode(bad).same)
        for (bad in listOf("|", "a|b|c", "|2019", "episode:", "x|99999999999999999999")) {
            TitleMerge.merge(listOf(TitleMerge.Claim(big, bad), TitleMerge.Claim(odd, bad)), emptyMap()) { null }
        }
    }
}
