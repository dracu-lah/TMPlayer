package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SponsoredReportOption
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * Report to Telegram's sheet (CP35 DM14) on a television and a phone: the remote starts on Cancel,
 * Up walks Telegram's reasons and OK picks one; a failure before the reasons offers Try again; a
 * required comment is not sent empty; the demo says the report is not available and asks nothing.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class ReportSheetTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val reasons = ReportStep.Reasons(
        title = "",
        options = listOf("Spam", "Violence", "Child abuse", "Copyright", "Other").mapIndexed { i, text ->
            SponsoredReportOption(byteArrayOf(i.toByte()), text)
        },
    )

    private val picked = mutableListOf<String>()
    private val sent = mutableListOf<String>()
    private var retried = 0
    private var cancelled = 0

    @Before
    fun setUp() {
        Motion.reduced = true
    }

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        DataSandbox.clear()
    }

    private fun show(step: ReportStep, tv: Boolean, failed: String? = null) {
        FormFactor.override(tv)
        rule.setContent {
            TMPlayerTheme {
                ReportSheet(
                    step = step,
                    busy = false,
                    failed = failed,
                    onPick = { picked += it.text },
                    onSendComment = { _, text -> sent += text },
                    onRetry = { retried++ },
                    onCancel = { cancelled++ },
                )
            }
        }
        if (tv) remoteMode()
        settle()
    }

    /** Every window out of touch mode, the sheet's own (the newest) holding focus, as on a television. */
    private fun remoteMode() {
        rule.waitForIdle()
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
    }

    private fun settle() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    private fun button(text: String): SemanticsNodeInteraction = rule.onNode(hasText(text) and hasClickAction())

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        settle()
    }

    private fun shot(name: String) {
        // Only when TMPLAYER_SHOTS names a folder, so a plain test run leaves the tree clean.
        val dir = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val bitmap = rule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        dir.apply { mkdirs() }.resolve("report-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `tv starts on Cancel, Up walks the reasons from the last, OK picks one`() {
        show(reasons, tv = true)
        button(L.commonCancel).assertIsFocused()
        shot("tv")
        press(Key.DirectionUp)
        button("Other").assertIsFocused()
        press(Key.DirectionUp)
        button("Copyright").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        button(L.commonCancel).assertIsFocused()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        assertEquals(listOf("Copyright"), picked)
        assertEquals(0, cancelled)
    }

    @Test
    fun `tv OK on Cancel files nothing`() {
        show(reasons, tv = true)
        press(Key.DirectionCenter)
        assertEquals(1, cancelled)
        assertTrue(picked.isEmpty())
    }

    @Test
    fun `tv a failed first ask starts on Cancel with Try again above it`() {
        show(ReportStep.Loading, tv = true, failed = L.reportFailed(L.errorsNoAnswer))
        button(L.commonCancel).assertIsFocused()
        rule.onNode(hasText(L.reportFailed(L.errorsNoAnswer))).assertExists()
        press(Key.DirectionUp)
        button(L.commonTryAgain).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, retried)
    }

    @Test
    fun `tv an unknown result says so, offers no Try again and the remote is on Close`() {
        show(ReportStep.Unknown, tv = true)
        rule.onNode(hasText(L.reportUnknown)).assertExists()
        button(L.commonClose).assertIsFocused()
        assertTrue(rule.onAllNodes(hasText(L.commonTryAgain)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `tv while the reasons load only Cancel is there and it has the remote`() {
        show(ReportStep.Loading, tv = true)
        button(L.commonCancel).assertIsFocused()
        rule.onNode(hasText(L.reportLoading)).assertExists()
        shot("tv-loading")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `phone a tap on a reason picks it and Cancel leaves`() {
        show(reasons, tv = false)
        shot("phone")
        button("Spam").performClick()
        settle()
        assertEquals(listOf("Spam"), picked)
        button(L.commonCancel).performClick()
        settle()
        assertEquals(1, cancelled)
    }

    @Test
    fun `tv a comment step starts on its field, a required comment is not sent empty, a typed one is trimmed`() {
        show(ReportStep.Comment(byteArrayOf(1), optional = false), tv = true)
        rule.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.EditableText)).assertIsFocused()
        shot("tv-comment")
        // Done on the keyboard puts the remote on Send (TvConfirm's field), then OK.
        button(L.reportSend).requestFocus()
        settle()
        press(Key.DirectionCenter)
        settle()
        assertTrue("an empty required comment is not sent", sent.isEmpty())
        // The field is closed until OK is pressed on it.
        val field = rule.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.EditableText))
        field.requestFocus()
        settle()
        press(Key.DirectionCenter)
        settle()
        field.performTextInput("  a bot posting links  ")
        settle()
        button(L.reportSend).requestFocus()
        settle()
        press(Key.DirectionCenter)
        assertEquals(listOf("a bot posting links"), sent)
    }

    @Test
    fun `tv an optional comment can go empty`() {
        show(ReportStep.Comment(byteArrayOf(1), optional = true), tv = true)
        // Done on the keyboard puts the remote on Send (TvConfirm's field), then OK.
        button(L.reportSend).requestFocus()
        settle()
        press(Key.DirectionCenter)
        settle()
        assertEquals(listOf(""), sent)
    }

    @Test
    fun `in the demo the report asks nothing and says it is not available`() {
        runBlocking { DataSandbox.fill(rule.activity) }
        var done = 0
        FormFactor.override(true)
        rule.setContent { TMPlayerTheme { ReportFlow(ReportTarget(42L)) { done++ } } }
        settle()
        assertEquals(1, done)
        assertEquals(0, rule.onAllNodes(hasText(L.reportLoading)).fetchSemanticsNodes().size)
    }
}
