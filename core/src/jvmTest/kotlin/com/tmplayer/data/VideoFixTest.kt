package com.tmplayer.data

import com.tmplayer.online.MetaQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Fix this video" (2026-12-05): the one sheet's rules over the stored [VideoCorrection]. */
class VideoFixTest {

    private val automatic = "Night Train (2019)"
    private val pick = PosterPick(123)
    private val showPick = PosterPick(77, show = true)

    @Test
    fun `the match the sheet opens on follows the screens' precedence, wrong first, then the pick`() {
        val matrix = mapOf(
            null to MatchChoice.Automatic,
            VideoCorrection() to MatchChoice.Automatic,
            VideoCorrection(title = "Mine") to MatchChoice.Automatic,
            VideoCorrection(separate = true) to MatchChoice.Automatic,
            VideoCorrection(pick = pick) to MatchChoice.Picked(pick),
            VideoCorrection(pick = pick, title = "Mine") to MatchChoice.Picked(pick),
            VideoCorrection(wrongMatch = true) to MatchChoice.None,
            VideoCorrection(wrongMatch = true, title = "Mine") to MatchChoice.None,
            // A stored pair that cannot be (an old or damaged value): "wrong" beats the pick, as on screen.
            VideoCorrection(wrongMatch = true, pick = pick) to MatchChoice.None,
            VideoCorrection(separate = true, wrongMatch = true, pick = pick, title = "Mine") to MatchChoice.None,
        )
        for ((stored, expected) in matrix) assertEquals("$stored", expected, MatchChoice.of(stored))
    }

    @Test
    fun `each match choice saves as one state, never a pick and wrong together, and keeps the rename and Not the same video`() {
        val starts = listOf(
            VideoCorrection(),
            VideoCorrection(separate = true, title = "Mine"),
            VideoCorrection(pick = showPick),
            VideoCorrection(wrongMatch = true),
            VideoCorrection(wrongMatch = true, pick = showPick),
        )
        for (start in starts) {
            val fix = VideoFix.open(start, automatic)
            val auto = fix.withMatch(MatchChoice.Automatic).applyTo(start)
            val picked = fix.withMatch(MatchChoice.Picked(pick)).applyTo(start)
            val none = fix.withMatch(MatchChoice.None).applyTo(start)
            for (saved in listOf(auto, picked, none)) {
                assertFalse("$start -> $saved", saved.wrongMatch && saved.pick != null)
                assertEquals(start.separate, saved.separate)
                assertEquals(start.title, saved.title)
            }
            if (MatchChoice.of(start) != MatchChoice.Automatic) {
                assertNull(auto.pick)
                assertFalse(auto.wrongMatch)
            }
            assertEquals(pick, picked.pick)
            assertTrue(none.wrongMatch)
            assertNull(none.pick)
            // What the screens then read is what was chosen.
            assertEquals(MatchChoice.Picked(pick), MatchChoice.of(picked))
            assertEquals(MatchChoice.None, MatchChoice.of(none))
        }
    }

    @Test
    fun `a save that changes nothing writes back exactly what was stored, old and new values alike`() {
        val stored = listOf(
            "separate",
            "wrong",
            "separate\nwrong\ntitle=Night Train",
            "tmdb=film:9",
            "tmdb=show:123\ntitle=Idiot (2022)",
            "separate\ntmdb=show:123\ntitle=Idiot (2022)",
            "title=Night Train (2019)",
            "title=  spaced  ",
        )
        for (text in stored) {
            val before = VideoCorrection.decode(text)
            val after = VideoFix.open(before, automatic).applyTo(before)
            assertEquals(text, before, after)
            assertEquals(text, before.encode(), after.encode())
            assertFalse(text, VideoFix.open(before, automatic).changed)
        }
    }

    @Test
    fun `the field showing the app's own name is no rename, so grouping stays as it was`() {
        val fix = VideoFix.open(null, automatic)
        assertEquals(automatic, fix.name)
        assertNull(fix.applyTo(VideoCorrection()).title)
        // Typed back to the same words after an edit: still no rename.
        assertNull(fix.withName("Night").withName("  $automatic ").applyTo(VideoCorrection()).title)
        assertTrue(fix.withName("Night").applyTo(VideoCorrection()).title == "Night")
        // A real rename, then "Use the file name": back to the file's own name.
        val renamed = VideoCorrection(title = "Mine")
        val reset = VideoFix.open(renamed, automatic).useFileName()
        assertTrue(reset.changed)
        assertNull(reset.applyTo(renamed).title)
        assertTrue(reset.applyTo(renamed).isEmpty)
        // An emptied field is the same as Use the file name.
        assertNull(VideoFix.open(renamed, automatic).withName("   ").applyTo(renamed).title)
    }

