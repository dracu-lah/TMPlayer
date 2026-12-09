package com.tmplayer.desktop.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.ui.connect.ConnectingHelpView
import com.tmplayer.ui.lock.SlowSignOutPanel
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The way out of a sign out Telegram does not answer (GitHub #25): "Sign out here anyway" is on
 * screen with the focus (so a remote's centre button or Enter takes it), says plainly that the
 * account stays signed in on Telegram's side, answers one press only, and the slow connection help
 * offers it too while a logout waits.
 */
@OptIn(ExperimentalTestApi::class)
class SlowSignOutPanelTest {

    @Test
    fun `the panel names the way out, has the focus and takes one press only`() = runComposeUiTest {
        var skipped = 0
        setContent { TmMaterialTheme(dark = true) { SlowSignOutPanel(onSkip = { skipped++ }) } }
        waitForIdle()
        onNodeWithText("Signing out is taking longer than usual").assertExists()
        onNodeWithText("The session stays until you end it", substring = true).assertExists()
        onNodeWithText("Sign out here anyway").assertIsFocused()
        onNodeWithText("Sign out here anyway").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, skipped)
        // The choice is gone once made: a second press has nothing to land on.
        assertEquals(0, onAllNodesWithTextCount("Sign out here anyway"))
        assertEquals(1, skipped)
    }

    @Test
    fun `the slow connection help offers it only while a logout waits`() = runComposeUiTest {
        var skipped = 0
        var withWay by mutableStateOf(true)
        setContent {
            TmMaterialTheme(dark = true) {
                ConnectingHelpView(
                    status = "Reaching Telegram",
                    stalled = true,
                    hint = "No answer",
                    network = null,
                    proxyOn = false,
                    onRetry = {},
                    onOpenProxies = {},
                    sendLogs = { Text("Send logs") },
                    onSignOutHere = if (withWay) ({ skipped++ }) else null,
                )
            }
        }
        waitForIdle()
        onNodeWithText("Sign out here anyway").assertExists()
        onNodeWithText("Sign out here anyway").performClick()
        waitForIdle()
        assertEquals(1, skipped)
        assertEquals("one press only", 0, onAllNodesWithTextCount("Sign out here anyway"))
        withWay = false
        waitForIdle()
        assertEquals(0, onAllNodesWithTextCount("Sign out here anyway"))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
