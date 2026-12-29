package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.material3.Surface
import org.junit.Assert.assertTrue
import com.tmplayer.i18n.L
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.foundation.layout.Column
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of the selection bar with its dots, narrow, at a large font and right to left: build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h640dp-night-xhdpi")
class SelectionBarShotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private fun shot(name: String, fontScale: Float, direction: LayoutDirection, count: Int = 3_000, more: Boolean = false) {
        FormFactor.override(false)
        rule.setContent {
            val density = LocalDensity.current
            TMPlayerTheme {
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalLayoutDirection provides direction) {
                    Surface(color = Tone.background, contentColor = Tone.text) { Column(Modifier.fillMaxWidth()) {
                        SelectionBar(count = count, onDownload = {}, onSelectAll = {}, onCancel = {}, edge = 0.dp, onMark = {}, shown = 3_000, onMore = if (more) ({}) else null, onClose = {})
                        HistorySelectionBar(
                            count = count, all = false, insets = BrowseInsets(16.dp, 16.dp, 0.dp, 0.dp), removeLabel = L.browseRemoveCount(count),
                            onSelectAll = {}, onSelectNone = {}, onRemove = {}, onDone = {}, onMore = if (more) ({}) else null,
                        )
                    } }
                }
            }
        }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val out = File("build/shots/selection-$name.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        checkButtons(view.resources.displayMetrics.density, view.width)
        checkCount(L.gridSelectedCount(count))
        checkCount(L.browseSelectedCount(count))
    }

    /** The count is on the screen in full: no ellipsis, nothing clipped. */
    private fun checkCount(words: String) {
        val nodes = rule.onAllNodes(hasText(words) or androidx.compose.ui.test.hasContentDescription(words)).fetchSemanticsNodes()
        assertTrue("$words is not drawn", nodes.isNotEmpty())
        for (node in nodes) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            assertTrue("$words is cut", layouts.none { it.isCut() })
            assertTrue("$words is clipped", node.size.width <= node.boundsInRoot.width + 1f)
        }
    }

    /** Not `hasVisualOverflow`: the semantics layout reports it for a whole one-line text too. */
    private fun TextLayoutResult.isCut(): Boolean = didOverflowHeight || multiParagraph.didExceedMaxLines ||
        (0 until lineCount).any { isLineEllipsized(it) || getLineRight(it) - getLineLeft(it) > size.width + 1f }

    /** Every button has a spoken name, is 48 dp to touch, stays on the screen and lies on no other. */
    private fun checkButtons(density: Float, width: Int) {
        val nodes = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        val boxes = nodes.map { node ->
            val spoken = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            assertTrue("a button with no name at ${node.boundsInRoot}", spoken.any { it.isNotBlank() })
            val box = node.touchBoundsInRoot
            assertTrue("$spoken is ${box.width / density} by ${box.height / density} dp", box.width >= 47.5f * density && box.height >= 47.5f * density)
            val drawn = node.boundsInRoot
            assertTrue("$spoken is cut: $drawn in $width", drawn.left >= 0f && drawn.right <= width && node.size.width <= drawn.width + 1f)
            spoken to drawn
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            assertTrue("${boxes[i].first} overlaps ${boxes[j].first}", !boxes[i].second.deflate(1f).overlaps(boxes[j].second.deflate(1f)))
        }
    }

    @Test
    fun narrow() = shot("320", 1f, LayoutDirection.Ltr)

    @Test
    fun narrowOne() = shot("320-one", 1f, LayoutDirection.Ltr, count = 1, more = true)

    @Test
    fun largeFont() = shot("320-font2", 2f, LayoutDirection.Ltr)

    @Test
    fun largeFontOne() = shot("320-font2-one", 2f, LayoutDirection.Ltr, count = 1, more = true)

    @Test
    fun rightToLeft() = shot("320-rtl", 1f, LayoutDirection.Rtl, count = 1, more = true)

    @Test
    @Config(qualifiers = "w393dp-h851dp-night-xhdpi")
    fun wider() = shot("393", 1f, LayoutDirection.Ltr, count = 1, more = true)

    @Test
    @Config(qualifiers = "w393dp-h851dp-night-xhdpi")
    fun widerLargeFont() = shot("393-font2", 2f, LayoutDirection.Ltr, count = 1, more = true)

    @Test
    @Config(qualifiers = "w393dp-h851dp-night-xhdpi")
    fun widerRightToLeft() = shot("393-rtl", 1f, LayoutDirection.Rtl)
}
