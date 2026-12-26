package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Names reported from Telegram after 1.29.12 (season and series grouping). */
class TelegramSeasonsTest {

    private var nextId = 1L

    private fun video(fileName: String, size: Long = 400L * 1024 * 1024) = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = 0,
        title = fileName,
        sizeBytes = size,
        durationSec = 1440,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = nextId.toInt(),
        fileName = fileName,
        caption = "",
    )

    @Test
    fun aSpacedDashBetweenSeasonAndEpisodeIsAnEpisode() {
        for (name in listOf("Black Clover S01 - E02 [Dual] 1080p.Mkv", "Black.Clover.S01.-.E02.mkv", "Black Clover S01 -E02.mkv", "Black Clover S01- E02.mkv")) {
            val parsed = MediaName.parse(name)
            assertEquals(name, 1 to 2, parsed.season to parsed.episode)
            assertEquals(name, "Black Clover", parsed.title)
        }
    }

    @Test
    fun theLaterSeasonsHoldEpisodesNotWholeSeasonFiles() {
        val files = listOf(1 to 1, 1 to 2, 3 to 103, 4 to 160).map { (s, e) ->
            video("Black Clover S0$s - E$e [Dual] 1080p.Mkv")
        }
        val series = SeriesShelf.arrange(files).filterIsInstance<ShelfEntry.Show>().single().series
        assertEquals(listOf(1 to 2, 3 to 1, 4 to 1), series.seasons.map { it.number to it.episodes.size })
        assertEquals(emptyList<SeriesPack>(), series.packs)
    }

    /** The names carry no season number: two shows, until a match can name the sequel as season 2. */
    @Test
    fun aSequelNamedOnlyByItsSubtitleStaysItsOwnShow() {
        val files = listOf("Clannad - 01.mp4", "Clannad - 02.mp4", "Clannad after story - 01.mp4", "Clannad after story - 02.mp4").map { video(it) }
        assertEquals(2, SeriesShelf.arrange(files).filterIsInstance<ShelfEntry.Show>().size)
    }

    @Test
    fun oneVideoUnderTwoSpacingsIsOneCard() {
        val files = listOf(
            video("Aakasam Lo Oka Tara (2026) 1080p.mkv", 2_000_000_000),
            video("AakasamLo Oka Tara (2026) 720p.mkv", 1_500_000_000),
            video("AakasamLo OkaTara (2026) 480p.mkv", 700_000_000),
        )
        assertEquals(1, SeriesShelf.foldFilmCopies(files).size)
    }
}
