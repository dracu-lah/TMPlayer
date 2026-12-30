package com.tmplayer.ui.browse

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Add folder" changes which chats show: with a PIN set it asks for it first. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class FolderAddPinTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings by lazy { SettingsStore(rule.activity.applicationContext) }
    private val added = ArrayList<Int>()
    private val folder = FolderNoneAdded(7, "Recipes", listOf(1L, 2L))

    @After
    fun tearDown() = runBlocking { settings.removePin() }

    private fun pressHelper() {
        rule.setContent {
            TMPlayerTheme {
                val add = rememberGatedFolderAdd(settings, {}) { added += it.id }
                Text("press", Modifier.clickable { add(folder) })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("press").performClick()
        rule.waitForIdle()
    }

    private fun awaitPad() = rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `the folder is added once, after the PIN`() {
        runBlocking { settings.setPin("1234") }
        pressHelper()
        awaitPad()
        assertEquals(emptyList<Int>(), added)
        for (digit in "1234") rule.onNodeWithText(digit.toString()).performClick()
        rule.waitUntil(10_000) { added.isNotEmpty() }
        rule.waitForIdle()
        assertEquals(listOf(7), added)
    }

    @Test
    fun `with no PIN the folder is added at once`() {
        pressHelper()
        rule.waitUntil(10_000) { added == listOf(7) }
        rule.onNodeWithText(L.lockEnterPin).assertDoesNotExist()
    }

    @Test
    fun `the empty folder page of Chats asks for the PIN`() {
        runBlocking { settings.setPin("1234") }
        rule.setContent {
            TMPlayerTheme {
                EmptyTab(BrowseSection.of(BrowseTab.Chats), query = "", folderRead = FolderRead.Loaded, noneAdded = folder)
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.browseAddFolder).performClick()
        awaitPad()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `on a television the pad takes the focus and Back returns it`() {
        runBlocking { settings.setPin("1234") }
        FormFactor.override(true)
        try {
            val root = rule.activity.window.decorView.parent
            for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                    root, method,
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                )
            }
            val row = FocusRequester()
            rule.setContent {
                TMPlayerTheme {
                    val add = rememberGatedFolderAdd(settings, {}) { added += it.id }
                    Text("press", Modifier.focusRequester(row).clickable { add(folder) })
                }
            }
            rule.runOnIdle { row.requestFocus() }
            rule.onNodeWithText("press").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            awaitPad()
            rule.onNode(isFocused() and hasText("1")).assertExists()
            // Back is the window's to take, not Compose's: the dialog's own handler.
            @Suppress("DEPRECATION")
            rule.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
            rule.waitUntil(10_000) { rule.onAllNodesWithText(L.lockEnterPin).fetchSemanticsNodes().isEmpty() }
            rule.waitForIdle()
            rule.onNodeWithText("press").assertIsFocused()
            assertEquals(emptyList<Int>(), added)
        } finally {
            FormFactor.override(false)
        }
    }
}
