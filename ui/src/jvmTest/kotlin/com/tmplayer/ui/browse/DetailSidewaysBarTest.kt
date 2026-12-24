package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.COLLAPSING_TOP_BAR_TITLE_TAG
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.components.LocalTopChromeInsetsOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A phone held sideways, scrolled: the bar's title and the round Back stand on one line. */
class DetailSidewaysBarTest {

    @get:Rule
    val compose = createComposeRule()

    private fun longCaption(): String =
        List(45) { "Line $it with detailed production notes so the page scrolls well past its hero art." }.joinToString("\n")

    private fun sampleVideo(title: String): MediaItem =
        MediaItem(
            chatId = 11L,
            messageId = 201L,
            fileId = 0,
            title = title,
            sizeBytes = 920L * 1024 * 1024,
            durationSec = 5_400,
            mimeType = "video/x-matroska",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 1_710_000_000,
            fileName = "$title.mkv",
            width = 1920,
            height = 1080,
            caption = longCaption(),
        )

    private val detailRows = listOf(
        DetailRow(DetailAction.Play, "Play", TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.MarkWatched, "Mark as watched", TmIcons.Check, onSelect = {}),
        DetailRow(DetailAction.AddWatchLater, "Add to Watch later", TmIcons.Clock, onSelect = {}),
        DetailRow(DetailAction.Download, "Download", TmIcons.Download, onSelect = {}),
    )

    private fun scrollVerticallyByPx(dy: Float) {
        val verticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val node = compose.onNode(verticalScroller).fetchSemanticsNode()
        val action = checkNotNull(node.config[SemanticsActions.ScrollBy].action)
        compose.runOnIdle { action(0f, dy) }
    }

    @Test
    fun sidewaysTheTitleStandsLevelWithBack() {
        compose.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(
                    LocalFloatingChromeOverride provides true,
                    LocalTopChromeInsetsOverride provides WindowInsets(top = 28),
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, 1f),
                ) {
                    Box(Modifier.size(873.dp, 280.dp).testTag("page")) {
                        MediaDetailScreen(
                            item = sampleVideo("Harbour Notes"),
                            chatTitle = "Film Club",
                            watched = null,
                            finished = false,
                            rows = detailRows,
                            onClose = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        // In steps to the page's end: the first scroll can land before the page has its length.
        repeat(20) {
            scrollVerticallyByPx(40f)
            compose.waitForIdle()
        }
        val range = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        println("scrolled ${range.value()} of ${range.maxValue()}")
        java.io.File("build/review").mkdirs()
        java.io.File("build/review/detail-sideways-bar.png").writeBytes(
            org.jetbrains.skia.Image.makeFromBitmap(compose.onNodeWithTag("page").captureToImage().asSkiaBitmap())
                .encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes,
        )
        val back = compose.onNodeWithContentDescription(L.commonBack).fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithTag(COLLAPSING_TOP_BAR_TITLE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("title $title level with Back $back", abs(title.center.y - back.center.y) <= 1f)
    }
}
