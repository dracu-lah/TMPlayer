package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real release names as the chats post them, read into the question TMDB is asked, and the pick among its answers. */
class MetaPickTest {

    private fun of(name: String) = MetaQuery.of(name) ?: error("no query for $name")

    @Test
    fun aDubbedFilmKeepsItsTitleYearAndLanguages() {
        val q = of("Clap.2022.1080p.10bit.AMZN.WEBRip.Tamil-Hindi.DDP2.0.x265.HEVC.ESub-iP0OL.mkv")
        assertEquals("Clap", q.title)
        assertEquals(2022, q.year)
        assertEquals(MetaKind.Film, q.kind)
        assertEquals(listOf("ta", "hi"), q.languages)
    }

    @Test
    fun aTwoLetterTitleInBracketsWithItsYear() {
        val q = of("DC (2026) 720p 10bit DS4K SNXT WEBRip x265 HEVC Hindi HE-AAC 2.0 ESubs ~ MDSrK.mkv")
        assertEquals("DC", q.title)
        assertEquals(2026, q.year)
        assertEquals(MetaKind.Film, q.kind)
        assertEquals(listOf("hi"), q.languages)
    }

    @Test
    fun aSeasonSplitInTwoFilesIsAShowFromItsFirstEpisode() {
        val q = of("Chainsmoker.Cat.S01E01-06.1080p.HEVC.WEB-DL.Hindi-Japan.mkv")
        assertEquals("Chainsmoker Cat", q.title)
        assertEquals(MetaKind.Show, q.kind)
        assertEquals(1, q.season)
        assertEquals(1, q.episode)
        assertEquals(listOf("hi", "ja"), q.languages)
        val parsed = com.tmplayer.data.MediaName.parse("Chainsmoker.Cat.S01E07-12.1080p.HEVC.WEB-DL.Hindi-Japan.mkv")
        assertEquals(7, parsed.episode)
        assertEquals(12, parsed.lastEpisode)
        // A picture height after the dash is no last episode.
        assertNull(com.tmplayer.data.MediaName.parse("Harbour.Notes.S01E05-720p.mkv").lastEpisode)
    }

    @Test
    fun malayalamFilmsAndHindiSeasonPacks() {
        val boys = of("Manjummel.Boys.2024.Malayalam.1080p.WEB-DL.mkv")
        assertEquals("Manjummel Boys", boys.title)
        assertEquals(2024, boys.year)
        assertEquals(listOf("ml"), boys.languages)
        val pack = of("Panchayat.S03.Complete.Hindi.720p.mkv")
        assertEquals("Panchayat", pack.title)
        assertEquals(MetaKind.Show, pack.kind)
        assertEquals(3, pack.season)
    }

    private fun candidate(id: String, title: String, year: Int?, language: String = "") =
        MetaCandidate(id, listOf(title, title), year, "", null, null, originalLanguage = language)

    @Test
    fun theSameWordsComeBeforeTheSameYearAndTheYearBeforeTheLanguage() {
        val q = of("Clap.2022.Tamil.mkv")
        val list = listOf(
            candidate("near", "Clap", 2021, "ta"),
            candidate("exact", "Clap", 2022, "en"),
        )
        assertEquals("exact", MetaPick.best(q, list, show = false)?.id)
        val tie = listOf(candidate("first", "Clap", 2022, "en"), candidate("tamil", "Clap", 2022, "ta"))
        assertEquals("tamil", MetaPick.best(q, tie, show = false)?.id)
        val plain = listOf(candidate("first", "Clap", 2022), candidate("second", "Clap", 2022))
        assertEquals("the provider's order breaks a tie", "first", MetaPick.best(q, plain, show = false)?.id)
    }

    @Test
    fun nothingThatFailsTheTitleCheckIsPicked() {
        val q = of("Coast walk day 2 2023.mp4")
        assertNull(MetaPick.best(q, listOf(candidate("x", "Coastal Walks", 2023)), show = false))
    }

