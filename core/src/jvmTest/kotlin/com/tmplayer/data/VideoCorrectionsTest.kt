package com.tmplayer.data

import com.tmplayer.online.MetaSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCorrectionsTest {

    @Test
    fun `a correction reads back as it was written`() {
        val all = VideoCorrection(separate = true, wrongMatch = true, title = "Night Lantern (2022)")
        assertEquals(all, VideoCorrection.decode(all.encode()))
        assertEquals(VideoCorrection(title = "Two\nlines"), VideoCorrection.decode("title=Two\nlines").copy(title = "Two\nlines"))
        assertEquals("title=Two lines", VideoCorrection(title = "Two\nlines").encode())
        assertTrue(VideoCorrection.decode(null).isEmpty)
        assertTrue(VideoCorrection.decode("nonsense").isEmpty)
        assertTrue(VideoCorrection(title = "  ").isEmpty)
    }

    @Test
    fun `a poster pick reads back, and values stored before it still decode`() {
        val picked = VideoCorrection(separate = true, title = "Idiot (2022)", pick = PosterPick(123, show = true))
        assertEquals("separate\ntmdb=show:123\ntitle=Idiot (2022)", picked.encode())
        assertEquals(picked, VideoCorrection.decode(picked.encode()))
        assertEquals(PosterPick(9, show = false), VideoCorrection.decode("tmdb=film:9").pick)
        assertFalse(VideoCorrection(pick = PosterPick(9)).isEmpty)
        // Values written before the pick existed.
        assertEquals(VideoCorrection(wrongMatch = true), VideoCorrection.decode("wrong"))
        assertEquals(VideoCorrection(separate = true, wrongMatch = true, title = "Night Train"), VideoCorrection.decode("separate\nwrong\ntitle=Night Train"))
    }

    @Test
    fun `a malformed pick is no pick and the rest of the value still reads`() {
        for (bad in listOf("tmdb=", "tmdb=film:", "tmdb=film:0", "tmdb=film:-4", "tmdb=film:abc", "tmdb=movie:5", "tmdb=show:99999999999", "tmdb=film:1:2", "TMDB=film:5", "tmdb = film:5", "tmdb=film:5x")) {
            assertNull(bad, VideoCorrection.decode(bad).pick)
            assertEquals(bad, true, VideoCorrection.decode("wrong\n$bad").wrongMatch)
        }
        // A title that looks like a pick is a title.
        val sly = VideoCorrection.decode("title=tmdb=film:5")
        assertNull(sly.pick)
        assertEquals("tmdb=film:5", sly.title)
    }

    @Test
    fun `picking lifts a wrong match, a wrong match drops the pick, reset keeps the rest`() {
        val wrong = VideoCorrection(wrongMatch = true, title = "X")
        assertEquals(VideoCorrection(title = "X", pick = PosterPick(5)), wrong.withPick(PosterPick(5)))
        assertEquals(VideoCorrection(title = "X", wrongMatch = true), VideoCorrection(title = "X", pick = PosterPick(5)).withWrongMatch(true))
        assertEquals(VideoCorrection(title = "X", pick = PosterPick(5)), VideoCorrection(title = "X", pick = PosterPick(5)).withWrongMatch(false))
        val all = VideoCorrection(separate = true, wrongMatch = true, title = "X", pick = PosterPick(5))
        assertEquals(VideoCorrection(separate = true, title = "X"), all.resetMatch())
        assertTrue(VideoCorrection(pick = PosterPick(5)).resetMatch().isEmpty)
    }

    @Test
    fun `other files of the same title in the chat are found, copies and extras are not`() {
        fun file(id: Long, name: String, chat: Long = 7) = MediaItem(
            chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 1, durationSec = 60, mimeType = "video/x-matroska",
            thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name, caption = "",
        )
        val film = file(1, "Idiot.2022.1080p.WEB-DL.mkv")
        val sameFilm = file(2, "Idiot (2022) 720p.mp4")
        val otherYear = file(3, "Idiot.2019.1080p.mkv")
        val otherChat = file(4, "Idiot.2022.mkv", chat = 8)
        val other = file(5, "Something Else 2022.mkv")
        assertEquals(listOf(sameFilm.id), VideoCorrections.sameTitleIn(film, listOf(film, sameFilm, otherYear, otherChat, other)).map { it.id })
        val episode = file(10, "Harbour.Notes.S01E01.mkv")
        val episodes = (2..4).map { file(10L + it, "Harbour.Notes.S01E0$it.mkv") }
        assertEquals(episodes.map { it.id }, VideoCorrections.sameTitleIn(episode, listOf(episode) + episodes + listOf(film)).map { it.id })
        assertTrue(VideoCorrections.sameTitleIn(film, emptyList()).isEmpty())
    }

    @Test
    fun `stored names stand for message ids, channels' negative ones too`() {
        assertEquals("fix_-1001234_56", VideoCorrections.keyName(-1001234, 56))
        assertEquals("-1001234:56", VideoCorrections.idOf("fix_-1001234_56"))
        assertNull(VideoCorrections.idOf("fix_nonsense"))
        assertNull(VideoCorrections.idOf("topic_5"))
    }

    @Test
    fun `corrections and a chat's sort travel in a backup`() {
        val settings = mapOf<String, Any>(
            "fix_-1001234_56" to "separate",
            "vsort_-1001234" to "Name",
            "vfilter_-1001234" to "Unwatched",
        )
        val backup = Backups.collect(settings, emptyMap(), MetaSettings(), createdAt = 0, appVersion = "test")
        assertEquals("separate", backup.memory["fix_-1001234_56"])
        assertEquals("Name", backup.memory["vsort_-1001234"])
        assertEquals("Unwatched", backup.memory["vfilter_-1001234"])
    }

    @Test
    fun `the own picture flag round trips, is a correction on its own, and old readers skip its line`() {
        val own = VideoCorrection(ownPoster = true)
        assertFalse(own.isEmpty)
        assertEquals("poster=own", own.encode())
        assertEquals(own, VideoCorrection.decode("poster=own"))
        val all = VideoCorrection(separate = true, wrongMatch = true, title = "Mine", pick = PosterPick(5), ownPoster = true)
        assertEquals(all, VideoCorrection.decode(all.encode()))
        // A title that happens to read like the flag is a title, not the flag.
        assertFalse(VideoCorrection.decode("title=poster=own").ownPoster)
        assertEquals("poster=own", VideoCorrection.decode("title=poster=own").title)
        // Anything near it is not it, and the lines around it still read.
        for (near in listOf("poster=owned", "poster=", "poster", "POSTER=OWN", "poster= own")) {
            assertFalse(near, VideoCorrection.decode("separate\n$near").ownPoster)
            assertTrue(near, VideoCorrection.decode("separate\n$near").separate)
        }
        // A reset of the match leaves the picture, a title and Not the same video alone.
        assertEquals(own, all.copy(separate = false, wrongMatch = true, title = null, pick = PosterPick(5)).resetMatch())
        assertTrue(VideoCorrection(ownPoster = false).isEmpty)
    }

    @Test
    fun `the own picture flag travels in a backup and sync as a line, the picture itself does not`() {
        val stored = VideoCorrection(title = "Mine", ownPoster = true).encode()
        val backup = Backups.collect(mapOf<String, Any>("fix_-1001234_56" to stored), emptyMap(), MetaSettings(), createdAt = 0, appVersion = "test")
        val restored = (Backups.decode(Backups.encode(backup)) as BackupRead.Ok).backup
        assertTrue(VideoCorrection.decode(restored.memory["fix_-1001234_56"] as? String).ownPoster)
        val sync = SyncDocuments.correctionsOf(mapOf("fix_-1001234_56" to stored, "fixat_-1001234_56" to 5L))
        assertEquals(stored, sync.single().text)
        // A device that never had the file reads the flag and draws no picture of its own.
        assertNull(CustomPosters.urlOf("-1001234:56"))
    }

    @Test
    fun `a poster pick travels in a backup and reads back after a restore`() {
        val stored = VideoCorrection(wrongMatch = false, title = "Idiot", pick = PosterPick(321, show = true)).encode()
        val settings = mapOf<String, Any>("fix_-1001234_56" to stored, "fix_-1001234_57" to "tmdb=film:oops")
        val backup = Backups.collect(settings, emptyMap(), MetaSettings(), createdAt = 0, appVersion = "test")
        assertEquals(stored, backup.memory["fix_-1001234_56"])
        val restored = (Backups.decode(Backups.encode(backup)) as BackupRead.Ok).backup
        assertEquals(PosterPick(321, show = true), VideoCorrection.decode(restored.memory["fix_-1001234_56"] as? String).pick)
        // A hand-edited value that is no pick restores as no correction rather than breaking the restore.
        assertTrue(VideoCorrection.decode(restored.memory["fix_-1001234_57"] as? String).isEmpty)
    }

    private fun episode(n: Long, date: Int) = MediaItem(
        chatId = 7, messageId = n, fileId = n.toInt(), title = "Harbour.Notes.S01E0$n.mkv", sizeBytes = 1, durationSec = 60,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = date,
        fileName = "Harbour.Notes.S01E0$n.mkv", caption = "",
    )

    @Test
    fun `a fix made on episode 3 is found from a device whose cover is episode 1`() {
        // Device B: episode 1 is the newest upload, so it is the cover; the fix lives on episode 3.
        val files = listOf(episode(1, date = 90), episode(2, date = 20), episode(3, date = 30))
        val series = (SeriesShelf.arrange(files, emptyMap()).single() as ShelfEntry.Show).series
        assertEquals(1L, series.cover.messageId)
        val fix = VideoCorrection(pick = PosterPick(321, show = true))
        // Through sync: A writes the line, the document carries it, B reads it back.
        val raw = mapOf<String, Any>("fix_7_3" to fix.encode(), "fixat_7_3" to 5L)
        val doc = SyncDocument(corrections = SyncDocuments.correctionsOf(raw))
        val read = (SyncDocuments.decode(SyncDocuments.encode(doc).bytes, 7) as SyncRead.Ok).doc
        val onB = read.corrections.associate { "${it.chatId}:${it.messageId}" to VideoCorrection.decode(it.text) }
        assertEquals(fix, onB["7:3"])
        assertEquals(3L, VideoCorrections.matchCarrier(series, onB)?.messageId)
        // No correction, or only a garbage one: the cover answers as before.
        assertNull(VideoCorrections.matchCarrier(series, emptyMap()))
        assertNull(VideoCorrections.matchCarrier(series, mapOf("7:3" to VideoCorrection.decode("tmdb=film:\u0000\ngarbage"))))
        assertNull(VideoCorrections.matchCarrier(series, mapOf("7:3" to VideoCorrection(separate = true), "9:9" to fix)))
    }

    @Test
    fun `with fixes on several episodes the newest file's fix wins`() {
        val files = listOf(episode(1, date = 10), episode(2, date = 20), episode(3, date = 30))
        val series = (SeriesShelf.arrange(files, emptyMap()).single() as ShelfEntry.Show).series
        val all = mapOf("7:1" to VideoCorrection(title = "Old"), "7:2" to VideoCorrection(pick = PosterPick(5)))
        assertEquals(2L, VideoCorrections.matchCarrier(series, all)?.messageId)
    }
}
