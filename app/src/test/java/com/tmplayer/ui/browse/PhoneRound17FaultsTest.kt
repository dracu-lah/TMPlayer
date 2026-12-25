package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Account
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.LIBRARY_TILE_LABEL
import com.tmplayer.ui.components.LIBRARY_TILE_NOTE
import com.tmplayer.ui.components.LIBRARY_TILE_TAG
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ON_ITS_SIDE = "w891dp-h411dp-land-night-xhdpi"

/** What the phone round of build 17 found: the account card, the rail by Search, the chip and History's line. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = ON_ITS_SIDE)
class PhoneRound17FaultsTest {

    @get:Rule(order = 0)
    val drain = DrainMainLooperRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun layoutOf(tag: String): TextLayoutResult {
        val found = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        return found.single()
    }

    private fun broken(layout: TextLayoutResult): Boolean {
        val text = layout.layoutInput.text.text
        return (0 until layout.lineCount - 1).any { line ->
            val end = layout.getLineEnd(line)
            text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
        }
    }

    @Test
    fun `the account card is as wide as its words, in German at a large font`() {
        FormFactor.override(false)
        Motion.reduced = true
        val german = Translator.load("de")
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1.3f)) {
                TMPlayerTheme {
                    CompositionLocalProvider(LocalStrings provides german) {
                        Box(Modifier.fillMaxSize()) {
                            AccountPopoverCard {
                                AccountMenuContent(
                                    account = Account(name = "asha.ramanathan", username = "asha", miniThumbnail = null, photoFileId = 0),
                                    profile = null,
                                    name = "asha.ramanathan",
                                    first = androidx.compose.ui.focus.FocusRequester(),
                                    onRefresh = {},
                                    favoriteCount = 3, watchingCount = 3, watchedCount = 1,
                                    onFavourites = {}, onHistory = {}, onWatchLater = {}, onSettings = {}, onUpdate = {}, onAbout = {},
                                    onSwitchProfile = null, onSwitchOrAdd = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        for (tile in listOf("favourites", "history", "watch-later")) {
            val label = layoutOf("$LIBRARY_TILE_TAG-$tile-$LIBRARY_TILE_LABEL")
            assertFalse("$tile breaks inside a word", broken(label))
        }
        for (note in 0..1) {
            assertFalse("count cut", layoutOf("$LIBRARY_TILE_TAG-history-$LIBRARY_TILE_NOTE$note").isLineEllipsized(0))
        }
    }

    @Test
    fun `a rail stays beside the search page and closes it on the way out`() {
        FormFactor.override(false)
        Motion.reduced = true
        val went = ArrayList<String>()
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, watchingCount = 0, watchedCount = 0, updateVersion = null,
            onHome = { went += "home" }, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
            onSwitchOrAdd = {}, onSignOut = {},
        )
        rule.setContent {
            TMPlayerTheme {
                TouchNavHost(nav, TouchChrome(), "page") {
                    CompositionLocalProvider(LocalTouchPageKey provides "page") {
                        TouchPage(TouchPageSpec(current = TouchDestination.Home, hidden = true, closeSearch = { went += "closed" }))
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasText("Home") or hasContentDescription("Home")).performClick()
        assertEquals(listOf("closed", "home"), went)
    }

    @Test
    fun `the chosen chip is scrolled whole again when chips arrive before it`() {
        FormFactor.override(false)
        Motion.reduced = true
        var folders by mutableStateOf(0)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.width(360.dp)) {
                    ChipRow(
                        chips = (1..folders).map { ChipSpec("f$it", "Folder $it", TmIcons.Folder, selected = false) {} } +
                            ChipSpec("chosen", "Chosen", TmIcons.Folder, selected = true) {},
                        insets = TouchInsets,
                        onFocus = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        folders = 6
        rule.waitForIdle()
        val chip = rule.onNodeWithText("Chosen").fetchSemanticsNode()
        val right = chip.positionInRoot.x + chip.size.width
        val edge = 360 * rule.activity.resources.displayMetrics.density
        assertTrue("chip ends at $right of $edge", chip.positionInRoot.x >= 0 && right <= edge)
    }

    @Test
    fun `a long chat name gives way to the time left`() {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.width(220.dp)) { VideoRowFacts("A chat with a very long name indeed", "21:49  ·  1h 41m left", Color.White) }
            }
        }
        rule.waitForIdle()
        val found = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText("1h 41m left", substring = true), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(found) }
        assertFalse("the time left is cut", found.single().isLineEllipsized(0))
    }
}