    /** Two films called "Idiot" in 2022 (Czech and Tamil, 2026-11-07): the channel's handle must not eat the language. */
    @Test
    fun aLanguageAfterTheChannelHandleBreaksATieBetweenTwoFilmsOfTheSameNameAndYear() {
        val q = of("Idiot_2022_@Cinemahub182_Tamil_HQ_HDRip_1080p_HEVC_DD5_1_192Kbp.mkv")
        assertEquals("Idiot", q.title)
        assertEquals(2022, q.year)
        assertEquals(listOf("ta"), q.languages)
        val czech = MetaCandidate("959848", listOf("Idiot"), 2022, "", null, null, originalLanguage = "cs")
        val tamil = MetaCandidate("880780", listOf("Idiot", "\u0b87\u0b9f\u0bbf\u0baf\u0b9f\u0bcd"), 2022, "", null, null, originalLanguage = "ta")
        assertEquals("880780", MetaPick.best(q, listOf(czech, tamil), show = false)?.id)
    }

    private fun biggBoss() = listOf(
        MetaCandidate("tamil", listOf("Bigg Boss"), 2017, "", null, null, originalLanguage = "ta"),
        MetaCandidate("malayalam", listOf("Bigg Boss"), 2018, "", null, null, originalLanguage = "ml"),
        MetaCandidate("telugu", listOf("Bigg Boss"), 2017, "", null, null, originalLanguage = "te"),
        MetaCandidate("kannada", listOf("Bigg Boss"), 2013, "", null, null, originalLanguage = "kn"),
    )

    /** HX24: the Malayalam "Bigg Boss" of a chat named for Malayalam showed TMDB's first, the Tamil one. */
    @Test
    fun theChatsLanguageBreaksATieBetweenShowsOfOneName() {
        val q = of("Bigg Boss S08E50.mkv")
        assertEquals("tamil", MetaPick.best(q, biggBoss(), show = true)?.id)
        val hinted = q.withHints(com.tmplayer.data.MediaName.languageHints("Deonnn Malayalam Shows"))
        assertEquals(listOf("ml"), hinted.hints)
        assertEquals("malayalam", MetaPick.best(hinted, biggBoss(), show = true)?.id)
    }

    @Test
    fun aHintNeverOutweighsTheFilesOwnLanguageOrTheYear() {
        val ownWords = of("Bigg Boss S08E50 Telugu.mkv").withHints(listOf("ml"))
        assertEquals("telugu", MetaPick.best(ownWords, biggBoss(), show = true)?.id)
        val byYear = of("Bigg Boss 2017 S08E50.mkv").withHints(listOf("ml"))
        assertEquals("tamil", MetaPick.best(byYear, biggBoss(), show = true)?.id)
    }

    @Test
    fun aHintIsNeverAReasonToAccept() {
        val q = of("Coast walk day 2 2023.mp4").withHints(listOf("ta"))
        assertNull(MetaPick.best(q, listOf(candidate("x", "Coastal Walks", 2023, "ta")), show = false))
        // A chat that names a language no candidate has changes nothing.
        val q2 = of("Bigg Boss S08E50.mkv").withHints(listOf("fr"))
        assertEquals("tamil", MetaPick.best(q2, biggBoss(), show = true)?.id)
    }

    @Test
    fun hintsAreInTheCacheKeyOnlyWhenThereAreSome() {
        val q = of("Bigg Boss S08E50.mkv")
        assertEquals(q.cacheKey("en"), q.withHints(emptyList()).cacheKey("en"))
        org.junit.Assert.assertNotEquals(q.cacheKey("en"), q.withHints(listOf("ml")).cacheKey("en"))
    }

    @Test
    fun languageHintsReadAChatTitle() {
        val h = com.tmplayer.data.MediaName::languageHints
        assertEquals(listOf("ml"), h("Malayalam Movies HD"))
        assertEquals(listOf("ta", "te"), h("Tamil Telugu Latest"))
        assertEquals(emptyList<String>(), h("Cinema_paradasio"))
        // Short forms inside a chat title are not languages.
        assertEquals(emptyList<String>(), h("Mal Tam Hin Eng"))
        assertEquals(emptyList<String>(), h(""))
    }

    @Test
    fun theChatRegistryHandsHintsToAnItemsQuery() {
        com.tmplayer.online.ChatLanguageHints.clear()
        assertEquals(false, com.tmplayer.online.ChatLanguageHints.knows(7L))
        com.tmplayer.online.ChatLanguageHints.note(7L, "Malayalam Shows")
        com.tmplayer.online.ChatLanguageHints.note(8L, "Plain chat")
        assertEquals(listOf("ml"), com.tmplayer.online.ChatLanguageHints.of(7L))
        assertEquals(emptyList<String>(), com.tmplayer.online.ChatLanguageHints.of(8L))
        assertEquals(true, com.tmplayer.online.ChatLanguageHints.knows(8L))
        com.tmplayer.online.ChatLanguageHints.note(7L, "Renamed")
        assertEquals(emptyList<String>(), com.tmplayer.online.ChatLanguageHints.of(7L))
        com.tmplayer.online.ChatLanguageHints.clear()
    }

