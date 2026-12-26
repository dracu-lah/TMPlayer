package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.CoverSize
import com.tmplayer.data.FormFactor
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.NewEpisode
import com.tmplayer.data.ShelfEntry
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.LocalLandscapeCards
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.theme.LocalCoverSize
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A television's video cards: the name, the episode code and the caption a viewer reads from the sofa. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvCardNamesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        HomeFocusMemory.forget()
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val longNames = listOf(
        "Die außergewöhnlichen Abenteuer der Donaudampfschifffahrtsgesellschaft Teil eins",
        "അവിശ്വസനീയമായ സാഹസിക യാത്രയുടെ രണ്ടാം ഭാഗം മുഴുവൻ പതിപ്പ്",
        "நம்பமுடியாத சாகசப் பயணத்தின் இரண்டாம் பாகம் முழு பதிப்பு",
        "المغامرات المذهلة للرحلة الطويلة الجزء الثاني النسخة الكاملة",
    )

    private fun item(n: Int, title: String) = MediaItem(
        chatId = -5L, messageId = n.toLong(), fileId = n, title = title, sizeBytes = 1_000_000_000, durationSec = 5_000,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "$title.mp4",
    )

    private fun tv(font: Float = 1f, content: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(true)
        Motion.reduced = true
        val root = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.setContent {
            TMPlayerTheme {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, font)) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) { content() }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun home(rows: () -> List<HomeRow>, font: Float = 1f, hint: Boolean = false) {
        tv(font) {
            HomePane(
                tileHint = if (hint) rememberTileOptionsHint() else null,
                rows = rows(),
                watch = SeriesWatch(point = { null }, finished = { false }),
                art = emptyMap(),
                chatTitle = { "A chat with a rather long name for its videos" },
                start = 48.dp, end = 48.dp, bottom = 0.dp,
                onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                carouselOn = false,
            )
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
        return out.single()
    }

    private fun texts(part: String): List<SemanticsNode> =
        rule.onAllNodes(hasText(part, substring = true), useUnmergedTree = true).fetchSemanticsNodes()

    /** [slack] is how much taller, in pixels, the long name's card may be than the short one's. */
    private fun twoCards(first: String, font: Float, slack: Int = 0) {
        tv(font) {
            Row(Modifier.padding(48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                MediaCard(item(1, first), null, {}, modifier = Modifier.width(CardSize.WideTv).testTag("long"))
                MediaCard(item(2, "Up"), null, {}, modifier = Modifier.width(CardSize.WideTv).testTag("short"))
            }
        }
        rule.onNodeWithTag("long").requestFocus()
        settle()
        val long = rule.onNodeWithTag("long").fetchSemanticsNode()
        val short = rule.onNodeWithTag("short").fetchSemanticsNode()
        assertEquals("$first at $font: two lines", 2, layoutOf(texts(first).first()).lineCount)
        assertTrue(
            "$first at $font: one height for a long and a short name, ${long.size.height} and ${short.size.height}",
            long.size.height - short.size.height in 0..slack,
        )
        val at = long.positionInRoot
        press(Key.DirectionRight)
        assertEquals(1, rule.onAllNodes(isFocused() and hasText("Up", substring = true)).fetchSemanticsNodes().size)
        assertEquals(at, rule.onNodeWithTag("long").fetchSemanticsNode().positionInRoot)
    }

    @Test fun germanName() = twoCards(longNames[0], 1f)

    @Test fun malayalamName() = twoCards(longNames[1], 1f)

    @Test fun tamilNameAtLargeText() = twoCards(longNames[2], 1.3f)

    /** Arabic at large text still stands 6 dp taller than Latin here, under one line of text. */
    @Test fun arabicNameAtLargeText() = twoCards(longNames[3], 1.3f, slack = 12)

    @Test fun malayalamNameAtLargeText() = twoCards(longNames[1], 1.3f)

    @Test
    fun `a landscape card at Compact size says more than its year`() {
        tv {
            CompositionLocalProvider(LocalLandscapeCards provides true, LocalCoverSize provides CoverSize.Compact) {
                MediaCard(item(1, "Harbour Notes 2021 1080p"), null, {}, poster = true, modifier = Modifier.width(150.dp))
            }
        }
        assertTrue("year and size", texts("2021").any { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                .plus(node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
                .any { "2021" in it && "GB" in it }
        })
    }

    @Test
    fun `a new episode's code is never the part cut off`() {
        val show = "The Extraordinarily Long Chronicles of a Harbour Town and Everyone Living There"
        home({ listOf(HomeRow.NewEpisodes(listOf(NewEpisode(item(1, "Harbour S01E02"), show, "S01E02")))) })
        val node = texts("S01E02").first { it.config.getOrNull(SemanticsProperties.Text) != null }
        val layout = layoutOf(node)
        val at = layout.layoutInput.text.text.indexOf("S01E02")
        val line = layout.getLineForOffset(at)
        // The visible end stops where an ellipsis starts.
        val shownTo = layout.getLineEnd(line, visibleEnd = true)
        assertTrue("code ends at ${at + 6}, line shows to $shownTo", at + 6 <= shownTo)
    }

    private fun video(chat: Long, n: Int, title: String) = ShelfEntry.File(item(n, title).copy(chatId = chat))

    @Test
    fun `no row moves when its names arrive`() {
        val loaded = mutableStateOf(false)
        val films = listOf(video(-5L, 1, "Harbour Notes 2021"), video(-5L, 2, "Night Ferry 2019"))
        home({
            listOf(
                HomeRow.Chat(-5L, "First chat", if (loaded.value) films else emptyList(), loaded = loaded.value),
                HomeRow.Chat(-6L, "Second chat", listOf(video(-6L, 11, "Delta 2020")), loaded = true),
            )
        })
        val before = texts("Second chat").first().positionInRoot.y
        rule.runOnIdle { loaded.value = true }
        settle()
        assertEquals(before, texts("Second chat").first().positionInRoot.y, 1f)
    }

    @Test
    fun `Home says how a remote reaches a card's options`() {
        home({ listOf(HomeRow.Chat(-5L, "Chat", listOf(video(-5L, 1, "Up")), loaded = true)) }, hint = true)
        rule.waitUntil(5_000) { texts(com.tmplayer.i18n.L.browseHoldOrMenuHint).isNotEmpty() }
    }

    @Test
    fun `Home says the whole name of the card the remote stands on, clear of the card`() {
        val name = longNames[0]
        home({ listOf(HomeRow.Chat(-5L, "Chat", listOf(video(-5L, 1, "Up"), video(-5L, 2, name)), loaded = true)) })
        press(Key.DirectionRight)
        val card = rule.onAllNodes(isFocused()).fetchSemanticsNodes().single()
        // The strip is the one place the name stands whole, on a single line.
        val strip = texts(name).single { layoutOf(it).lineCount == 1 }
        assertTrue("strip under the card", strip.boundsInRoot.top >= card.boundsInRoot.bottom)
        press(Key.DirectionLeft)
        assertTrue(texts(name).none { layoutOf(it).lineCount == 1 })
    }
}
