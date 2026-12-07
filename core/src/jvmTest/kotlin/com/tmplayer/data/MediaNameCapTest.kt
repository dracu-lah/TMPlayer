package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * [MediaName] reads at most [MediaName.MAX_NAME_CHARS] characters of a name, because reading cost
 * grows with the length (about 1 s for 100,000 characters) and a hostile name must not hold up a
 * chat's whole listing. These pin the limit: a name up to it is read as written, a longer one
 * still gives its front, nothing throws, and a 100,000 character name is no longer slow.
 */
class MediaNameCapTest {

    private val cap = MediaName.MAX_NAME_CHARS

    /** A real shaped release name padded with tags to exactly [length] characters, extension included. */
    private fun releaseOfLength(length: Int): String {
        val head = "Harbour.Notes.S01E04.The.Lighthouse.1080p.WEB-DL"
        val tail = ".mkv"
        val tags = StringBuilder()
        while (head.length + tags.length + tail.length < length) tags.append(".DDP5.1.H.264-GRP")
        return (head + tags).take(length - tail.length) + tail
    }

    @Test
    fun aNameUpToTheCapIsReadAsWritten() {
        for (length in listOf(cap - 50, cap - 1, cap)) {
            val name = releaseOfLength(length)
            assertEquals(length, name.length)
            val p = MediaName.parse(name, maxYear = 2030)
            assertEquals("title at $length", "Harbour Notes", p.title)
            assertEquals("season at $length", 1, p.season)
            assertEquals("episode at $length", 4, p.episode)
            assertEquals("episode name at $length", "The Lighthouse", MediaName.episodeName(name))
            assertEquals("tile at $length", "Harbour Notes S01E04", MediaName.tileTitle(name, maxYear = 2030))
        }
    }

    @Test
    fun aNameOverTheCapStillGivesItsFront() {
        for (length in listOf(cap + 1, cap + 200, 100_000)) {
            val name = releaseOfLength(length)
            val p = MediaName.parse(name, maxYear = 2030)
            assertEquals("title at $length", "Harbour Notes", p.title)
            assertEquals("season at $length", 1, p.season)
            assertEquals("episode at $length", 4, p.episode)
        }
    }

    @Test
    fun whatLiesPastTheCapIsNotRead() {
        val late = "Harbour Notes " + "a".repeat(cap) + " S01E04.mkv"
        val p = MediaName.parse(late, maxYear = 2030)
        assertNull("an episode code past the cap is not read", p.episode)
        assertTrue(p.title.startsWith("Harbour Notes aaaa"))
        assertTrue("the title is no longer than the cap", p.title.length <= cap)
    }

    @Test
    fun theCutNeverSplitsASurrogatePair() {
        // An emoji (two chars) whose first half is the cap's last character.
        val name = "Harbour Notes S01E04 " + "a".repeat(cap - 22) + "🎬" + "b".repeat(50) + ".mkv"
        assertEquals('\uD83C', name[cap - 1])
        val p = MediaName.parse(name, maxYear = 2030)
        assertEquals(4, p.episode)
        assertFalse("no lone surrogate in the title", hasLoneSurrogate(p.title))
        assertTrue(p.title.isNotEmpty())
        assertFalse("no lone surrogate in the tile", hasLoneSurrogate(MediaName.tileTitle(name, maxYear = 2030).orEmpty()))
    }

    private fun hasLoneSurrogate(text: String): Boolean = text.indices.any { i ->
        val c = text[i]
        (c.isHighSurrogate() && !text.getOrElse(i + 1) { 'x' }.isLowSurrogate()) ||
            (c.isLowSurrogate() && !text.getOrElse(i - 1) { 'x' }.isHighSurrogate())
    }

    @Test
    fun theCaptionsFirstLineIsCappedToo() {
        val caption = "Harbour Notes S02E04 " + "word ".repeat(40_000)
        val p = MediaName.parse("harbour_notes_720p.mkv", caption, maxYear = 2030)
        assertEquals("Harbour Notes", p.title)
        assertEquals(2, p.season)
        assertEquals(4, p.episode)
    }

    @Test
    fun hostileNamesOf100kCharactersAreFast() {
        val names = listOf(
            "[Group] " + "- 1 ".repeat(25_000),
            "OVA".repeat(33_000),
            "Harbour Notes S01E04 " + "Sky Garden ".repeat(9_000) + ".mkv",
            "(".repeat(100_000),
            "\u0000".repeat(100_000),
        )
        // About 1 s each before the cap, a few milliseconds after: the bound is far above what a slow machine needs.
        val elapsed = measureTimeMillis {
            for (name in names) {
                MediaName.parse(name)
                MediaName.parse(name, name)
                MediaName.looseEpisode(name)
                MediaName.episodeName(name)
                MediaName.tileTitle(name, name)
                MediaName.languages(name)
            }
        }
        assertTrue("took $elapsed ms for ${names.size} hostile names", elapsed < 5_000)
    }
}
