package com.tmplayer.data

import org.json.JSONArray
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderMarksTest {

    private fun folder(id: Int, title: String, icon: String = "Custom", color: Int = -1) = ChatFolderSummary(id, title, icon, color)

    private fun written(mark: FolderMark): String = listOfNotNull(
        mark.glyph.key, mark.hue.key, mark.emoji ?: "".takeIf { mark.letter != null }, mark.letter,
    ).joinToString(":")

    @Test
    fun `the shared cases`() {
        val cases = JSONArray(javaClass.getResource("/folder-marks.json")!!.readText())
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val rows = case.getJSONArray("folders")
            val folders = List(rows.length()) { n ->
                val f = rows.getJSONArray(n)
                folder(f.getInt(0), f.getString(1), f.getString(2), f.getInt(3))
            }
            val marks = FolderMarks.of(folders, FolderMarks.parse(case.getString("choices")))
            val expected = case.getJSONArray("marks")
            assertEquals(List(expected.length()) { expected.getString(it) }, folders.map { written(marks.getValue(it.id)) }, case.getString("name"))
        }
    }

    @Test
    fun `an emoji the device cannot draw is passed over`() {
        val mark = FolderMarks.of(listOf(folder(2, "🦄 Work")), drawable = { false }).getValue(2)
        assertEquals(FolderGlyph.WORK, mark.glyph)
        assertNull(mark.emoji)
    }

    @Test
    fun `up to eight folders without a Telegram colour never share one`() {
        val random = Random(20261223)
        val names = listOf("Movies", "movie", "Zq", "Work", "News", "Kids", "a", "b")
        repeat(3_000) {
            val ids = LinkedHashSet<Int>()
            val size = random.nextInt(1, 9)
            while (ids.size < size) ids.add(random.nextInt(2, 256))
            val marks = FolderMarks.of(ids.map { folder(it, names.random(random)) })
            assertEquals(size, marks.values.map { it.hue }.toSet().size, "$ids")
        }
    }

    @Test
    fun `reorder, a choice and a new folder move nobody else`() {
        val folders = listOf(folder(2, "Movies"), folder(3, "Work"), folder(4, "movies"), folder(5, "Zq"))
        val marks = FolderMarks.of(folders)
        assertEquals(marks, FolderMarks.of(folders.reversed()))
        val chosen = FolderMarks.of(folders, mapOf(3 to FolderMarkChoice(FolderGlyph.CAT, FolderHue.SLATE)))
        assertEquals(marks - 3, chosen - 3)
        assertEquals(FolderMark(FolderGlyph.CAT, FolderHue.SLATE), chosen[3])
        val more = FolderMarks.of(folders + folder(6, "Movie"))
        assertEquals(marks, more - 6)
    }

    @Test
    fun `thirty folders and odd ids and names all have a mark`() {
        val odd = listOf("", "   ", "WWWWWWWWWWWW", "🎬", "👨‍👩‍👧", "\uD800", "My\uDFFF")
        val folders = (odd + List(30) { "Folder $it" }).mapIndexed { i, name -> folder(i + 2, name) } +
            listOf(folder(0, "Zq"), folder(-7, "Zq"), folder(Int.MAX_VALUE, "Zq"), folder(Int.MIN_VALUE, "Zq"), folder(99, "x", color = 42))
        assertEquals(folders.size, FolderMarks.of(folders).size)
    }

    @Test
    fun `choosing the folder glyph brings the letter back`() {
        val mark = FolderMarks.of(listOf(folder(2, "Work")), mapOf(2 to FolderMarkChoice(FolderGlyph.FOLDER))).getValue(2)
        assertEquals("W", mark.letter)
    }

    @Test
    fun `words are found whole, without accents, and inside names written without spaces`() {
        assertEquals(FolderConcept.FILM, FolderWords.concept("Películas"))
        assertEquals(FolderConcept.FILM, FolderWords.concept("PELICULAS"))
        assertEquals(FolderConcept.STUDY, FolderWords.concept("учеба"))
        assertEquals(FolderConcept.MUSIC, FolderWords.concept("私の音楽リスト"))
        assertEquals(FolderConcept.FILM, FolderWords.concept("أفلام"))
        assertEquals(FolderConcept.MUSIC, FolderWords.concept("my_music-list"))
        assertNull(FolderWords.concept("Homework"))
        assertNull(FolderWords.concept("Artist"))
    }

    @Test
    fun `no word belongs to two concepts`() {
        val owners = HashMap<String, FolderConcept>()
        for (concept in FolderConcept.entries) {
            for (word in concept.words.split(' ').map(FolderWords::fold)) {
                val owner = owners.getOrPut(word) { concept }
                assertEquals(owner, concept, word)
            }
        }
    }

    @Test
    fun `choices round trip and drop what they do not know`() {
        val choices = mapOf(3 to FolderMarkChoice(FolderGlyph.CLAPPER, FolderHue.BLUE), 7 to FolderMarkChoice(hue = FolderHue.RED))
        assertEquals("3:clapper:blue,7::red", FolderMarks.encode(choices))
        assertEquals(choices, FolderMarks.parse("3:clapper:blue,7::red"))
        assertEquals(mapOf(3 to FolderMarkChoice(hue = FolderHue.RED)), FolderMarks.parse("3:spaceship:red,4:x:y,3:work:blue,x::red,5:work"))
        assertEquals(200, FolderMarks.parse((1..500).joinToString(",") { "$it::red" }).size)
    }

    @Test
    fun `a saved Home of the version before keeps its folders, with no colour`() {
        val color = 0x5A5A5A5A
        val rows = listOf(HomeRow.Folders(listOf(ChatFolderSummary(3, "Clips", "Custom", color))))
        val now = HomeCache.encodeBinary(
            HomeCache.Snapshot(loaded = emptyMap(), recent = null, partial = emptySet(), art = emptyMap(), savedAt = 10L, rows = rows),
        )
        assertEquals(rows, HomeCache.decodeBinary(now)!!.rows)
        // Version 3 is the same frame without the colour's four bytes, and without the three bytes
        // version 7 ends on (the carousel's pages, the drawn layout, the card shape).
        val at = (0..now.size - 4).first { i -> (0..3).all { now[i + it] == 0x5A.toByte() } }
        val old = now.copyOfRange(0, at) + now.copyOfRange(at + 4, now.size - 3)
        old[4] = 3
        var hash = 0x811C9DC5.toInt()
        for (i in 9 until old.size) hash = (hash xor (old[i].toInt() and 0xFF)) * 0x01000193
        for (i in 0..3) old[5 + i] = (hash ushr (24 - 8 * i)).toByte()
        val folders = (HomeCache.decodeBinary(old)!!.rows.single() as HomeRow.Folders).folders
        assertEquals(listOf(ChatFolderSummary(3, "Clips", "Custom")), folders)
        assertTrue(HomeCache.decodeBinary(old.copyOf(old.size - 2)) == null)
    }
}
