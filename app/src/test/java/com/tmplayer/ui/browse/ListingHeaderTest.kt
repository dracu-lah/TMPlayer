package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import com.tmplayer.data.CourseProgress
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PHONE = "w411dp-h891dp-port-night-xhdpi"
private const val TABLET = "w1280dp-h800dp-land-night-xhdpi"
private const val TV = "w960dp-h540dp-land-television-night-xhdpi"
private const val COUNT = "39+ videos so far, at least 73h 52m"
private const val COURSE = "Harbour Maths"

/** The lines above a chat's listing stand one under the other (issue 70). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class ListingHeaderTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private val lesson = MediaItem(
        chatId = 1, messageId = 19, fileId = 19, title = "Class 19", sizeBytes = 1, durationSec = 600,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "Class 19.mp4",
    )
    private val course = CourseProgress(COURSE, 0, 37, lesson, "Class 19", false)

    private fun show(fontScale: Float = 1f, tv: Boolean = false, lines: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(tv)
        if (tv) {
            val root = rule.activity.window.decorView.parent
            for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                    root, method,
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                )
            }
        }
        rule.setContent {
            TMPlayerTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize()) { listingHeader(lines) }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun countAboveCourse(fontScale: Float = 1f) {
        show(fontScale) {
            com.tmplayer.ui.browse.ChatTotalsLine(COUNT)
            com.tmplayer.ui.browse.CourseHeader(course, COURSE, {})
        }
        val count = rule.onNodeWithText(COUNT).getUnclippedBoundsInRoot()
        val title = rule.onNodeWithText(COURSE).getUnclippedBoundsInRoot()
        assertTrue("$count over $title", count.bottom <= title.top)
    }

    @Test
    fun phone() = countAboveCourse()

    @Test
    @Config(qualifiers = TABLET)
    fun tablet() = countAboveCourse()

    @Test
    fun largeFont() = countAboveCourse(fontScale = 2f)

    @Test
    @Config(qualifiers = TV)
    fun aNoteAndTheCourseOnTvStandApartAndDownGoesToPlay() {
        show(tv = true) {
            FilterNote(hidden = 3, unknown = 0, paused = false, onShowThem = {}, onFilterAgain = {}, onClear = {})
            com.tmplayer.ui.browse.CourseHeader(course, COURSE, {})
        }
        val clear = hasText("Clear filter") and hasClickAction()
        val play = hasText("Class 19", substring = true) and hasClickAction()
        val note = rule.onNode(clear).getUnclippedBoundsInRoot()
        val title = rule.onNodeWithText(COURSE).getUnclippedBoundsInRoot()
        assertTrue("$note over $title", note.bottom <= title.top)
        rule.onNode(clear).requestFocus()
        rule.waitForIdle()
        rule.onNode(clear).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNode(play).assertIsFocused()
    }
}
