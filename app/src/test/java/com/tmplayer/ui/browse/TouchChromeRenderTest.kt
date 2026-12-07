package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.io.File
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.test.junit4.createAndroidComposeRule

/**
 * The phone's floating chrome, composed for real and drawn to PNGs under
 * `build/device-test/review/`: the bar lit on Home, the bar on the Downloads page
 * with its pill of buttons, and a chat's page with its round Back and sticky bar, upright and on
 * its side. Each page's say over the bar is checked as the host reads it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TouchChromeRenderTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private val nav = TouchNav(
        account = null,
        favoriteCount = 3,
        downloadCount = 1,
        updateVersion = null,
        onHome = {}, onChats = {}, onSearch = {}, onSettings = {}, onFavourites = {},
        onDownloads = {}, onHistory = {}, onUpdate = {},
    )

    private fun render(out: String, chrome: TouchChrome, pageKey: String, page: @androidx.compose.runtime.Composable () -> Unit) {
        FormFactor.override(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    TouchNavHost(nav, chrome, pageKey) {
                        CompositionLocalProvider(LocalTouchPageKey provides pageKey) { page() }
                    }
                }
            }
        }
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private fun rows() = @androidx.compose.runtime.Composable {
        LazyColumn(Modifier.fillMaxSize()) {
            items(40) { Text("Row $it", Modifier.padding(16.dp)) }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun chatsLightsItsButton() {
        val chrome = TouchChrome()
        render("chrome-chats.png", chrome, "chats") {
            TouchPage(TouchPageSpec(current = TouchDestination.Chats))
            rows()()
        }
        // Chats is on the bar itself, so its own button is lit.
        assertEquals(TouchDestination.Chats, chrome.specs["chats"]?.current)
        assertEquals("chats", chrome.pageKey)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h891dp-port-night-xhdpi")
    fun germanCaptionsFitTheirButtons() {
        // A long German caption steps down to fit its button rather than being cut.
        com.tmplayer.i18n.Translator.use("de")
        try {
            render("chrome-bar-de.png", TouchChrome(), "settings") {
                TouchPage(TouchPageSpec(current = TouchDestination.Chats))
                rows()()
            }
        } finally {
            com.tmplayer.i18n.Translator.use(com.tmplayer.i18n.Languages.ENGLISH)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-notnight-xhdpi")
    fun downloadsPageLightsItsButtonAndCarriesItsPill() {
        val chrome = TouchChrome()
        render("chrome-profile-page.png", chrome, "downloads") {
            TouchPage(
                TouchPageSpec(current = TouchDestination.Downloads, actions = {
                    com.tmplayer.ui.components.FloatingBarIcon(TmIcons.Checklist, "Select", {})
                }),
            )
            rows()()
        }
        val spec = chrome.specs["downloads"]
        assertNotNull(spec)
        assertEquals(TouchDestination.Downloads, spec!!.current)
        assertNotNull(spec.actions)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun chatPageHasNoBarButItsOwnChrome() {
        val chrome = TouchChrome()
        render("chrome-chat.png", chrome, "media") { chatPage() }
        // A chat says nothing to the bar, so the bar is not there.
        assertNull(chrome.specs["media"])
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun chatPageSideways() {
        render("chrome-chat-land.png", TouchChrome(), "media") { chatPage() }
    }

    // Large screens (U17): the bar over Chats and a chat's own chrome on a tablet and a foldable.
    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun barOnATablet() {
        render("chrome-chats-tablet-land.png", TouchChrome(), "chats") {
            TouchPage(TouchPageSpec(current = TouchDestination.Chats))
            rows()()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun chatPageOnATablet() {
        render("chrome-chat-tablet-land.png", TouchChrome(), "media") { chatPage() }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w673dp-h841dp-port-night-xhdpi")
    fun chatPageOnAFoldable() {
        render("chrome-chat-foldable.png", TouchChrome(), "media") { chatPage() }
    }

    @androidx.compose.runtime.Composable
    private fun chatPage() {
        TouchMediaScaffold(
            chatTitle = "Films",
            chatPhotoFileId = 0,
            chatMiniThumbnail = null,
            isFavorite = true,
            query = "",
            onQuery = {},
            onSubmit = {},
            onBack = {},
            onToggleFavorite = {},
            onRefresh = {},
            onSort = {},
        ) { rows()() }
    }

    // Moved from BarRestTest: same tests, same assertions.
    /**
     * The floating bar returns after one second of the list standing still: every move starts the
     * wait again, a bar that is already out has nothing to wait for, and a pull down shows it at once.
     */

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val bar = BarVisibility()

    private fun push(dy: Float) = rule.runOnIdle {
        bar.connection.onPostScroll(Offset(0f, dy), Offset.Zero, NestedScrollSource.UserInput)
        // A scroll writes its state outside any composition; the app's main looper delivers that to
        // the flow, and the test's paused looper is told to.
        Snapshot.sendApplyNotifications()
    }

    private fun open() {
        rule.setContent { BarRest(bar) }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(50)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `a bar pushed out returns once the list has rested for a second`() {
        open()
        push(-100f)
        rule.mainClock.advanceTimeBy(50)
        assertFalse("pushed past the threshold hides it", bar.shown)
        rule.mainClock.advanceTimeBy(BAR_REST_MS - 200)
        assertFalse("still inside the second", bar.shown)
        rule.mainClock.advanceTimeBy(400)
        assertTrue("a second of rest brings it back", bar.shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `every move starts the wait again`() {
        open()
        push(-100f)
        rule.mainClock.advanceTimeBy(900)
        push(-20f)
        rule.mainClock.advanceTimeBy(900)
        assertFalse("900 ms since the last move", bar.shown)
        push(-20f)
        rule.mainClock.advanceTimeBy(900)
        assertFalse(bar.shown)
        rule.mainClock.advanceTimeBy(300)
        assertTrue(bar.shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `it can be hidden again after it returned, and a pull down shows it at once`() {
        open()
        push(-100f)
        rule.mainClock.advanceTimeBy(BAR_REST_MS + 200)
        assertTrue(bar.shown)
        push(-100f)
        rule.mainClock.advanceTimeBy(50)
        assertFalse("the threshold counts from zero again", bar.shown)
        push(60f)
        rule.mainClock.advanceTimeBy(50)
        assertTrue("a pull down needs no wait", bar.shown)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `a small push never hides it, so the wait has nothing to do`() {
        open()
        rule.mainClock.advanceTimeBy(BAR_REST_MS * 3)
        assertTrue(bar.shown)
        push(-10f)
        rule.mainClock.advanceTimeBy(BAR_REST_MS * 2)
        assertTrue(bar.shown)
    }
}