    @Test
    fun `empty, huge and multi line titles are cut to one line at the cap and never split a character`() {
        val fix = VideoFix.open(null, automatic)
        val huge = fix.withName("a".repeat(10_000))
        assertEquals(VideoCorrections.TITLE_MAX, huge.applyTo(VideoCorrection()).title?.length)
        val lines = fix.withName("One\nTwo\r\nThree").applyTo(VideoCorrection()).title
        assertEquals("One Two Three", lines)
        // An emoji (two chars) across the cap is dropped whole, not halved.
        val emoji = fix.withName("a".repeat(VideoCorrections.TITLE_MAX - 1) + "🎬").name
        assertFalse(emoji.last().isHighSurrogate())
        assertTrue(emoji.length <= VideoCorrections.TITLE_MAX)
        // An empty automatic name (a file called ".mkv") still opens and saves.
        val bare = VideoFix.open(null, "")
        assertEquals("", bare.name)
        assertNull(bare.applyTo(VideoCorrection()).title)
        assertEquals("X", bare.withName("X").applyTo(VideoCorrection()).title)
        // The stored title round trips through the stored format.
        val saved = huge.applyTo(VideoCorrection())
        assertEquals(saved, VideoCorrection.decode(saved.encode()))
    }

    @Test
    fun `the report is off until the viewer turns it on, and only a new title can be sent`() {
        val fix = VideoFix.open(null, automatic)
        assertFalse(fix.report)
        assertNull(fix.reportTitle())
        // The app's own reading says nothing about a wrong reading: the tick cannot go on.
        assertFalse(fix.canReport)
        assertFalse(fix.withReport(true).report)
        val renamed = fix.withName("Night Train (2020)")
        assertTrue(renamed.canReport)
        assertNull(renamed.reportTitle())
        assertEquals("Night Train (2020)", renamed.withReport(true).reportTitle())
        // Case alone is no new title.
        assertNull(fix.withName("night train (2019)").withReport(true).reportTitle())
        // A video renamed before can be reported without typing anything.
        val before = VideoFix.open(VideoCorrection(title = "Mine"), automatic)
        assertEquals("Mine", before.withReport(true).reportTitle())
        // Use the file name takes the tick off.
        assertFalse(before.withReport(true).useFileName().report)
        // Ticking alone changes nothing stored.
        assertFalse(before.withReport(true).changed)
    }

    @Test
    fun `two copies of one video each keep their own parts the viewer did not touch`() {
        val first = VideoCorrection(title = "Copy one name", pick = pick)
        val second = VideoCorrection(separate = true)
        val fix = VideoFix.open(first, automatic)
        // Only the match changed: each copy keeps its own title and Not the same video.
        val none = fix.withMatch(MatchChoice.None)
        assertEquals(VideoCorrection(title = "Copy one name", wrongMatch = true), none.applyTo(first))
        assertEquals(VideoCorrection(separate = true, wrongMatch = true), none.applyTo(second))
        // Only the name changed: each copy keeps its own match.
        val named = fix.withName("Both")
        assertEquals(VideoCorrection(title = "Both", pick = pick), named.applyTo(first))
        assertEquals(VideoCorrection(separate = true, title = "Both"), named.applyTo(second))
    }

    @Test
    fun `choosing, replacing and removing your own picture writes only its flag, and a save that did not touch it keeps it`() {
        val stored = VideoCorrection(separate = true, title = "Mine", pick = pick)
        val fix = VideoFix.open(stored, automatic)
        assertFalse(fix.ownPoster)
        val chosen = fix.withOwnPoster()
        assertTrue(chosen.changed)
        assertEquals(VideoCorrection(separate = true, title = "Mine", pick = pick, ownPoster = true), chosen.applyTo(stored))
        // Opened on a stored picture: nothing changed, nothing written, flag kept even with a rename.
        val withPicture = stored.copy(ownPoster = true)
        val reopened = VideoFix.open(withPicture, automatic)
        assertTrue(reopened.ownPoster && reopened.startOwnPoster)
        assertFalse(reopened.changed)
        assertEquals(withPicture, reopened.applyTo(withPicture))
        assertEquals(withPicture.copy(title = "Other"), reopened.withName("Other").applyTo(withPicture))
        // A replacement keeps the flag but is a change (the host writes the new file).
        val replaced = reopened.withOwnPoster()
        assertTrue(replaced.changed)
        assertEquals(withPicture, replaced.applyTo(withPicture))
        // Removing clears the flag, and a correction that was only a picture is then empty.
        assertEquals(stored, reopened.withoutOwnPoster().applyTo(withPicture))
        assertTrue(VideoFix.open(VideoCorrection(ownPoster = true), automatic).withoutOwnPoster().applyTo(VideoCorrection(ownPoster = true)).isEmpty)
        // Choosing and then taking it back in the same sheet changes nothing.
        assertFalse(fix.withOwnPoster().withoutOwnPoster().changed)
        // Each copy keeps its own other parts while all gain the flag.
        val copyA = VideoCorrection(pick = pick)
        val copyB = VideoCorrection(separate = true)
        assertEquals(VideoCorrection(pick = pick, ownPoster = true), chosen.applyTo(copyA))
        assertEquals(VideoCorrection(separate = true, ownPoster = true), chosen.applyTo(copyB))
    }

