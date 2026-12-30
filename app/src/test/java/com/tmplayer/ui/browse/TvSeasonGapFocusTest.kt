package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.online.KnownMedia
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.i18n.L
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaSeason
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** On a television the greyed row of an episode the chat lacks is passed by: Down goes to the next one. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSeasonGapFocusTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val telegram = WholeSeries.search

    @After
    fun tearDown() {
        WholeSeries.search = telegram
        KnownMedia.clear()
        FormFactor.override(false)
    }

    private fun video(id: Long, name: String) = MediaItem(
        chatId = 61L, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 800_000_000, durationSec = 3000,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = name,
    )

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h1600dp-port-television-xhdpi")
    fun `Down passes the missing episode`() {
        FormFactor.override(true)
        KnownMedia.clear()
        val episodes = listOf(video(1, "Harbour.Lights.S02E01.mkv"), video(3, "Harbour.Lights.S02E03.mkv"))
        KnownMedia.note(episodes)
        WholeSeries.search = { _, _, _, _ -> MediaPage(episodes, MediaCursors(), endReached = true) }
        val extras = MetaExtras(seasonList = listOf(MetaSeason(2, 3, "2021-01-01")))
        rule.setContent { TMPlayerTheme { SeasonsSection(episodes[0], meta = null, extras = extras, onOpenItem = {}) } }
        rule.waitUntil(10_000) { rule.onAllNodes(hasStateDescription(L.detailNotInChat)).fetchSemanticsNodes().isNotEmpty() }

        // A window the remote works in, as on a television.
        val viewRoot = rule.activity.window.decorView.parent
        for (call in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, call.first,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, call.second),
            )
        }
        rule.waitForIdle()

        rule.onNodeWithText("S02E01", substring = true).performSemanticsAction(SemanticsActions.RequestFocus)
        rule.onNodeWithText("S02E01", substring = true).assertIsFocused()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNodeWithText("S02E03", substring = true).assertIsFocused()
    }
}
