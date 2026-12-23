package com.tmplayer.ui.profiles

import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.ui.lock.SOFT_ENTRY_TAG
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.lock.ProfileFlow
import com.tmplayer.ui.lock.ProfilesGate
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.PickerModel
import com.tmplayer.data.ProfileTile
import com.tmplayer.data.TileStatus
import com.tmplayer.ui.lock.WhoIsWatching

/**
 * "Who's watching?" by remote alone (HX88): the first tile has focus, Left and Right move along
 * the row, Down goes to Add account and on to Manage profiles, OK opens, a long OK and the Menu
 * key open the options, the focus comes back to the tile when they close, the PIN pad is walked
 * with the D-pad, and Back leaves the app only from the picker at launch.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class ProfilePickerTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var kit: ProfileKit? = null

    @After
    fun tearDown() {
        kit?.close()
        FormFactor.override(false)
    }

    private fun show(flow: ProfileFlow) {
        FormFactor.override(true)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                ProfilesGate(flow, signInStep = false) { Text(HOME) }
            }
        }
        // A remote, not a finger: out of touch mode, with the window focused.
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "windowFocusChanged",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
        rule.waitForIdle()
    }

    private fun tile(name: String) = rule.onNodeWithContentDescription(name, substring = true)

    private fun press(node: androidx.compose.ui.test.SemanticsNodeInteraction, key: Key) {
        node.performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test
    fun `the first tile has focus, Left and Right move, Down goes to Add and then Manage`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        show(k.flow())
        tile("Asha").assertIsFocused()
        press(tile("Asha"), Key.DirectionRight)
        tile("Ben").assertIsFocused()
        press(tile("Ben"), Key.DirectionLeft)
        tile("Asha").assertIsFocused()
        press(tile("Asha"), Key.DirectionDown)
        rule.onNodeWithText(L.profilesAdd).assertIsFocused()
        press(rule.onNodeWithText(L.profilesAdd), Key.DirectionDown)
        rule.onNodeWithText(L.profilesManage).assertIsFocused()
    }

    @Test
    fun `OK opens the profile`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        show(k.flow())
        press(tile("Asha"), Key.DirectionRight)
        press(tile("Ben"), Key.DirectionCenter)
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithText(HOME).assertExists() }.isSuccess }
        assertEquals(k.ids[1], k.book.list.value.activeId)
    }

    @Test
    fun `a long OK opens the options, Back closes them and the focus is on the tile again`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        show(k.flow())
        press(tile("Asha"), Key.DirectionRight)
        tile("Ben").performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(1_000)
            keyUp(Key.DirectionCenter)
        }
        rule.waitForIdle()
        rule.onNodeWithText(L.profilesRename).assertIsFocused()
        assertEquals("a long OK opens nothing", k.ids[0], k.book.list.value.activeId)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText(L.profilesRename).assertDoesNotExist()
        tile("Ben").assertIsFocused()
        assertFalse(rule.activity.isFinishing)
    }

    @Test
    fun `the Menu key opens the options too`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        show(k.flow())
        press(tile("Asha"), Key.Menu)
        rule.onNodeWithText(L.profilesSignOut).assertExists()
        rule.onNodeWithText(L.profilesRename).assertIsFocused()
    }

    @Test
    fun `a locked tile opens its PIN pad, walked with the D-pad`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        k.pin(1, "1234")
        show(k.flow())
        press(tile("Asha"), Key.DirectionRight)
        press(tile("Ben"), Key.DirectionCenter)
        rule.onNodeWithText(L.profilesPinFor(name = "Ben")).assertExists()
        // The pad's first key has the remote; Right walks to 2, OK types it.
        rule.onNodeWithText("1").assertIsFocused()
        press(rule.onNodeWithText("1"), Key.DirectionCenter)
        press(rule.onNodeWithText("1"), Key.DirectionRight)
        rule.onNodeWithText("2").assertIsFocused()
        press(rule.onNodeWithText("2"), Key.DirectionCenter)
        press(rule.onNodeWithText("2"), Key.DirectionRight)
        press(rule.onNodeWithText("3"), Key.DirectionCenter)
        press(rule.onNodeWithText("3"), Key.DirectionDown)
        rule.onNodeWithText("6").assertIsFocused()
        press(rule.onNodeWithText("6"), Key.DirectionLeft)
        press(rule.onNodeWithText("5"), Key.DirectionLeft)
        press(rule.onNodeWithText("4"), Key.DirectionCenter)
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithText(HOME).assertExists() }.isSuccess }
        assertEquals(k.ids[1], k.book.list.value.activeId)
    }

    @Test
    fun `Back leaves the app from the picker at launch`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        show(k.flow())
        tile("Asha").assertIsFocused()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertTrue(rule.activity.isFinishing)
    }

    @Test
    fun `a notice keeps the remote in it and gives the focus back to the tile when it closes`() {
        val k = ProfileKit("Asha", "Ben", "Cleo").also { kit = it }
        val flow = k.flow()
        show(flow)
        tile("Asha").assertIsFocused()
        // Add account at the limit: the notice says so.
        flow.addConfirmed()
        rule.waitUntil(15_000) { flow.notice != null }
        rule.waitForIdle()
        rule.onNodeWithText(L.commonOk).assertIsFocused()
        press(rule.onNodeWithText(L.commonOk), Key.DirectionUp)
        rule.onNodeWithText(L.commonOk).assertIsFocused()
        press(rule.onNodeWithText(L.commonOk), Key.DirectionDown)
        rule.onNodeWithText(L.commonOk).assertIsFocused()
        press(rule.onNodeWithText(L.commonOk), Key.DirectionCenter)
        // Once the row takes presses again (what the failed Add paused is resumed first).
        rule.waitUntil(5_000) { runCatching { tile("Asha").assertIsFocused() }.isSuccess }
        tile("Asha").assertIsFocused()
    }

    @Test
    fun `Cancel and Back on Add account's page put the remote back on the Add tile`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        show(k.flow())
        press(tile("Asha"), Key.DirectionDown)
        press(rule.onNodeWithText(L.profilesAdd), Key.DirectionCenter)
        press(rule.onNodeWithText(L.mainSafeContinue), Key.DirectionDown)
        press(rule.onNodeWithText(L.commonCancel), Key.DirectionCenter)
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(L.profilesAdd).assertIsFocused() }.isSuccess }
        press(rule.onNodeWithText(L.profilesAdd), Key.DirectionCenter)
        rule.onNodeWithText(L.mainSafeContinue).assertIsFocused()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(L.profilesAdd).assertIsFocused() }.isSuccess }
    }

    @Test
    fun `a profile opened from the picker fades in, the one that was open does not`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        val flow = k.flow()
        show(flow)
        press(tile("Asha"), Key.DirectionCenter)
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithText(HOME).assertExists() }.isSuccess }
        rule.onNodeWithTag(SOFT_ENTRY_TAG).assertDoesNotExist()
        rule.runOnIdle { flow.ask() }
        rule.waitForIdle()
        press(tile("Asha"), Key.DirectionRight)
        press(tile("Ben"), Key.DirectionCenter)
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag(SOFT_ENTRY_TAG).assertExists() }.isSuccess }
    }

    @Test
    fun `while a switch waits the remote is on Cancel, and OK on it stays on the open profile`() {
        val k = ProfileKit("Asha", "Ben").also { kit = it }
        k.platform.hold = kotlinx.coroutines.CompletableDeferred()
        show(k.flow())
        press(tile("Asha"), Key.DirectionRight)
        press(tile("Ben"), Key.DirectionCenter)
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithText(L.commonCancel).assertIsFocused() }.isSuccess }
        press(rule.onNodeWithText(L.commonCancel), Key.DirectionCenter)
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(L.commonCancel).assertDoesNotExist() }.isSuccess }
        k.platform.hold?.complete(Unit)
        Thread.sleep(300)
        rule.waitForIdle()
        assertEquals("nothing was switched", k.ids[0], k.book.list.value.activeId)
        assertEquals("what the switch paused goes on again", 1, k.platform.resumed)
    }

    private companion object {
        const val HOME = "The shell of the open profile"
    }

    // Moved from ProfilePickerRenderTest: same tests, same assertions.
    /**
     * "Who's watching?" drawn on each form factor (HX88): a phone upright and on its side, a tablet and
     * a TV, at a 2.0 font and right to left. Every tile and the Add tile are there, nothing runs off the
     * side of the screen, and in RTL the row starts on the right.
     */

    @After
    fun profilePickerRenderTearDown() {
        FormFactor.override(false)
    }

    private val model = PickerModel(
        tiles = listOf(
            ProfileTile("main", "Asha Raman", 1, null, locked = false, status = TileStatus.Ready, active = true),
            ProfileTile("p1", "Benedict with a very long name indeed", 2, null, locked = true, status = TileStatus.Ready, active = false),
            ProfileTile("p2", "", 3, null, locked = false, status = TileStatus.NeedsAttention, active = false),
        ),
        canAdd = false,
        atLimit = true,

    )

    private val withRoom = model.copy(tiles = model.tiles.take(2), canAdd = true, atLimit = false)

    private fun draw(picker: PickerModel, fontScale: Float = 1f, rtl: Boolean = false, tv: Boolean = false) {
        if (tv) FormFactor.override(true)
        rule.setContent {
            val base = LocalDensity.current
            // Inside the theme, which sets the direction from the app's language.
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    WhoIsWatching(model = picker, onOpen = {}, onAdd = {}, onOptions = {})
                }
            }
        }
        rule.waitForIdle()
    }

    /** Every tile is drawn and none is wider than the screen or starts off it. */
    private fun assertAllInside(picker: PickerModel) {
        val root = rule.onRoot().getBoundsInRoot()
        val names = picker.tiles.map { it.name.ifBlank { L.profilesUnnamed(number = it.number) } }
        for (name in names) {
            val box = rule.onNodeWithContentDescription(name, substring = true).getBoundsInRoot()
            assertTrue("$name starts off the screen", box.left >= root.left)
            assertTrue("$name runs off the screen", box.right <= root.right)
        }
        if (picker.canAdd) rule.onNodeWithText(L.profilesAdd).assertExists()
        if (picker.atLimit) rule.onNodeWithText(L.profilesLimit(count = 3)).assertExists()
        rule.onNodeWithText(L.profilesWhoIsWatching).assertExists()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `phone upright, three profiles at the limit`() {
        draw(model)
        assertAllInside(model)
        rule.onNodeWithText(L.profilesNeedsAttention).assertExists()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `phone upright at a 2 point 0 font`() {
        draw(withRoom, fontScale = 2f)
        assertAllInside(withRoom)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w640dp-h360dp-land-night-xhdpi")
    fun `phone on its side`() {
        draw(withRoom)
        assertAllInside(withRoom)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun `tablet`() {
        draw(model)
        assertAllInside(model)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `TV at a 2 point 0 font`() {
        draw(withRoom, fontScale = 2f, tv = true)
        assertAllInside(withRoom)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w640dp-h360dp-land-night-xhdpi")
    fun `right to left, the row starts on the right`() {
        draw(withRoom, rtl = true)
        assertAllInside(withRoom)
        val first = rule.onNodeWithContentDescription("Asha", substring = true).getBoundsInRoot()
        val second = rule.onNodeWithContentDescription("Benedict", substring = true).getBoundsInRoot()
        assertTrue("the first profile is on the right in RTL", first.left > second.left)
    }
}
