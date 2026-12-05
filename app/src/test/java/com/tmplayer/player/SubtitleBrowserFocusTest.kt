package com.tmplayer.player

import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.online.SubtitleTarget
import com.tmplayer.player.browse.BrowseRoot
import com.tmplayer.player.browse.FakeBrowseAccess
import com.tmplayer.player.browse.FakeBrowseFs
import com.tmplayer.player.browse.FakeBrowseFs.Companion.dir
import com.tmplayer.player.browse.FakeBrowseFs.Companion.file
import com.tmplayer.player.browse.StorageRoots
import com.tmplayer.player.browse.SubtitleBrowseAccess
import com.tmplayer.player.browse.SubtitleBrowser
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.Duration

/**
 * The television's subtitle file browser, by remote alone, through the real [TrackPickerFragment]
 * over a stand-in player: "Browse files" under the tracks, OK into a volume and a folder, Down
 * and Up between lines, Back up one folder at a time with the remote landing on the folder it came
 * out of, OK on a file handing exactly that file to the host. A folder with nothing in it, one that
 * cannot be read, a device that asks for the read permission, and a folder of five thousand
 * entries that composes only a screenful.
 */
@OptIn(ExperimentalTestApi::class, UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SubtitleBrowserFocusTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    class Host : FragmentActivity(), TrackPickerHost {
        var browse: SubtitleBrowseAccess? = null
        var systemPicker: (() -> Unit)? = null
        var loaded: SubtitleBrowser.Resolved? = null
        var systemPickerOpened = false
        private val stand = StandIn()

        override val player: Player get() = stand
        override fun syncDelaysNow() = SyncDelays()
        override fun stepDelay(trackType: Int, direction: Int) = Unit
        override fun subtitleStyleNow() = SubtitleStyle()
        override fun changeSubtitleStyle(style: SubtitleStyle) = Unit
        override suspend fun onlineTarget(): SubtitleTarget? = null
        override fun attachOnlineSubtitle(file: File, label: String) = Unit
        override val subtitleBrowse: SubtitleBrowseAccess? get() = browse
        override val pickSubtitleFile: (() -> Unit)? get() = systemPicker?.let { { systemPickerOpened = true } }
        override fun loadSubtitlePath(file: SubtitleBrowser.Resolved) {
            loaded = file
        }
    }

    private class StandIn : SimpleBasePlayer(Looper.getMainLooper()) {
        private var params = TrackSelectionParameters.DEFAULT
        private val group = TrackGroup(
            "subs",
            Format.Builder().setId("en").setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("en").build(),
            Format.Builder().setId("fr").setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("fr").build(),
        )

        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setTrackSelectionParameters(params)
            .setPlaylist(
                listOf(
                    MediaItemData.Builder("v").setDurationUs(60_000_000L)
                        .setTracks(Tracks(listOf(Tracks.Group(group, false, IntArray(2) { C.FORMAT_HANDLED }, booleanArrayOf(true, false)))))
                        .build(),
                ),
            )
            .setPlaybackState(Player.STATE_READY)
            .build()

        override fun handleSetTrackSelectionParameters(parameters: TrackSelectionParameters): ListenableFuture<*> {
            params = parameters
            return Futures.immediateVoidFuture()
        }
    }

    private val usb = BrowseRoot("USB drive", "/storage/ABCD-1234", BrowseRoot.Kind.Removable)
    private val app = BrowseRoot("TMPlayer folder", "/storage/emulated/0/Android/data/org.tmplayer/files", BrowseRoot.Kind.App)

    private fun disk(): FakeBrowseFs = FakeBrowseFs().apply {
        folder(usb.path, dir("Shows"), dir("Zed"), file("intro.srt"), file("outro.ass"), file("big.srt", ExternalSubtitle.MAX_BYTES + 1))
        folder("${usb.path}/Shows", file("Ep1.srt"), file("Ep2.srt"), file("Ep10.srt"))
        folder("${usb.path}/Zed")
        folder(app.path)
    }

    /** What a folder or file line says: its name inside the direction isolates the browser puts round it. */
    private fun named(name: String) = "⁨$name⁩"

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25)) }
        rule.waitForIdle()
    }

    /** The listing is read off the main thread: idle until [done] holds, or fail. */
    private fun await(what: String, done: () -> Boolean) {
        repeat(100) {
            idle()
            if (done()) return
            Thread.sleep(20)
        }
        throw AssertionError("never happened: $what")
    }

    private fun focusedText(): String =
        rule.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().joinToString { (it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { t -> t.text } ?: "?") + " @" + it.boundsInRoot.top }

    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun leaveTouchMode(root: Any?) {
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    private fun open(access: SubtitleBrowseAccess?, picker: Boolean = false, files: Boolean = false): Host {
        FormFactor.override(true)
        val controller = Robolectric.buildActivity(Host::class.java).create()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        activity.browse = access
        if (picker) activity.systemPicker = {}
        activity.setContentView(R.layout.activity_player)
        controller.start().resume().visible()
        leaveTouchMode(activity.window.decorView.parent)
        TrackPickerFragment.show(activity.supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_TEXT, files = files)
        idle()
        panelTakesKeys()
        return activity
    }

    /** The newest panel window leaves touch mode, as a remote's first key would do on a television. */
    private fun panelTakesKeys() {
        ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { leaveTouchMode(it) }
        idle()
    }

    private fun press(text: String, key: Key) {
        rule.onAllNodesWithText(text).onFirst().performKeyInput { pressKey(key) }
        idle()
    }

    private fun back() {
        (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        idle()
        panelTakesKeys()
    }

    /** From the tracks page: down from Off past the two tracks to Browse files, and OK. */
    private fun intoTheBrowser() {
        rule.onAllNodesWithText(L.commonOff).onFirst().requestFocus()
        idle()
        press(L.commonOff, Key.DirectionDown)
        press("English", Key.DirectionDown)
        press("French", Key.DirectionDown)
        // Search online (a build with the key) may stand between the tracks and Browse files: walk down to it.
        repeat(6) {
            if (focusedText().startsWith(L.tracksBrowseFiles)) return@repeat
            rule.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            idle()
        }
        rule.onNodeWithText(L.tracksBrowseFiles).assertIsFocused()
        press(L.tracksBrowseFiles, Key.DirectionCenter)
        panelTakesKeys()
    }

    private fun access(fs: FakeBrowseFs = disk()) = FakeBrowseAccess(fs, listOf(usb, app))

    @Test
    fun `the remote walks into a volume and a folder and Back climbs out one folder at a time onto the line it left`() {
        open(access())
        intoTheBrowser()

        // The volumes first, the first one focused.
        rule.onNodeWithText(usb.label).assertIsFocused()
        rule.onNodeWithText(app.label).assertExists()
        press(usb.label, Key.DirectionCenter)
        await("the USB listing") { shown(named("Shows")) }
        panelTakesKeys()

        // Folders first, then files by name; the first line has the remote.
        rule.onNodeWithText(named("Shows")).assertIsFocused()
        press(named("Shows"), Key.DirectionDown)
        rule.onNodeWithText(named("Zed")).assertIsFocused()
        press(named("Zed"), Key.DirectionDown)
        rule.onNodeWithText(named("big.srt")).assertIsFocused()
        press(named("big.srt"), Key.DirectionUp)
        press(named("Zed"), Key.DirectionUp)
        rule.onNodeWithText(named("Shows")).assertIsFocused()

        // Into Shows: natural order, Ep2 before Ep10.
        press(named("Shows"), Key.DirectionCenter)
        await("the Shows listing") { shown(named("Ep1.srt")) }
        panelTakesKeys()
        rule.onNodeWithText(named("Ep1.srt")).assertIsFocused()
        press(named("Ep1.srt"), Key.DirectionDown)
        rule.onNodeWithText(named("Ep2.srt")).assertIsFocused()
        press(named("Ep2.srt"), Key.DirectionDown)
        rule.onNodeWithText(named("Ep10.srt")).assertIsFocused()

        // Back: up to the drive, the remote on Shows again, where it came from.
        back()
        await("the drive again") { shown(named("Zed")) }
        panelTakesKeys()
        rule.onNodeWithText(named("Shows")).assertIsFocused()

        // Back: up to the volumes, the remote on the drive.
        back()
        idle()
        panelTakesKeys()
        rule.onNodeWithText(usb.label).assertIsFocused()

        // Back: out of the browser to the tracks.
        back()
        rule.onNodeWithText(L.tracksBrowseFiles).assertExists()
    }

    @Test
    fun `OK on a file hands exactly that file to the host and closes the picker`() {
        val activity = open(access())
        intoTheBrowser()
        press(usb.label, Key.DirectionCenter)
        await("the USB listing") { shown(named("intro.srt")) }
        panelTakesKeys()
        press(named("Shows"), Key.DirectionDown)
        press(named("Zed"), Key.DirectionDown)
        press(named("big.srt"), Key.DirectionDown)
        press(named("intro.srt"), Key.DirectionDown)
        rule.onNodeWithText(named("outro.ass")).assertIsFocused()
        press(named("outro.ass"), Key.DirectionUp)
        press(named("intro.srt"), Key.DirectionCenter)
        await("the file handed over") { activity.loaded != null }
        assertEquals("${usb.path}/intro.srt", activity.loaded?.path)
        assertEquals("intro.srt", activity.loaded?.name)
        idle()
        assertFalse(TrackPickerFragment.isOpen(activity.supportFragmentManager))
    }

    @Test
    fun `a file that is too big is shown with its size and does nothing when pressed`() {
        val activity = open(access())
        intoTheBrowser()
        press(usb.label, Key.DirectionCenter)
        await("the USB listing") { shown(named("big.srt")) }
        panelTakesKeys()
        rule.onNodeWithText(named("big.srt")).assertExists()
        rule.onAllNodesWithText(L.tracksBrowseTooBig, substring = true).onFirst().assertExists()
        press(named("Shows"), Key.DirectionDown)
        press(named("Zed"), Key.DirectionDown)
        rule.onNodeWithText(named("big.srt")).assertIsFocused()
        press(named("big.srt"), Key.DirectionCenter)
        idle()
        assertNull(activity.loaded)
        assertTrue(TrackPickerFragment.isOpen(activity.supportFragmentManager))
    }

    @Test
    fun `a folder with nothing in it says so and the remote rests on Close`() {
        open(access())
        intoTheBrowser()
        press(usb.label, Key.DirectionCenter)
        await("the USB listing") { shown(named("Zed")) }
        panelTakesKeys()
        press(named("Shows"), Key.DirectionDown)
        press(named("Zed"), Key.DirectionCenter)
        await("the empty folder") { shown(L.tracksBrowseEmpty) }
        panelTakesKeys()
        rule.onNodeWithText(L.commonClose).assertIsFocused()
        back()
        await("the drive again") { shown(named("Zed")) }
        panelTakesKeys()
        // Back from the empty folder lands on the folder it was.
        rule.onNodeWithText(named("Zed")).assertIsFocused()
    }

    @Test
    fun `a folder that cannot be read says so, offers Try again, and reads it again`() {
        val fs = disk()
        fs.folders["${usb.path}/Zed"] = emptyList()
        fs.unreadable += "${usb.path}/Zed"
        open(access(fs))
        intoTheBrowser()
        press(usb.label, Key.DirectionCenter)
        await("the USB listing") { shown(named("Zed")) }
        panelTakesKeys()
        press(named("Shows"), Key.DirectionDown)
        press(named("Zed"), Key.DirectionCenter)
        await("the unreadable folder") { shown(L.tracksBrowseUnreadable) }
        panelTakesKeys()
        rule.onNodeWithText(L.commonTryAgain).assertIsFocused()
        val before = fs.listCalls
        // The drive comes back; Try again reads it.
        fs.unreadable.clear()
        fs.folder("${usb.path}/Zed", file("back.srt"))
        press(L.commonTryAgain, Key.DirectionCenter)
        await("the folder read again") { shown(named("back.srt")) }
        assertTrue(fs.listCalls > before)
    }

    @Test
    fun `a device that needs the permission asks only when Allow is pressed, then lists`() {
        val fake = access().also {
            it.access = StorageRoots.Access(granted = false, askable = true, limited = false)
        }
        open(fake)
        intoTheBrowser()
        // Nothing was asked for by opening; the line that asks has the remote, with its words under it.
        assertEquals(0, fake.requests)
        rule.onNodeWithText(L.tracksBrowseAllow).assertIsFocused()
        rule.onNodeWithText(L.tracksBrowseNeedsAccess).assertExists()
        press(L.tracksBrowseAllow, Key.DirectionCenter)
        idle()
        assertEquals(1, fake.requests)
        assertFalse(shown(L.tracksBrowseAllow))
        rule.onNodeWithText(usb.label).assertExists()
    }

    @Test
    fun `a refused permission says where to turn it on and keeps the line`() {
        val fake = access().also {
            it.access = StorageRoots.Access(granted = false, askable = true, limited = false)
            it.grantOnRequest = false
        }
        open(fake)
        intoTheBrowser()
        press(L.tracksBrowseAllow, Key.DirectionCenter)
        idle()
        rule.onNodeWithText(L.tracksBrowseDenied).assertExists()
        rule.onNodeWithText(L.tracksBrowseAllow).assertExists()
    }

    @Test
    fun `from Android 11 the browser says what it may not see and offers the system picker where there is one`() {
        val fake = access().also {
            it.access = StorageRoots.Access(granted = true, askable = false, limited = true)
        }
        val activity = open(fake, picker = true)
        intoTheBrowser()
        rule.onNodeWithText(L.tracksBrowseLimited).assertExists()
        // The system picker line is the last of the volumes; OK on it opens the picker and closes the browser.
        press(usb.label, Key.DirectionDown)
        press(app.label, Key.DirectionDown)
        rule.onNodeWithText(L.playerLoadSubtitleFile).assertIsFocused()
        press(L.playerLoadSubtitleFile, Key.DirectionCenter)
        idle()
        assertTrue(activity.systemPickerOpened)
    }

    @Test
    fun `Browse files sits next to Load a file where the system picker exists, and alone where it does not`() {
        open(access(), picker = true)
        rule.onNodeWithText(L.tracksBrowseFiles).assertExists()
        rule.onNodeWithText(L.playerLoadSubtitleFile).assertExists()
    }

    @Test
    fun `without the system picker only Browse files is offered`() {
        open(access(), picker = false)
        rule.onNodeWithText(L.tracksBrowseFiles).assertExists()
        assertFalse(shown(L.playerLoadSubtitleFile))
    }

    @Test
    fun `a host without the browser, a phone, has no Browse files line`() {
        open(null)
        assertFalse(shown(L.tracksBrowseFiles))
        rule.onNodeWithText("English").assertExists()
    }

    @Test
    fun `opened straight on the browser, Back from the volumes closes the picker`() {
        val activity = open(access(), files = true)
        rule.onNodeWithText(usb.label).assertIsFocused()
        back()
        idle()
        assertFalse(TrackPickerFragment.isOpen(activity.supportFragmentManager))
    }

    @Test
    fun `a folder of five thousand entries composes a screenful and the remote still walks it`() {
        val fs = disk()
        val entries = ArrayList<com.tmplayer.player.browse.RawEntry>()
        for (i in 1..4_000) entries += file("Show.S01E%04d.srt".format(i))
        for (i in 1..1_000) entries += dir("folder%04d".format(i))
        fs.folder("${usb.path}/Zed", *entries.toTypedArray())
        open(access(fs))
        intoTheBrowser()
        press(usb.label, Key.DirectionCenter)
        await("the USB listing") { shown(named("Zed")) }
        panelTakesKeys()
        press(named("Shows"), Key.DirectionDown)
        press(named("Zed"), Key.DirectionCenter)
        await("the big folder") { shown(named("folder0001")) }
        panelTakesKeys()
        rule.onNodeWithText(named("folder0001")).assertIsFocused()
        val composed = rule.onAllNodesWithText(".srt", substring = true).fetchSemanticsNodes().size +
            rule.onAllNodesWithText("folder", substring = true).fetchSemanticsNodes().size
        assertTrue("composed $composed of 5000", composed in 1..120)
        press(named("folder0001"), Key.DirectionDown)
        rule.onNodeWithText(named("folder0002")).assertIsFocused()
    }
}
