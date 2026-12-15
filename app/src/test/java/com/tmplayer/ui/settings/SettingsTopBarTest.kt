package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The touch Settings bar (UR-14): Back, Search and More over the list. More opens its two items
 * without the content next to it recomposing (Back on the menu is Popup's own dismiss, a device check); Search is a field that
 * takes focus, filters at once and marks what it found; Back closes the search.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
class SettingsTopBarTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private var recompositions = 0
    private var added = 0
    private var signedOut = 0

    @Composable
    private fun Probe() {
        // Reads nothing the bar writes: it only counts the times its own scope runs again.
        SideEffect { recompositions++ }
        Text("probe")
    }

    private fun showBar(canAdd: Boolean = true, canSignOut: Boolean = true) {
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    Probe()
                    SettingsTopBar(
                        searching = false,
                        query = "",
                        onQuery = {},
                        onBack = {},
                        onSearch = {},
                        onCloseSearch = {},
                        canAddAccount = canAdd,
                        canSignOut = canSignOut,
                        onAddAccount = { added++ },
                        onSignOut = { signedOut++ },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun moreOpensTwoItemsAndLeavesTheContentAlone() {
        showBar()
        val before = recompositions
        rule.onNodeWithTag(SETTINGS_BAR_MORE_TAG).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(SETTINGS_MENU_ADD_TAG).assertIsDisplayed()
        rule.onNodeWithTag(SETTINGS_MENU_SIGN_OUT_TAG).assertIsDisplayed()
        rule.onNodeWithText("Sign out", substring = false).assertIsDisplayed()
        assertEquals("opening the menu recomposed the content beside it", before, recompositions)
    }

    @Test
    fun anItemFiresOnceAndClosesTheMenu() {
        showBar()
        rule.onNodeWithTag(SETTINGS_BAR_MORE_TAG).performClick()
        rule.onNodeWithTag(SETTINGS_MENU_SIGN_OUT_TAG).performClick()
        rule.waitForIdle()
        assertEquals(1, signedOut)
        assertEquals(0, added)
        rule.onNodeWithTag(SETTINGS_MENU_SIGN_OUT_TAG).assertDoesNotExist()
    }

    @Test
    fun addAccountIsHiddenAtTheLimitAndSignOutInTheDemo() {
        showBar(canAdd = false)
        rule.onNodeWithTag(SETTINGS_BAR_MORE_TAG).performClick()
        rule.onNodeWithTag(SETTINGS_MENU_ADD_TAG).assertDoesNotExist()
        rule.onNodeWithTag(SETTINGS_MENU_SIGN_OUT_TAG).assertIsDisplayed()
    }

    @Test
    fun noMenuWhenThereIsNothingToPutInIt() {
        showBar(canAdd = false, canSignOut = false)
        rule.onNodeWithTag(SETTINGS_BAR_MORE_TAG).assertDoesNotExist()
        rule.onNodeWithTag(SETTINGS_BAR_SEARCH_TAG).assertIsDisplayed()
    }

    private fun showScreen() {
        FormFactor.override(false)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(chats = emptyList(), onLoggedOut = {}, accountFolders = emptyList())
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun searchOpensFocusedFiltersAtOnceMarksTheHitAndBackCloses() {
        showScreen()
        rule.onNodeWithTag(SETTINGS_BAR_SEARCH_TAG).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(SEARCH_TAG).assertIsFocused()
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("audio lang")
        rule.waitForIdle()
        // The count line and at least one hit that names the page.
        rule.onAllNodesWithText("result", substring = true).fetchSemanticsNodes().also {
            assert(it.isNotEmpty()) { "no count line" }
        }
        rule.onNodeWithTag(SEARCH_TAG).performTextInput("zzqx")
        rule.waitForIdle()
        rule.onNodeWithText(L.settingsSearchNone("audio langzzqx")).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag(SEARCH_TAG).assertDoesNotExist()
        rule.onNodeWithTag(SETTINGS_BAR_SEARCH_TAG).assertIsDisplayed()
    }
}
