package com.tmplayer.ui.settings

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Every section of the television's Settings drawn with the remote on the rail, into build/settings-shots/. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSectionShots {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        SettingsRail.last = null
        Motion.reduced = false
    }

    private fun all(size: String) {
        FormFactor.override(true)
        Motion.reduced = true
        val pages = SettingsRail.pages() + SettingsPage.Troubleshooting
        val shown = mutableStateOf(pages.first())
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    key(shown.value) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = shown.value, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        for (page in pages) {
            shown.value = page
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(2_000)
            rule.waitForIdle()
            // From the page to the rail: what a viewer sees while still choosing a section.
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            // From the head of the page, as it stands while the rail has the remote on a new section.
            rule.onAllNodes(
                hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and
                    androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex),
            )[0].performScrollToIndex(0)
            rule.waitForIdle()
            val list = rule.onAllNodes(
                hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and
                    androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex),
            ).fetchSemanticsNodes().first().boundsInRoot
            val whole = rule.onAllNodes(hasAnyAncestor(hasTestTag(SETTINGS_PANE_TAG)) and hasClickAction()).fetchSemanticsNodes()
                .count { it.positionInRoot.y >= list.top - 1f && it.positionInRoot.y + it.size.height <= list.bottom + 1f }
            println("ROWS $size ${page.name}: $whole")
            val file = File("build/settings-shots/${page.name}-$size.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `every section at 1080p`() = all("1080")

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
    fun `every section at 540p`() = all("540")
}
