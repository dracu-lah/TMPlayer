package com.tmplayer.player

import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.fragment.app.FragmentActivity
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.ListsStore
import com.tmplayer.data.NamedListRules
import com.tmplayer.data.VisibleList
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchedStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.ListPickerActions
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/**
 * "Add to a list" (HX43) inside the player on a television, by remote alone, through the real
 * More options panel: Down from Speed reaches the line, OK opens the page on the first
 * list, Down walks to New list, OK on a list toggles it (the page stays, the tick is the answer),
 * and Back returns to the list with the remote on the same line and playback untouched.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class AddToListFocusTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    private val dir = Files.createTempDirectory("tm-player-lists").toFile()
    private val lists = WatchedStore(WatchedStore.openDataStore(dir.resolve(WatchedStore.FILE_NAME))).lists

    @After
    fun tearDown() {
        FormFactor.override(false)
        dir.deleteRecursively()
    }

    private val record = WatchLaterRecord(
        chatId = -100, messageId = 4, fileId = 7, title = "Night Train S01E04", fileName = "Night.Train.S01E04.mp4", chatTitle = "Chat",
        sizeBytes = 1_000, durationSec = 60, mimeType = "video/mp4", addedAt = 0,
    )

    private val said = mutableListOf<String>()

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true))
    }

    private fun open(host: PlayerMoreHost): Pair<PlayerMorePanel, FragmentActivity> {
        FormFactor.override(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        val root = android.view.LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        val panel = PlayerMorePanel(activity, root, host)
        panel.open()
        activity.setContentView(root)
        leaveTouchMode(activity.window.decorView.parent)
        idle()
        return panel to activity
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    /** Idles until [done], and stops there: a plain loop with a return, not repeat, which would run all its turns. */
    private fun waitUntil(done: () -> Boolean) {
        for (turn in 0 until 100) {
            idle()
            if (done()) return
        }
    }

    private fun waitFocused(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        repeat(100) {
            idle()
            if (runCatching { rule.onNode(matcher).assertIsFocused() }.isSuccess) return
        }
        rule.onNode(matcher).assertIsFocused()
    }

    private fun target() = PlayerListTarget(record, lists) { said += it }

    @Test
    fun `the remote reaches Add to a list, walks the lists, toggles one and Back returns to the line`() {
        runBlocking {
            lists.create("Weekend")
            lists.create("Tutorials")
        }
        val host = PlayerMoreRenderTest.FakeHost(true, true, target())
        val (panel, activity) = open(host)
        val add = hasText(L.listsAddToDetail, substring = true)
        val speed = hasText(L.playerSpeed)

        // The arrow model: Down from Speed is Add to a list (the top group, WP-20).
        rule.onNode(speed).requestFocus()
        idle()
        press(Key.DirectionDown)
        rule.onNode(add).assertIsFocused()

        // OK opens the page on the first list.
        press(Key.DirectionCenter)
        waitFocused(hasText("Weekend"))
        press(Key.DirectionDown)
        rule.onNode(hasText("Tutorials")).assertIsFocused()
        press(Key.DirectionDown)
        rule.onNode(hasTestTag(PLAYER_LISTS_NEW_TAG)).assertIsFocused()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        rule.onNode(hasText("Weekend")).assertIsFocused()

        // OK puts the video in the list: the line becomes "Remove from list" and the page stays up.
        press(Key.DirectionCenter)
        waitUntil { runCatching { rule.onNode(hasText(L.listsRemove)).assertExists() }.isSuccess }
        rule.onNode(hasText(L.listsRemove)).assertExists()
        rule.onNode(hasText("Weekend")).assertIsFocused()
        assertTrue(said.joinToString(), said.any { it.contains("Weekend") })
        // Pressing the ticked line takes it out again, the same way the card menu does.
        press(Key.DirectionCenter)
        waitUntil { runCatching { rule.onNode(hasText(L.listsRemove)).assertDoesNotExist() }.isSuccess }
        rule.onNode(hasText(L.listsRemove)).assertDoesNotExist()

        // Back closes the page only: the panel stays up on the same line and the player is not told to close.
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        waitFocused(add)
        assertTrue(panel.isOpen)
        assertEquals(0, host.closings)
        panel.closeNow()
    }

    @Test
    fun `with no list yet the page starts on New list`() {
        val (panel, _) = open(PlayerMoreRenderTest.FakeHost(true, true, target()))
        rule.onNode(hasText(L.playerSpeed)).requestFocus()
        idle()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        waitFocused(hasTestTag(PLAYER_LISTS_NEW_TAG))
        rule.onNode(hasText(L.listsNone)).assertExists()
        panel.closeNow()
    }

    // Merged in from ListPickerActionsTest (tests moved unchanged).
    // The writes behind "Add to a list" in the player's More options (HX43), which are the card menu's
    // own ([ListPickerActions]): a press adds, a press on a ticked list takes it out, a name another
    // list has makes a second list, and the hundredth list is the last. Robolectric only for the main
    // thread the answer is said on.

    private val dirListPickerActions = Files.createTempDirectory("tm-picker-actions").toFile()
    private val listsListPickerActions: ListsStore = WatchedStore(WatchedStore.openDataStore(dirListPickerActions.resolve(WatchedStore.FILE_NAME))).lists
    private val saidListPickerActions = CopyOnWriteArrayList<String>()

    @After
    fun tearDownListPickerActions() {
        dirListPickerActions.deleteRecursively()
    }

    private fun video(message: Long = 4) = WatchLaterRecord(
        chatId = -100, messageId = message, fileId = 7, title = "Clip $message", fileName = "Clip $message.mp4", chatTitle = "Chat",
        sizeBytes = 1_000, durationSec = 60, mimeType = "video/mp4", addedAt = 0,
    )

    private fun actions(record: WatchLaterRecord = video()) = ListPickerActions(listsListPickerActions, L.messages, record) { saidListPickerActions += it }

    private fun visible(): List<VisibleList> = runBlocking { listsListPickerActions.visible.first() }

    /** The writes run off the caller's thread: wait for [done] rather than for a fixed time. */
    private fun until(what: String, done: () -> Boolean) {
        repeat(400) {
            // The line is saidListPickerActions on the main thread, which Robolectric runs when its looper is let to.
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("never happened: $what, saidListPickerActions $saidListPickerActions")
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `a press adds the video and says so, and a press on the ticked list takes it out`() {
        val made = runBlocking { listsListPickerActions.create("Weekend") }!!
        val record = video()
        actions(record).pick(visible().first(), inIt = false)
        until("added") { visible().first().ids.contains(record.id) }
        until("saidListPickerActions") { saidListPickerActions.any { it.contains("Weekend") } }

        val before = saidListPickerActions.size
        actions(record).pick(visible().first(), inIt = true)
        until("removed") { !visible().first().ids.contains(record.id) }
        until("saidListPickerActions again") { saidListPickerActions.size > before }
        assertEquals(made.id, visible().first().info.id)
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `a name another list has makes a second list holding the video`() {
        runBlocking { listsListPickerActions.create("Weekend") }
        actions().create("Weekend", known = 1)
        // create() writes the list, then adds the video: wait for the end state, not the first write.
        until("two listsListPickerActions, one holding the video") { visible().size == 2 && visible().count { it.ids.isNotEmpty() } == 1 }
        assertEquals(listOf("Weekend", "Weekend"), visible().map { it.info.name })
        assertEquals(1, visible().count { it.ids.isNotEmpty() })
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `the hundredth list is made and the next press says there is no room`() {
        runBlocking { repeat(NamedListRules.MAX_LISTS) { listsListPickerActions.create("List $it") } }
        assertEquals(NamedListRules.MAX_LISTS, visible().size)
        actions().create("One too many", known = NamedListRules.MAX_LISTS)
        until("told") { saidListPickerActions.any { it == L.messages.listsTooMany(NamedListRules.MAX_LISTS) } }
        assertEquals(NamedListRules.MAX_LISTS, visible().size)
        assertTrue(visible().none { it.ids.isNotEmpty() })
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `an empty name makes nothing and says to give the list a name`() {
        actions().create("   ", known = 0)
        until("told") { saidListPickerActions.contains(L.messages.listsNameEmpty) }
        assertFalse(visible().isNotEmpty())
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp-normal-notlong-notround-port-notnight-mdpi-finger-keyssoft-nokeys-navhidden-nonav")
    fun `two quick toggles before the screen catches up add and then remove, never add twice`() {
        runBlocking { listsListPickerActions.create("Weekend") }
        val record = video()
        val stale = visible().first()
        val picker = actions(record)
        // Both presses were made against the same drawn list, which did not have the video.
        picker.toggle(stale)
        picker.toggle(stale)
        until("two lines saidListPickerActions") { saidListPickerActions.size == 2 }
        assertEquals(L.messages.listsAdded(record.title, "Weekend"), saidListPickerActions[0])
        assertEquals(L.messages.listsRemoved(record.title, "Weekend"), saidListPickerActions[1])
        assertFalse(visible().first().ids.contains(record.id))
    }
}
