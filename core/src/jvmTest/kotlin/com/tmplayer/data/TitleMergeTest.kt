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

    private val small = file(1, "Silvermist_2017_Malayalam_720p_BluRay_x265_HEVC_AAC_2_CH_700MB_#X.mkv")
    private val big = file(2, "Silvermist_2017_Malayalam_1080p_BluRay_x265_HEVC_AAC_2_CH_1_4GB_#X.mkv")
    private val odd = file(3, "SILVERMIST_2018_Malayalam_proper_HDRip_SUNNXT_1080P_X265_HEVC_AAC.mkv")
    private val subbed = file(4, "Silvermist_2017_Malayalam_BluRay_720p_x264_DD5_1_1_2GB_ESub.mkv")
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
        val merged = TitleMerge.merge(claims, VideoCorrections.current, match)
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
        val old = file(5, "Silvermist_1990_1080p_BluRay.mkv")
        assertEquals(3, cards(four + old).size)
        val remake = file(6, "Silvermist_2021_1080p_BluRay.mkv")
        assertEquals(2, cards(listOf(big, remake)).size)
    }

    @Test
    fun `two videos that only carry a year each are not merged`() {
        assertEquals(2, cards(listOf(file(1, "Holiday 2019.mp4"), file(2, "Holiday 2020.mp4"))).size)
        assertEquals(2, cards(listOf(file(1, "Iron Harbour 2 (2019) 1080p.mkv"), file(2, "Iron Harbour 3 (2020) 1080p.mkv"))).size)
    }

    @Test
    fun `different lengths stay two cards`() {
        assertEquals(2, cards(listOf(file(1, "Silvermist 2017 1080p.mkv", 7200), file(2, "Silvermist 2018 1080p.mkv", 5400))).size)
    }

    @Test
    fun `the match decides where both sides have one`() {
        val remake = file(7, "Silvermist_2016_1080p_BluRay.mkv")
        assertEquals(1, keys(listOf(big, odd), matched(big to ("a" to 2017), odd to ("a" to 2017))))
        assertEquals(2, keys(listOf(big, odd), matched(big to ("a" to 2017), odd to ("b" to 2018))))
        // A third year of the name does not stop two files matched to one title.
        assertEquals(2, keys(listOf(remake, big, odd), matched(remake to ("c" to 2016), big to ("a" to 2017), odd to ("a" to 2017))))
    }

    @Test
    fun `no year joins only a longer name, or by the same match`() {
        val oneWord = listOf(file(1, "Silvermist 1080p.mkv"), big)
        assertEquals(2, keys(oneWord))
        assertEquals(1, keys(oneWord, matched(oneWord[0] to ("a" to 2017), big to ("a" to 2017))))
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
        assertEquals(2, cards(listOf(big, file(9, "Silvermist 2018 Trailer 1080p.mkv", size = 40 * mb))).size)
    }

    @Test
    fun `parts stay two videos`() {
        val parts = listOf(file(1, "Silvermist 2017 Part 1 1080p.mkv", 5400), file(2, "Silvermist 2018 Part 2 1080p.mkv", 5400))
        assertEquals(2, cards(parts).size)
    }

    @Test
    fun `continue watching and watched fold the same way`() {
        val records = listOf(big, odd).mapIndexed { index, item ->
            ResumeRecord(
                chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title, chatTitle = "",
                sizeBytes = item.sizeBytes, durationSec = 0, positionMs = 1_000, durationMs = 9_000, updatedAt = index.toLong(),
                fileName = item.fileName,
            )
        }
        assertEquals(1, HomeRows.foldCopies(records).size)
        assertEquals(2, HomeRows.copiesOf(records[0], records).size)
    }

    @Test
    fun `joined by hand is one card and splitting puts it back`() = kotlinx.coroutines.runBlocking {
        val a = file(1, "Night Train 2019 1080p.mkv", 6000)
        val b = file(2, "Nachtzug 1080p.mkv", 7000)
        val copy = file(3, "Night Train 2019 720p.mkv", 6000)
        val write: suspend (List<MediaItem>, (VideoCorrection) -> VideoCorrection) -> Unit = { files, change ->
            files.forEach { VideoCorrections.put(it.id, change(VideoCorrections.current[it.id] ?: VideoCorrection())) }
        }
        assertEquals(listOf(b.id), HandMerge.candidates(a, listOf(a, b.copy(fileName = "Night Train Nachtzug 1080p.mkv"), copy)).map { it.id })
        HandMerge.join(a, b, write)
        val card = cards(listOf(a, b, copy)).single()
        assertEquals(3, card.versions.size)
        assertEquals(1, SeriesShelf.arrange(listOf(a, b, copy)).size)
        HandMerge.split(card, write)
        assertEquals(emptyMap<String, VideoCorrection>(), VideoCorrections.current)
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
