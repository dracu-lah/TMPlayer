package com.tmplayer.ui.browse

import com.tmplayer.data.PlayPolicy
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.PosterChoices
import com.tmplayer.online.WhereToWatch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Google Play build leaves out of browse and search ([PlayPolicy]); every other build is unchanged. */
class PlayGateTest {

    @After
    fun reset() {
        PlayPolicy.storeBuild = false
    }

    @Test
    fun `the Play build never asks for online titles or where to watch`() = runBlocking {
        PlayPolicy.storeBuild = true
        var asked = 0
        val titles = OnlineTitles { asked++; null }
        assertEquals(PosterChoices.Off, titles.titles(MetaQuery(title = "Night Train")))
        assertEquals(WhereToWatch.Off, titles.whereToWatch(PosterChoice(1, false, "Night Train", 2020, "en", "", null)))
        assertEquals(0, asked)
    }

    @Test
    fun `another build still asks the metadata for titles and where to watch`() = runBlocking {
        var asked = 0
        val titles = OnlineTitles { asked++; null }
        titles.titles(MetaQuery(title = "Night Train"))
        titles.whereToWatch(PosterChoice(1, false, "Night Train", 2020, "en", "", null))
        assertEquals(2, asked)
    }

    @Test
    fun `the ask to post missing episodes shows in every build but Play`() {
        assertTrue(showsMissingAsk(2))
        assertFalse(showsMissingAsk(0))
        PlayPolicy.storeBuild = true
        assertFalse(showsMissingAsk(2))
    }
}