    @Test
    fun `a pick forces the lookup's question and a rename asks by its title, as before`() {
        val item = MediaItem(
            chatId = 7, messageId = 1, fileId = 1, title = "Idiot.2022.mkv", sizeBytes = 1, durationSec = 60, mimeType = "video/x-matroska",
            thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "Idiot.2022.mkv", caption = "",
        )
        val picked = VideoFix.open(null, "Idiot (2022)").withMatch(MatchChoice.Picked(showPick)).applyTo(VideoCorrection())
        val query = VideoCorrections.queryOf(item, MetaQuery(title = "Idiot", year = 2022), mapOf(item.id to picked))
        assertEquals(77, query?.tmdbId)
        val none = VideoFix.open(picked, "Idiot (2022)").withMatch(MatchChoice.None).applyTo(picked)
        assertEquals(MetaQuery(title = "Idiot", year = 2022), VideoCorrections.queryOf(item, MetaQuery(title = "Idiot", year = 2022), mapOf(item.id to none)))
        assertEquals(item.id, VideoCorrections.filesOf(item).single().id)
    }

    @Test
    fun `use the caption takes its first non blank line, cut whole, and saves like a typed name`() {
        val fix = VideoFix.open(null, automatic)
        assertEquals("", VideoFix.captionTitle(""))
        assertEquals("", VideoFix.captionTitle("  \n \r\n "))
        assertEquals(fix, fix.useCaption("   "))
        assertEquals("Dusk Road", VideoFix.captionTitle("\n  Dusk Road \nmore"))
        val used = fix.useCaption("Dusk Road\nHD")
        assertEquals("Dusk Road", used.name)
        assertEquals("Dusk Road", used.applyTo(VideoCorrection()).title)
        // Emoji and a 500-character caption: cut at TITLE_MAX, never inside a surrogate pair.
        assertEquals("\uD83C\uDFAC Road", VideoFix.captionTitle("\uD83C\uDFAC Road"))
        val long = VideoFix.captionTitle("a".repeat(500))
        assertEquals(VideoCorrections.TITLE_MAX, long.length)
        val emoji = VideoFix.captionTitle("\uD83C\uDFAC".repeat(500))
        assertTrue(emoji.length <= VideoCorrections.TITLE_MAX)
        assertFalse(emoji.last().isHighSurrogate())
    }

    @Test
    fun `use the caption skips fact labels in small caps and reads a file name down to its title`() {
        assertEquals("The Appakutty", VideoFix.captionTitle("\u2022 F\u026a\u029f\u1d07 \u0274\u1d00\u1d0d\u1d07 :  The.Appakutty.2026.1080p.AMZN.WEB-DL.Tamil.DDP5.1.H.265-.mkv"))
        assertEquals("Crime 302", VideoFix.captionTitle("\uD83D\uDCC1 File Name: Crime.302.2026.720p.mkv"))
        assertEquals("Kulfi", VideoFix.captionTitle("Title - Kulfi"))
        assertEquals("Dusk Road", VideoFix.captionTitle("Size: 1.2 GB\n\u2022 F\u026a\u029f\u1d07 \u0274\u1d00\u1d0d\u1d07 : \nDusk Road"))
        assertEquals("", VideoFix.captionTitle("Size: 1.2 GB"))
        // Garbage: no letters, a label with no value, labels only.
        assertEquals("", VideoFix.captionTitle("\u2022 :"))
        assertEquals("", VideoFix.captionTitle(":::"))
        assertEquals("", VideoFix.captionTitle("\ua730\u026a\u029f\u1d07 \u0274\u1d00\u1d0d\u1d07 :"))
        assertEquals("", VideoFix.captionTitle("\u2022 \u2022\n:\n\uFF26\uFF49\uFF4C\uFF45 \uFF4E\uFF41\uFF4D\uFF45:"))
    }
}
