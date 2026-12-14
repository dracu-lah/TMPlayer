package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DetailAction
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.L
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.FloatingChrome
import com.tmplayer.ui.components.LocalFloatingChromeOverride
import com.tmplayer.ui.components.LocalTopChromeInsetsOverride
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Floating Back top clearance (T2.2, I8.1) and one-row headline actions in touch landscape
 * (T2.3, I8.3): Back never intersects the episode eyebrow, and every headline round button shares
 * Play's top edge while secondary corrections move to [MoreActions] at the foot.
 */
class DetailClearanceTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        Motion.reduced = false
        OnlineMetadata.current = null
    }

    private val episodeItem = MediaItem(
        chatId = 7L,
        messageId = 90L,
        fileId = 90,
        title = "Indias.Got.Latent.S02E09.1080p.mkv",
        sizeBytes = 1_100_000_000L,
        durationSec = 2_220,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 1_700_000_000,
        fileName = "Indias.Got.Latent.S02E09.1080p.mkv",
    )

    private fun nineActionRows(): List<DetailRow> = listOf(
        DetailRow(DetailAction.Play, L.commonPlay, TmIcons.Play, onSelect = {}),
        DetailRow(DetailAction.MarkWatched, L.gridMarkWatched, TmIcons.Check, onSelect = {}),
        DetailRow(DetailAction.AddWatchLater, L.detailWatchLaterAdd, TmIcons.Clock, onSelect = {}),
        DetailRow(DetailAction.Download, L.gridDownload, TmIcons.Download, onSelect = {}),
        DetailRow(DetailAction.SplitCopy, L.gridNotSameVideo, TmIcons.Remove, onSelect = {}),
        DetailRow(DetailAction.FixVideo, L.fixTitle, TmIcons.Edit, onSelect = {}),
        DetailRow(DetailAction.OpenElsewhere, L.gridOpenInOtherPlayer, TmIcons.OpenExternal, onSelect = {}),
        DetailRow(DetailAction.AddToList, L.listsAddTo, TmIcons.List, onSelect = {}),
        DetailRow(DetailAction.OpenChat, L.detailRoundChat, TmIcons.Chats, onSelect = {}),
    )

    private fun checkLandscapeClearanceAndSingleRow(
        width: Dp,
        height: Dp,
        fontScale: Float,
        direction: LayoutDirection,
        insets: WindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
    ) {
        Motion.reduced = true
        OnlineMetadata.current = null
        val rows = nineActionRows()
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale),
                LocalLayoutDirection provides direction,
                LocalFloatingChromeOverride provides true,
                LocalTopChromeInsetsOverride provides insets,
            ) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(width, height)) {
                        MediaDetailScreen(
                            item = episodeItem,
                            chatTitle = "LATENT BACKUP",
                            watched = null,
                            finished = false,
                            rows = rows,
                            onClose = {},
                            onOpenItem = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        val tag = "size=${width}x$height font=$fontScale dir=$direction"
        val backBounds = compose.onNodeWithContentDescription(L.commonBack).fetchSemanticsNode().boundsInRoot
        val eyebrowBounds = compose.onNodeWithText("S02E09").fetchSemanticsNode().boundsInRoot
        assertFalse(
            "$tag: floating Back ($backBounds) must not intersect eyebrow ($eyebrowBounds)",
            backBounds.overlaps(eyebrowBounds),
        )
        assertTrue(
            "$tag: eyebrow top (${eyebrowBounds.top}) stands below Back bottom (${backBounds.bottom})",
            eyebrowBounds.top >= backBounds.bottom - 0.5f,
        )

        val playBounds = compose.onNodeWithTag(PLAY_PILL_TAG).fetchSemanticsNode().boundsInRoot
        val headlineDescriptions = listOf(
            L.detailEpisodes,
            L.gridMarkWatched,
            L.detailWatchLaterAdd,
            L.gridDownload,
        )
        for (desc in headlineDescriptions) {
            val roundBounds = compose.onNodeWithContentDescription(desc).fetchSemanticsNode().boundsInRoot
            assertEquals(
                "$tag: headline round button '$desc' top (${roundBounds.top}) equals Play top (${playBounds.top})",
                playBounds.top,
                roundBounds.top,
                1f,
            )
        }

        // Secondary actions (Not same, Fix, Open with, List, Chat) live inside the More sheet, not beside Play.
        assertTrue(
            "$tag: Fix match is tucked into More rather than drawn beside Play",
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(L.fixTitle)).fetchSemanticsNodes().isEmpty(),
        )
        val moreBounds = compose.onNodeWithContentDescription(L.commonMore).fetchSemanticsNode().boundsInRoot
        // On a narrow window at a large font the actions row wraps, so More may sit below Play.
        assertTrue(
            "$tag: More button top (${moreBounds.top}) is on the Play row or wrapped below it (${playBounds.top})",
            moreBounds.top >= playBounds.top - 1f,
        )
    }

    @Test
    fun `TopClearance equals 66 dp`() {
        assertEquals(66.dp, FloatingChrome.TopClearance)
    }

    @Test
    fun `at 914x411 font 1 LTR Back clears eyebrow and headline round buttons align with Play`() =
        checkLandscapeClearanceAndSingleRow(914.dp, 411.dp, fontScale = 1f, direction = LayoutDirection.Ltr)

    @Test
    fun `at 914x411 font 1_3 LTR Back clears eyebrow and headline round buttons align with Play`() =
        checkLandscapeClearanceAndSingleRow(914.dp, 411.dp, fontScale = 1.3f, direction = LayoutDirection.Ltr)

    @Test
    fun `at 914x411 font 1 RTL Back clears eyebrow and headline round buttons align with Play`() =
        checkLandscapeClearanceAndSingleRow(914.dp, 411.dp, fontScale = 1f, direction = LayoutDirection.Rtl)

    @Test
    fun `at 914x411 font 1_3 RTL with display cutout Back clears eyebrow and headline round buttons align with Play`() =
        checkLandscapeClearanceAndSingleRow(
            914.dp,
            411.dp,
            fontScale = 1.3f,
            direction = LayoutDirection.Rtl,
            insets = WindowInsets(left = 28.dp, top = 24.dp, right = 28.dp, bottom = 0.dp),
        )

    @Test
    fun `at 600x411 landscape tablet with 9 actions and font 1_3 headline round buttons stay on Play row`() =
        checkLandscapeClearanceAndSingleRow(600.dp, 411.dp, fontScale = 1.3f, direction = LayoutDirection.Ltr)
}
