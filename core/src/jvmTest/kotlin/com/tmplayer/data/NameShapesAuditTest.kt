package com.tmplayer.data

import com.tmplayer.online.MetaQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shapes the name audit on a real, large account found (NP1, 2026-12-08), each with an invented
 * title. The same shapes are rows of `names/corpus.tsv`; these tests add the edges the corpus cannot
 * say: what must NOT change, and the poster question.
 */
class NameShapesAuditTest {

    private fun parse(name: String) = MediaName.parse(name, maxYear = 2027)

    @Test
    fun `a real tracker address is still dropped`() {
        assertEquals("Workshop", parse("www.creatorfiles.org - Workshop 2022 1080p.mkv").title)
        assertEquals("Workshop", parse("Workshop.2022.1080p.x264-[Mkvking.com].mkv").title)
        assertEquals("Workshop", parse("[www.Site.org] Workshop 2022 720p.mkv").title)
        // An ending no title word has is a site wherever it stands.
        assertEquals("Workshop", parse("tracker.cc.Workshop.2022.1080p.mkv").title)
    }

    @Test
    fun `a title that is only dotted words keeps them`() {
        assertEquals("Hold Me", parse("Hold.Me.mkv").title)
        assertEquals("Walk To Her", parse("Walk.To.Her.2022.1080p.WEB-DL.mkv").title)
        assertEquals(2022, parse("Walk.To.Her.2022.1080p.WEB-DL.mkv").year)
    }

    @Test
    fun `mathematical letters read as the plain ones`() {
        assertEquals("Hello 2", parse("𝐇𝐞𝐥𝐥𝐨 𝟐.mkv").title)
    }

    @Test
    fun `a year then a dash is the video's year only with a title after it and no other year`() {
        val dated = parse("1965 - La Casa Blu.mp4")
        assertEquals("La Casa Blu", dated.title)
        assertEquals(1965, dated.year)
        // A number that is the title keeps being one.
        assertEquals("1917", parse("1917 (2019) 1080p.mkv").title)
        // A year that is no video's year (past next year) is not taken.
        val far = parse("2090 - La Casa Blu.mp4")
        assertNull(far.year)
        // A date in front is no year and no title.
        assertNull(parse("2023-12-07 12-14-50.mkv").year)
    }

    @Test
    fun `a year with a dash and an episode code stays an episode`() {
        val episode = parse("2021 - Harbour Tales S01E02.mkv")
        assertEquals(1, episode.season)
        assertEquals(2, episode.episode)
    }

    @Test
    fun `a bracket that opens in the title is kept shut, and one that opens nothing goes`() {
        assertEquals("Harbour (Lights)", parse("Harbour (Lights) (2019) 1080p.mkv").title)
        assertEquals("Night Train", parse("Night Train (2024) 1080p.mkv").title)
        assertEquals("Night Train", parse("Night Train [1080p].mkv").title)
        assertEquals("Night Train", parse("Night Train (").title)
    }

    @Test
    fun `a copy counter is dropped and a number title is kept`() {
        assertEquals("snake", parse("snake (4).mp4").title)
        assertEquals("snake", parse("snake(4).mp4").title)
        assertEquals("18 (12)", parse("18 (12).mp4").title)
        assertEquals(2019, parse("Night Train (2019).mp4").year)
    }

    @Test
    fun `half a picture size is no year`() {
        assertNull(parse("Harbour Clip 1920x1080.mp4").year)
        assertNull(parse("Harbour Clip 1080x1920.mp4").year)
        assertEquals(2019, parse("Harbour Clip 2019 1920x1080.mp4").year)
    }

    @Test
    fun `a random id is generic and asks the poster service nothing`() {
        val instagram = "AQPUK8FDgxqQzJvMPqihvWf_xhEFR2j4NIig4HtBv_tQ_psWJPGPKGgT482p2Lj.mp4"
        assertTrue(MediaText.isGenericName(instagram))
        assertTrue(MediaText.isGenericName("Kbojw2D5PqBTOgAZ.mp4"))
        assertTrue(MediaText.isGenericName("KVDM9R4GmgGxNIe6xfa6+sNq57vAmIHo.mp4"))
        assertNull(MetaQuery.of("Kbojw2D5PqBTOgAZ.mp4"))
        assertNull(MetaQuery.of("IGDownloader_App_774481420A65DE1B0620A2EFF27036A0_video_dashinit.mp4"))
        // Names with words in them are not ids, mixed case and digits or not.
        assertFalse(MediaText.isGenericName("WhatsAppVideo2024.mp4"))
        assertFalse(MediaText.isGenericName("Harbour.A.Legend.Chapter.1.2025.1080p.mkv"))
        assertFalse(MediaText.isGenericName("Harbour-Lights-No-Way-Home-2021.mkv"))
        assertFalse(MediaText.isGenericName("Tom-and-Marlow-1940.mp4"))
        assertNotNull(MetaQuery.of("Lantara2025.mkv"))
    }

    @Test
    fun `a sentence is no title to look up, but a long title with a year is`() {
        val caption = "Delighted to have the incredibly talented kids join me in my upcoming project directed by somebody"
        assertNull(MetaQuery.of(caption.replace(' ', '_') + ".mp4"))
        val long = MetaQuery.of("Riusciranno_i_nostri_amici_a_ritrovare_la_strada_di_casa_1968.mp4")
        assertNotNull(long)
        assertEquals(1968, long.year)
    }

    @Test
    fun `a title of dotted words asks for the whole title`() {
        val query = MetaQuery.of("Hollow.Me.4.2024.1080p.WEBRip.mkv")
        assertNotNull(query)
        assertEquals("Hollow Me 4", query.title)
        assertEquals(2024, query.year)
    }
}
