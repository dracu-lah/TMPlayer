package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.online.HeroLogoState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Nothing on the hero moves as the match, the extras, the rating and the logo arrive one by one (TH-1). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroNoJumpTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        com.tmplayer.i18n.Translator.use(com.tmplayer.i18n.Languages.ENGLISH)
    }

    private fun pick(): FeaturedPick = HomeFeatured.pick(
        SeriesShelf.arrange(
            listOf(
                MediaItem(
                    chatId = 7, messageId = 1, fileId = 1, title = "Quiet.North.2019.1080p.mkv", sizeBytes = 900_000_000, durationSec = 7_200,
                    mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1000, fileName = "Quiet.North.2019.1080p.mkv",
                ),
            ),
        ),
    ).first()

    private val info = MetaInfo(
        provider = MetaProvider.Tmdb, id = "1", kind = MetaKind.Film, title = "Quiet North", year = 2019,
        overview = "Two night clerks at a harbour office notice that the same ferry has been signed in every evening for eleven years, and nobody has seen it leave.",
    )
    private val extras = MetaExtras(genres = listOf("Drama", "Mystery"), runtimeMin = 124, scores = listOf(MetaScore(ScoreSource.Tmdb, 8.0)), scoresAsked = true)

    private fun tops(vararg texts: String): Map<String, Float> = texts.mapNotNull { text ->
        rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().firstOrNull()?.let { text to it.boundsInRoot.top }
    }.toMap()

    private fun check(before: Map<String, Float>, after: Map<String, Float>) {
        for ((text, top) in before) assertEquals("\"$text\" moved", top, after.getValue(text), 0.5f)
    }

    @Test
    fun `the match, then the extras and rating, move no text`() {
        FormFactor.override(true)
        Motion.reduced = true
        var meta by mutableStateOf<MetaInfo?>(null)
        var more by mutableStateOf<MetaExtras?>(null)
        var settled by mutableStateOf(false)
        val one = pick()
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxWidth().height(TV_BAR_HEIGHT + tvFeaturedHeight(540.dp))) {
                    TvHeroWords(
                        one, meta, "Quiet North", null, null, 48.dp, TV_BAR_HEIGHT + 3.dp, visit = 0, first = true,
                        extras = more, settled = settled,
                    )
                }
            }
        }
        rule.waitForIdle()
        val names = arrayOf("Quiet North", "2019", "2h", "Drama", "8.0", "Two night")
        val first = tops(*names)
        meta = info
        settled = true
        rule.waitForIdle()
        val matched = tops(*names)
        check(first, matched)
        more = extras
        rule.waitForIdle()
        check(matched, tops(*names))
    }

    @Test
    fun `a Hindi overview arriving moves no text`() {
        FormFactor.override(true)
        Motion.reduced = true
        com.tmplayer.i18n.Translator.use("hi")
        var meta by mutableStateOf<MetaInfo?>(null)
        var settled by mutableStateOf(false)
        val one = pick()
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxWidth().height(TV_BAR_HEIGHT + tvFeaturedHeight(540.dp))) {
                    TvHeroWords(one, meta, "Quiet North", null, null, 48.dp, TV_BAR_HEIGHT + 3.dp, visit = 0, first = true, settled = settled)
                }
            }
        }
        rule.waitForIdle()
        val first = tops("Quiet North")
        meta = info.copy(overview = "बंदरगाह के दफ़्तर के दो रात के क्लर्क देखते हैं कि वही नाव ग्यारह साल से हर शाम दर्ज होती आई है, पर किसी ने उसे जाते नहीं देखा।")
        settled = true
        rule.waitForIdle()
        check(first, tops("Quiet North"))
    }

    @Test
    fun `a logo arriving over its held block leaves the facts and description where they were`() {
        FormFactor.override(true)
        Motion.reduced = true
        var logo by mutableStateOf<HeroLogoState>(HeroLogoState.Held)
        rule.setContent {
            TMPlayerTheme {
                HeroBoard("Quiet North", logo, facts(), info.overview.orEmpty(), TV_BAR_HEIGHT + tvFeaturedHeight(540.dp), reservedLines = 2)
            }
        }
        rule.waitForIdle()
        val held = tops("2019", "Two night", "Play")
        rule.onNode(hasTestTag(HERO_HELD_TAG)).assertExists()
        logo = flatLogo(3.5f)
        rule.waitForIdle()
        check(held, tops("2019", "Two night", "Play"))
        rule.onNode(hasTestTag(HERO_LOGO_TAG)).assertExists()
    }
}
