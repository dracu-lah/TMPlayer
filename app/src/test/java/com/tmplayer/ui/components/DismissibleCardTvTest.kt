package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.CardIds
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.FavouritesHintCard
import com.tmplayer.ui.browse.MigrationCard
import com.tmplayer.ui.settings.ForgetClosedNotificationsOffCard
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The shared close button of an informational card: named "Dismiss", reached by the remote with
 * the D-pad and pressed with OK, gone for good after (kept in the store), and Back is not its key.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class DismissibleCardTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private fun remoteWindow() {
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `the remote reaches the close button of a card, OK closes it for good, Back does not`() {
        FormFactor.override(true)
        val store = settings
        remoteWindow()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    Text("A row above", Modifier.focusable().testTag("above"))
                    DismissibleCard(CardIds.MIGRATION, store) { Text("Moving to org.tmplayer") }
                }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Moving to org.tmplayer").assertIsDisplayed()
        rule.onNodeWithContentDescription(L.commonDismiss).assertIsDisplayed()
        rule.onNode(hasTestTag("above")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        rule.waitForIdle()
        press(Key.DirectionDown)
        rule.onNode(hasTestTag(CARD_CLOSE_TAG)).assertIsFocused()
        // Back leaves the card where it is.
        press(Key.Back)
        rule.onNodeWithText("Moving to org.tmplayer").assertIsDisplayed()
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Moving to org.tmplayer").assertDoesNotExist()
        rule.waitUntil(5_000) { runBlocking { store.cardDismissed(CardIds.MIGRATION).first() } }
        assertTrue(runBlocking { settings.cardDismissed(CardIds.MIGRATION).first() })
    }

    @Test
    fun `the migration card says its words from the catalog and a tap on Dismiss closes it for good`() {
        rule.setContent { TmMaterialTheme(dark = true) { MigrationCard() } }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(L.homeMigrationTitle).assertIsDisplayed()
        rule.onNodeWithText(L.homeMigrationNoUpdates).assertIsDisplayed()
        rule.onNodeWithContentDescription(L.commonDismiss).performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(5_000) { runBlocking { settings.cardDismissed(CardIds.MIGRATION).first() } }
    }

    @Test
    fun `a card closed earlier does not come up again`() {
        val store = settings
        runBlocking { store.dismissCard(CardIds.MIGRATION) }
        rule.setContent {
            TmMaterialTheme(dark = true) {
                MigrationCard()
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.homeMigrationTitle).assertDoesNotExist()
    }

    @Test
    fun `the favourites card has a Not now button that a tap uses`() {
        var closed = 0
        rule.setContent {
            TmMaterialTheme(dark = true) {
                FavouritesHintCard("Star a chat", start = androidx.compose.ui.unit.Dp(16f), end = androidx.compose.ui.unit.Dp(16f), onDismiss = { closed++ })
            }
        }
        rule.onNodeWithText(L.homeFavouritesNotNow).performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `Not now on the favourites card moves the remote up one row only, not two`() {
        FormFactor.override(true)
        val store = settings
        remoteWindow()
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Column(Modifier.fillMaxSize()) {
                    Text("Row one", Modifier.focusable().testTag("one"))
                    Text("Row two", Modifier.focusable().testTag("two"))
                    // As Home builds it: the card moves the remote itself, so the dismissal does not.
                    val card = rememberCardDismissal(CardIds.FAVOURITES_HINT, store, refocus = null)
                    if (card.shown) FavouritesHintCard("Star a chat", start = androidx.compose.ui.unit.Dp(16f), end = androidx.compose.ui.unit.Dp(16f), onDismiss = card.dismiss)
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasTestTag("two")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        press(Key.DirectionDown)
        rule.onNodeWithText(L.homeFavouritesNotNow).assertIsFocused()
        press(Key.DirectionCenter)
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText(L.homeFavouritesNotNow)).fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasTestTag("two")).assertIsFocused()
    }

    @Test
    fun `on a television the close button lies inside the migration card`() {
        FormFactor.override(true)
        rule.setContent { TmMaterialTheme(dark = true) { MigrationCard() } }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        assertCloseInsideCard(rule)
    }

    @Test
    fun `a closed notifications off card is forgotten once notifications are on, and only then`() {
        val store = settings
        runBlocking { store.dismissCard(CardIds.NOTIFICATIONS_OFF) }
        val canNotify = androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { ForgetClosedNotificationsOffCard(canNotify.value, store) }
        rule.waitForIdle()
        assertTrue(runBlocking { store.cardDismissed(CardIds.NOTIFICATIONS_OFF).first() })
        rule.runOnIdle { canNotify.value = true }
        rule.waitForIdle()
        rule.waitUntil(5_000) { !runBlocking { store.cardDismissed(CardIds.NOTIFICATIONS_OFF).first() } }
    }
}

/** The close button's box lies wholly inside the card's box, and the title keeps clear of it. */
internal fun assertCloseInsideCard(rule: androidx.compose.ui.test.junit4.ComposeTestRule) {
    val card = rule.onNode(hasTestTag(DISMISSIBLE_CARD_TAG)).fetchSemanticsNode().boundsInRoot
    val close = rule.onNode(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNode().boundsInRoot
    val title = rule.onNodeWithText(L.homeMigrationTitle).fetchSemanticsNode().boundsInRoot
    assertTrue("close $close inside card $card", close.left >= card.left && close.right <= card.right && close.top >= card.top && close.bottom <= card.bottom)
    assertTrue("title $title clear of close $close", title.right <= close.left || title.bottom <= close.top)
}
