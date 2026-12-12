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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmplayer.ui.components.LocalBottomChrome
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

    /**
     * The floating bar stays where it is, at its one size, however far the list under it is pushed
     * (user, 2026-12-12, as Telegram's): it used to slide away on a push up and come back after a
     * second of rest.
     */
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `the bar stays put while the list under it is pushed`() {
        FormFactor.override(false)
        val list = androidx.compose.foundation.lazy.LazyListState()
        rule.setContent {
            TMPlayerTheme {
                TouchNavHost(nav, TouchChrome(), "chats") {
                    CompositionLocalProvider(LocalTouchPageKey provides "chats") {
                        TouchPage(TouchPageSpec(current = TouchDestination.Chats))
                        LazyColumn(Modifier.fillMaxSize().testTag("list"), state = list) {
                            items(80) { Text("Row $it", Modifier.padding(16.dp)) }
                        }
                    }
                }
            }
        }
        val before = rule.onNodeWithTag(BAR_PILL_TAG).fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("list").performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f) }
        rule.waitForIdle()
        assertTrue("the list moved", list.firstVisibleItemIndex > 0)
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag(BAR_PILL_TAG).assertIsDisplayed()
        assertEquals("not moved, not shrunk", before, rule.onNodeWithTag(BAR_PILL_TAG).fetchSemanticsNode().boundsInRoot)
        // And a pull back down leaves it where it is too.
        rule.onNodeWithTag("list").performTouchInput { swipeDown(startY = top + 10f, endY = bottom - 10f) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200)
        assertEquals("not moved by a pull down", before, rule.onNodeWithTag(BAR_PILL_TAG).fetchSemanticsNode().boundsInRoot)
    }

    /** The window's navigation bar, [dp] tall, handed to the composition as the system would. */
    private fun navigationBar(dp: Int) {
        val px = (dp * rule.activity.resources.displayMetrics.density).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .build()
        fun walk(view: View) {
            if (view.javaClass.name.contains("AndroidComposeView")) ViewCompat.dispatchApplyWindowInsets(view, insets)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(rule.activity.window.decorView)
        rule.waitForIdle()
    }

    /**
     * The bar sits [BAR_MARGIN] over the navigation bar whatever its height, and the page keeps
     * room for both, so its last row clears the bar: a gesture line (24 dp) and three buttons (48 dp).
     */
    private fun clearsTheNavigationBar(navigation: Int) {
        FormFactor.override(false)
        var room = 0.dp
        rule.setContent {
            TMPlayerTheme {
                TouchNavHost(nav, TouchChrome(), "chats") {
                    CompositionLocalProvider(LocalTouchPageKey provides "chats") {
                        TouchPage(TouchPageSpec(current = TouchDestination.Chats))
                        room = LocalBottomChrome.current
                        Box(Modifier.fillMaxSize().testTag("page"))
                    }
                }
            }
        }
        navigationBar(navigation)
        val density = rule.activity.resources.displayMetrics.density
        val window = rule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot.bottom
        val pill = rule.onNodeWithTag(BAR_PILL_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals("the bar's foot", window - (navigation + BAR_MARGIN.value) * density, pill.bottom, 1f)
        assertEquals("the page's room", navigation.dp + touchShellClearance(withActions = false), room)
        assertTrue("the room reaches over the bar", window - room.value * density <= pill.top + 0.5f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `over a gesture line the bar and the page's room sit 24 dp up`() = clearsTheNavigationBar(24)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun `over three buttons the bar and the page's room sit 48 dp up`() = clearsTheNavigationBar(48)
}
