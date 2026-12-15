package com.tmplayer.desktop.ui

import androidx.compose.material3.Text
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.i18n.L
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The desktop's sign out (UR-15): the question opens with Cancel focused, so Enter pressed out of habit
 * keeps the account, and Esc cancels; Sign out is the filled one. The busy overlay over the window
 * holds the keyboard (Esc does nothing) until "Sign out here anyway" appears, at once with no
 * connection, and takes the focus.
 */
@OptIn(ExperimentalTestApi::class)
class SignOutDialogTest {

    private fun androidx.compose.ui.test.ComposeUiTest.count(text: String): Int =
        onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size

    @Test
    fun `Enter on the first focus is Cancel, and Esc cancels`() = runComposeUiTest {
        var dismissed = 0
        var confirmed = 0
        setContent {
            TmMaterialTheme(dark = true) {
                SignOutConfirmDialog(
                    title = "Sign out of Telegram as Alex?",
                    message = "You will be signed out.",
                    onConfirm = { confirmed++ },
                    onDismiss = { dismissed++ },
                    ticks = { Text("Save my settings backup") },
                )
            }
        }
        waitForIdle()
        val cancel = onNode(hasText(L.commonCancel) and hasClickAction())
        cancel.assertIsFocused()
        cancel.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, dismissed)
        assertEquals(0, confirmed)
        onNodeWithText("Sign out of Telegram as Alex?").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertEquals(2, dismissed)
        assertEquals(0, confirmed)
        onNode(hasText(L.signoutConfirm) and hasClickAction()).assertExists()
    }

    @Test
    fun `the overlay holds the keys, and offline offers the skip at once with the focus`() = runComposeUiTest {
        val waiting = MutableStateFlow(false)
        var skipped = 0
        setContent {
            TmMaterialTheme(dark = true) {
                SignOutBusyOverlay(line = L.settingsSigningOut, offline = true, waiting = waiting, onSkip = { skipped++ })
            }
        }
        waitForIdle()
        assertEquals(1, count(L.settingsSigningOut))
        assertTrue("no connection is said from the start", count(L.settingsSignOutOffline) == 1)
        val overlay = onNode(hasTestTag(SIGN_OUT_OVERLAY_TAG))
        overlay.assertIsFocused()
        overlay.performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertTrue("Esc does nothing while it works", count(L.settingsSigningOut) == 1)
        assertTrue("no way out before the logout waits", count(L.profilesSignOutHereAnyway) == 0)
        waiting.value = true
        waitUntil(timeoutMillis = 5_000) { count(L.profilesSignOutHereAnyway) == 1 }
        waitForIdle()
        val skip = onNode(hasText(L.profilesSignOutHereAnyway) and hasClickAction())
        skip.assertIsFocused()
        skip.performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(1, skipped)
        assertTrue("one press only", count(L.profilesSignOutHereAnyway) == 0)
    }
}