    @Test
    fun aHintIsBelowEveryOtherStepAndOnlyBreaksAnExactTie() {
        // A near-year candidate with the exact words must beat a hinted candidate with no year at all.
        val q = of("Bigg Boss 2018 S08E50.mkv").withHints(listOf("ml"))
        val nearYear = MetaCandidate("near", listOf("Bigg Boss"), 2017, "", null, null, originalLanguage = "ta")
        val hintedNoYear = MetaCandidate("hinted", listOf("Bigg Boss"), null, "", null, null, originalLanguage = "ml")
        assertEquals("near", MetaPick.best(q, listOf(hintedNoYear, nearYear), show = true)?.id)
        assertTrue(MetaPick.score(q, nearYear) > MetaPick.score(q, hintedNoYear))
        // Between equals it still decides.
        val a = MetaCandidate("a", listOf("Bigg Boss"), 2018, "", null, null, originalLanguage = "ta")
        val b = MetaCandidate("b", listOf("Bigg Boss"), 2018, "", null, null, originalLanguage = "ml")
        assertEquals("b", MetaPick.best(q, listOf(a, b), show = true)?.id)
    }

    @Test
    fun theRegistryIsSafeUnderConcurrentWritersAndScalesTo5000Chats() {
        com.tmplayer.online.ChatLanguageHints.clear()
        val started = System.nanoTime()
        val threads = (0 until 8).map { t ->
            Thread { for (n in 0 until 600) com.tmplayer.online.ChatLanguageHints.note((t * 600 + n).toLong(), if (n % 3 == 0) "Malayalam Chat $n" else "Chat $n") }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        val millis = (System.nanoTime() - started) / 1_000_000
        // 4,800 chats over 64 shards of 128: every one is known and none was lost to a race.
        var known = 0
        var withHint = 0
        for (id in 0L until 4_800L) {
            if (com.tmplayer.online.ChatLanguageHints.knows(id)) known++
            if (com.tmplayer.online.ChatLanguageHints.of(id) == listOf("ml")) withHint++
        }
        assertEquals(4_800, known)
        assertEquals(1_600, withHint)
        assertTrue("took $millis ms", millis < 5_000)
        // Past the bound a chat is just not noted and asks without hints; nothing throws.
        for (id in 10_000L until 20_000L) com.tmplayer.online.ChatLanguageHints.note(id, "Tamil $id")
        assertTrue(com.tmplayer.online.ChatLanguageHints.of(1L).isEmpty() || com.tmplayer.online.ChatLanguageHints.knows(1L))
        com.tmplayer.online.ChatLanguageHints.clear()
    }

    @Test
    fun dottedAcronymsMatchBothDottedAndUndottedTitles() {
        val arm = of("A.R.M.2024")
        assertEquals("A.R.M", arm.title)
        assertEquals(2024, arm.year)
        assertNull(MetaQuery.of("A.B.mp4"))
        assertNull(MetaQuery.of("I.M.G.mp4"))

        assertEquals("1", MetaPick.best(arm, listOf(candidate("1", "ARM", 2024, "ml")), show = false)?.id)
        assertEquals("2", MetaPick.best(arm, listOf(candidate("2", "A.R.M.", 2024, "ml")), show = false)?.id)

        val swat = of("S.W.A.T.S01E01.720p.mkv")
        assertEquals("S.W.A.T", swat.title)
        assertEquals("swat", MetaPick.best(swat, listOf(candidate("swat", "SWAT", 2017, "en")), show = true)?.id)
        assertEquals("swat2", MetaPick.best(of("SWAT.S01E01.mkv"), listOf(candidate("swat2", "S.W.A.T.", 2017, "en")), show = true)?.id)

        val mash = of("M.A.S.H.1970.1080p.mkv")
        assertEquals("mash", MetaPick.best(mash, listOf(candidate("mash", "M*A*S*H", 1970, "en")), show = false)?.id)
        assertEquals("mash2", MetaPick.best(mash, listOf(candidate("mash2", "MASH", 1970, "en")), show = false)?.id)
    }

    @Test
    fun headBeforeSubtitleMatchesOnlyWhenYearOrEpisodeCodeConfirmsAndRanksBelowExact() {
        assertEquals("b1", MetaPick.best(of("Bouma.2025.1080p.mkv"), listOf(candidate("b1", "Bouma: The Beginning", 2025)), show = false)?.id)
        assertEquals("b2", MetaPick.best(of("Bouma.S01E01.mkv"), listOf(candidate("b2", "Bouma: The Beginning", 2025)), show = true)?.id)
        assertEquals("p2", MetaPick.best(of("Pushpa 2 2024.mkv"), listOf(candidate("p2", "Pushpa 2: The Rule", 2024)), show = false)?.id)
        assertEquals("s2", MetaPick.best(of("Stree 2 2024.mkv"), listOf(candidate("s2", "Stree 2: Sarkate Ka Aatank", 2024)), show = false)?.id)
        assertEquals("656908", MetaPick.best(of("Ramayana 2026.mkv"), listOf(candidate("656908", "Ramayana: Part One", 2026)), show = false)?.id)
        assertEquals(
            "kcf",
            MetaPick.best(
                of("Kerala Crime Files S01E06.mkv"),
                listOf(candidate("kcf", "Kerala Crime Files: Shiju, Parayil Veedu, Neendakara", 2023)),
                show = true,
            )?.id,
        )

        // False-positive guards: wrong sequel number, years 3 apart, yearless one-word film, short/generic heads, subtitle-only.
        assertNull(MetaPick.best(of("Pushpa 2024.mkv"), listOf(candidate("p2", "Pushpa 2: The Rule", 2024)), show = false))
        assertNull(MetaPick.best(of("Ramayana 2023.mkv"), listOf(candidate("656908", "Ramayana: Part One", 2026)), show = false))
        assertNull(MetaPick.best(of("Kalki.1080p.mkv"), listOf(candidate("k", "Kalki: Part One", 2024)), show = false))
        assertNull(MetaPick.best(of("Star 1977.mkv"), listOf(candidate("sw", "Star: Wars", 1977)), show = false))
        assertNull(MetaPick.best(of("Part 1 2024.mkv"), listOf(candidate("pt", "Part 1: The Dark Origin", 2024)), show = false))
        assertNull(MetaPick.best(of("The Rule 2024.mkv"), listOf(candidate("p2", "Pushpa 2: The Rule", 2024)), show = false))

        // Exact words outrank head-before-subtitle.
        val both = listOf(candidate("sub", "Pushpa 2: The Rule", 2024, "te"), candidate("exact", "Pushpa 2", 2024, "en"))
        assertEquals("exact", MetaPick.best(of("Pushpa 2 2024 Telugu.mkv"), both, show = false)?.id)
    }

    @Test
    fun romanisedSpellingAndSorensenDiceMatchOnlyWhenBackedByYearCodeOrRuntime() {
        assertEquals("mb", MetaPick.best(of("Manjumel Boys 2024.mkv"), listOf(candidate("mb", "Manjummel Boys", 2024)), show = false)?.id)
        assertEquals("av", MetaPick.best(of("Avesham 2024.mkv"), listOf(candidate("av", "Aavesham", 2024)), show = false)?.id)
        assertEquals("bb2", MetaPick.best(of("Bahubali 2 2017.mkv"), listOf(candidate("bb2", "Baahubali 2: The Conclusion", 2017)), show = false)?.id)
        assertEquals("rm", MetaPick.best(of("Romancham 2023.mkv"), listOf(candidate("rm", "Romaancham", 2023)), show = false)?.id)
        assertEquals("ps", MetaPick.best(of("Ponniyin Selvam 2022.mkv"), listOf(candidate("ps", "Ponniyin Selvan", 2022)), show = false)?.id)
        assertEquals("show", MetaPick.best(of("Manjumel Boys S01E02.mkv"), listOf(candidate("show", "Manjummel Boys", 2024)), show = true)?.id)

        // Without year, episode code or verified runtime, spelling and Dice variants are rejected.
        assertNull(MetaPick.best(of("Manjumel Boys 1080p.mkv"), listOf(candidate("mb", "Manjummel Boys", 2024)), show = false))
        assertNull(MetaPick.best(of("Avesham 1080p.mkv"), listOf(candidate("av", "Aavesham", 2024)), show = false))
        assertNull(MetaPick.best(of("Bahubali 2 1080p.mkv"), listOf(candidate("bb2", "Baahubali 2", 2017)), show = false))

        // Short titles and sequel number mismatches never match by spellingKey or Sorensen-Dice.
        assertNull(MetaPick.best(of("Bad 2020.mkv"), listOf(candidate("p", "Pad", 2020)), show = false))
        assertNull(MetaPick.best(of("Thor 2011.mkv"), listOf(candidate("t", "Tor", 2011)), show = false))
        assertNull(MetaPick.best(of("Ponniyin Selvan 1 2022.mkv"), listOf(candidate("ps2", "Ponniyin Selvan 2", 2023)), show = false))
    }

    @Test
    fun languageNamedShowsBeatBareShowOfAnotherLanguageWhileFilmsKeepStrippedTitle() {
        val shows = listOf(
            candidate("hi", "Bigg Boss", 2006, "hi"),
            candidate("ta", "Bigg Boss Tamil", 2017, "ta"),
        )
        assertEquals("ta", MetaPick.best(of("Bigg Boss S08E01 Tamil.mkv"), shows, show = true)?.id)
        assertEquals("hi", MetaPick.best(of("Bigg Boss S08E01.mkv"), shows, show = true)?.id)

        val films = listOf(
            candidate("plain", "Harbour Notes", 2022, "ta"),
            candidate("suffixed", "Harbour Notes Tamil", 2022, "ta"),
        )
        assertEquals("plain", MetaPick.best(of("Harbour Notes Tamil 2022 1080p.mkv"), films, show = false)?.id)
    }

    @Test
    fun romanNumeralsAndNumberWordsMatchInSquashedFormOnly() {
        assertTrue(MetaMatch.accepts("Rocky 2", 1979, listOf("Rocky II"), 1979))
        assertTrue(MetaMatch.accepts("Oceans 11", 2001, listOf("Ocean's Eleven"), 2001))
        assertTrue(MetaMatch.accepts("Fast 12", 2026, listOf("Fast XII"), 2026))
        // Normalised form is unchanged; lone "i" and embedded digits ("Se7en") stay untouched.
        assertEquals("one piece", MetaMatch.normalise("One Piece"))
        assertEquals("iamlegend", MetaMatch.squash("I Am Legend"))
        assertEquals("se7en", MetaMatch.squash("Se7en"))
        assertFalse(MetaMatch.accepts("1 Am Legend", 2007, listOf("I Am Legend"), 2007))
        assertFalse(MetaMatch.accepts("Seven", 1995, listOf("Se7en"), 1995))
    }

    @Test
    fun tooLongFilmAndSeasonOnePremiereYearRules() {
        val film = MetaInfo(MetaProvider.Tmdb, "10", MetaKind.Film, "Short Film", year = 2022)
        val parsedFilm = com.tmplayer.data.ParsedName(title = "Short Film", year = 2022)
        // 90 min runtime -> 2 * 90 + 30 = 210 min (12600 s). 211 min is rejected; 200 min stays accepted.
        assertTrue(MetaConfidence.tooLongForFilm(211 * 60, 90))
        assertFalse(MetaConfidence.tooLongForFilm(200 * 60, 90))
        assertNull(MetaConfidence.basis(parsedFilm, film, durationSec = 211 * 60, runtimeMin = 90))
        assertEquals(MatchBasis.TitleAndYear, MetaConfidence.basis(parsedFilm, film, durationSec = 200 * 60, runtimeMin = 90))

        // Season 1 file year must agree with premiere year; season 2 later year still passes.
        val show = MetaInfo(MetaProvider.Tmdb, "20", MetaKind.Show, "Loki", year = 2021)
        val s1Wrong = com.tmplayer.data.ParsedName(title = "Loki", year = 2024, season = 1, episode = 1)
        val s1Right = com.tmplayer.data.ParsedName(title = "Loki", year = 2021, season = 1, episode = 1)
        val s2Later = com.tmplayer.data.ParsedName(title = "Loki", year = 2023, season = 2, episode = 1)
        assertNull(MetaConfidence.basis(s1Wrong, show))
        assertEquals(MatchBasis.TitleAndYear, MetaConfidence.basis(s1Right, show))
        assertEquals(MatchBasis.TitleAndYear, MetaConfidence.basis(s2Later, show))
    }
}
