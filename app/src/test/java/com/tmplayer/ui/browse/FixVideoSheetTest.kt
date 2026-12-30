package com.tmplayer.ui.browse

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MatchChoice
import com.tmplayer.data.MediaItem
import com.tmplayer.data.PosterPick
import com.tmplayer.data.VideoCorrection
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.Duration

/**
 * "Fix this video" (2026-12-05) on the television by remote alone, and a picture of it per form
 * factor. The remote starts on the marked match line, never in the name field (that would raise
 * the keyboard); Down walks the match lines to Save; Up reaches "Use the file name"; "Choose the
 * right title" opens the list over the sheet and Back closes that list first, leaving the sheet
 * with the remote on the line that opened it. The field itself is not walked into here: its
 * blinking cursor keeps Robolectric's clock from going idle (the desktop's test types into it).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class FixVideoSheetTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private var item = MediaItem(
        chatId = -100L, messageId = 42, fileId = 42, title = "Night.Train.2019.1080p.WEB-DL.mkv", sizeBytes = 1_000_000,
        durationSec = 5_400, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1,
        fileName = "Night.Train.2019.1080p.WEB-DL.mkv", caption = "",
    )

    private lateinit var state: FixVideoState
    private var saves = 0
    private var dismissed = 0

    private fun show(stored: VideoCorrection?, tv: Boolean, canReport: Boolean = false) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                state = rememberFixVideoState(item, stored, null, canReport)
                FixVideoSheet(state, onSave = { saves++ }, onDismiss = { dismissed++ })
            }
        }
        waitFor("Fix this video")
        if (tv) windowTakesKeys()
    }

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(30) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    /** The newest window (the sheet's, or the list's over it) takes the remote, as on a television. */
    private fun windowTakesKeys() {
        leaveTouchMode(rule.activity.window.decorView.parent)
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { leaveTouchMode(it) }
        idle()
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun waitFor(text: String) {
        repeat(100) {
            idle()
            if (rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()) return
        }
        error("never showed: $text")
    }

    private fun line(text: String): SemanticsMatcher = hasText(text) and hasClickAction()

    private fun waitFocused(matcher: SemanticsMatcher) {
        repeat(100) {
            idle()
            if (runCatching { rule.onNode(matcher).assertIsFocused() }.isSuccess) return
        }
        val focused = runCatching { rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() } }.getOrDefault("nothing")
        throw AssertionError("not focused; focus is on: $focused")
    }

    @Test
    fun `the remote starts on Automatic and Down walks the match lines to Save`() {
        show(null, tv = true)
        waitFocused(line("Automatic"))
        press(Key.DirectionDown)
        rule.onNode(line("Choose the right title")).assertIsFocused()
        press(Key.DirectionDown)
        rule.onNode(line("No match")).assertIsFocused()
        press(Key.DirectionDown)
        rule.onNode(line("Save")).assertIsFocused()
        // OK on Save saves once and nothing changed by itself.
        press(Key.DirectionCenter)
        assertEquals(1, saves)
        assertFalse(state.fix.changed)
    }

    @Test
    fun `a stored no match is where the remote starts, so it is plain what a save keeps`() {
        show(VideoCorrection(wrongMatch = true), tv = true)
        waitFocused(line("No match"))
    }

    @Test
    fun `a stored pick is where the remote starts`() {
        show(VideoCorrection(pick = PosterPick(5)), tv = true)
        waitFocused(line("Choose the right title"))
    }

    @Test
    fun `Up from the match lines reaches Use the file name, and OK on No match marks it`() {
        show(VideoCorrection(title = "Mine"), tv = true)
        waitFocused(line("Automatic"))
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(MatchChoice.None, state.fix.match)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        rule.onNode(line("Use the file name")).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("Night Train", state.fix.name)
        assertEquals(null, state.fix.titleFor("Mine"))
    }

    @Test
    fun `Use the caption shows for a caption that differs, the remote reaches it, and OK fills the name`() {
        item = item.copy(caption = "Dusk Road (2021)\nsecond line")
        show(null, tv = true)
        waitFocused(line("Automatic"))
        press(Key.DirectionUp)
        rule.onNode(line("Use the caption")).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("Dusk Road (2021)", state.fix.name)
        assertEquals("Dusk Road (2021)", state.fix.titleFor(null))
        // The name now is the caption: the line goes.
        rule.waitUntil(3_000) { rule.onAllNodesWithTag(FIX_CAPTION_TAG).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `no caption line without a caption`() {
        show(null, tv = true)
        assertTrue(rule.onAllNodesWithTag(FIX_CAPTION_TAG).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the report line is off, and Down passes it on the way to Save once a title can be sent`() {
        show(VideoCorrection(title = "Night Train (2020)"), tv = true, canReport = true)
        waitFocused(line("Automatic"))
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNode(hasText("Tell the developer the right title") and hasClickAction()).assertIsFocused()
        assertFalse(state.fix.report)
        press(Key.DirectionCenter)
        assertTrue(state.fix.report)
        assertEquals("Night Train (2020)", state.fix.reportTitle())
        press(Key.DirectionDown)
        rule.onNode(line("Save")).assertIsFocused()
    }

    @Test
    fun `Choose the right title opens the list over the sheet, and Back closes the list first`() {
        show(null, tv = true)
        waitFocused(line("Automatic"))
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertTrue(state.picking)
        windowTakesKeys()
        // Back goes to the newest window, the list's, as the system sends it on a television.
        rule.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog()?.onBackPressed() }
        idle()
        assertFalse(state.picking)
        // The remote is back on the line that opened the list.
        waitFocused(line("Choose the right title"))
        // The sheet is still up and nothing was saved or closed.
        assertEquals(0, dismissed)
        assertEquals(0, saves)
        rule.onNode(line("Choose the right title")).assertIsDisplayed()
        assertEquals(MatchChoice.Automatic, state.fix.match)
    }

    @Test
    fun `the television has no picker row for your own picture, and the remote walk is the same`() {
        show(null, tv = true)
        waitFocused(line("Automatic"))
        assertTrue(rule.onAllNodesWithTag(FIX_OWN_TAG).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasText("Choose your own picture")).fetchSemanticsNodes().isEmpty())
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        rule.onNode(line("Save")).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi")
    fun `a phone offers Choose, and Remove with the preview once a picture is chosen`() {
        show(null, tv = false)
        rule.onNodeWithTag(FIX_OWN_TAG).assertExists()
        assertTrue(rule.onAllNodesWithTag(FIX_OWN_REMOVE_TAG).fetchSemanticsNodes().isEmpty())
        rule.runOnUiThread { state.chooseOwn(OwnPosterPrep.Refused(OwnPosterFault.Animated)) }
        idle()
        rule.onNode(hasText("Animated pictures cannot be used", substring = true)).assertExists()
        assertFalse(state.fix.changed)
        rule.runOnUiThread { state.chooseOwn(OwnPosterPrep.Ready(byteArrayOf(1), null)) }
        idle()
        rule.onNodeWithTag(FIX_OWN_REMOVE_TAG).assertExists()
        rule.onNodeWithTag(FIX_OWN_PREVIEW_TAG).assertExists()
        rule.onNode(hasText("Chosen. Shown after Save.", substring = true)).assertExists()
        assertTrue(state.fix.changed)
        rule.runOnUiThread { state.removeOwn() }
        idle()
        assertTrue(rule.onAllNodesWithTag(FIX_OWN_REMOVE_TAG).fetchSemanticsNodes().isEmpty())
        assertFalse(state.fix.changed)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-port-notnight-xxhdpi")
    fun `picture on a phone 360 with a picture of your own`() = shot("fix-video-own-phone360.png", tv = false, own = true)

    @Test
    @Config(qualifiers = "w393dp-h852dp-port-notnight-xxhdpi")
    fun `picture on a phone 393 with a picture of your own`() = shot("fix-video-own-phone393.png", tv = false, own = true)

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-notnight-xhdpi")
    fun `picture on a tablet with a picture of your own`() = shot("fix-video-own-tablet.png", tv = false, own = true)

    @Test
    @Config(qualifiers = "w393dp-h852dp-port-notnight-xxhdpi")
    fun `picture on a phone at font scale 1_3 with a picture of your own`() = shot("fix-video-own-phone-1_3.png", tv = false, own = true, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "w393dp-h852dp-port-notnight-xxhdpi")
    fun `picture on a phone laid out right to left with a picture of your own`() = shot("fix-video-own-phone-rtl.png", tv = false, own = true, rtl = true)

    @Test
    fun `picture on a television`() = shot("fix-video-tv.png", tv = true)

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi")
    fun `picture on a phone`() = shot("fix-video-phone.png", tv = false)

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-notnight-xhdpi")
    fun `picture on a tablet`() = shot("fix-video-tablet.png", tv = false)

    private fun shot(name: String, tv: Boolean, own: Boolean = false, fontScale: Float = 1f, rtl: Boolean = false) {
        org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        // Drawn in place through the page host (as the player's More draws a picker): a dialog's
        // window is not in the picture Robolectric takes.
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalLayoutDirection provides (if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr),
                    com.tmplayer.ui.components.LocalChoicePageHost provides { page ->
                        Column(Modifier.fillMaxSize().background(com.tmplayer.ui.theme.Tone.surface).padding(24.dp)) {
                            androidx.tv.material3.Text(page.title, color = com.tmplayer.ui.theme.Tone.text)
                            page.content(this)
                        }
                    },
                ) {
                    state = rememberFixVideoState(item, VideoCorrection(title = "Night Train (2020)", pick = PosterPick(5)), null, true)
                    FixVideoSheet(state, onSave = {}, onDismiss = {})
                }
            }
        }
        waitFor("Fix this video")
        if (own) {
            val sample = android.graphics.Bitmap.createBitmap(100, 150, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(200, 60, 60)) }
            rule.runOnUiThread { state.chooseOwn(OwnPosterPrep.Ready(byteArrayOf(1), sample.asImageBitmap())) }
            idle()
            rule.onNodeWithTag(FIX_OWN_REMOVE_TAG).assertIsDisplayed()
            rule.onNodeWithTag(FIX_OWN_PREVIEW_TAG).assertIsDisplayed()
        }
        // Every part's heading and the marked match are drawn.
        for (text in listOf("Name", "Poster and details", "Choose the right title")) {
            rule.onAllNodes(hasText(text)).onFirst().assertIsDisplayed()
        }
        val bitmap = rule.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
        assertTrue("$name is ${bitmap.width}x${bitmap.height}", bitmap.width > 300 && bitmap.height > 300)
        // Drawn, not blank: the words and the marked line give the picture many colours.
        val colours = HashSet<Int>()
        for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) colours += bitmap.getPixel(x, y)
        assertTrue("$name has ${colours.size} colours", colours.size > 20)
    }

    /** A tap on the dimmed page, far outside the panel. */
    private fun tapBeside() {
        rule.runOnUiThread {
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            val at = android.os.SystemClock.uptimeMillis()
            listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
                val event = android.view.MotionEvent.obtain(at, at, action, -200f, -200f, 0)
                dialog.onTouchEvent(event)
                event.recycle()
            }
        }
        idle()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun `a tap beside a sheet nothing was changed in closes it`() {
        show(null, tv = false)
        tapBeside()
        assertEquals(1, dismissed)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun `a tap beside a sheet with a typed name is passed over`() {
        show(null, tv = false)
        rule.runOnUiThread { state.fix = state.fix.withName("Night Train") }
        idle()
        tapBeside()
        assertEquals(0, dismissed)
    }
}

