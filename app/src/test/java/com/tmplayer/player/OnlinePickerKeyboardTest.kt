package com.tmplayer.player

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.OnlineSubtitles
import com.tmplayer.online.OnlineSubtitlesStore
import com.tmplayer.online.SubtitleCache
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.SUBTITLE_QUERY_TAG
import com.tmplayer.ui.editorActive
import org.junit.After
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** "Search online" on a television: the query and language boxes never raise a keyboard by themselves. */
@OptIn(ExperimentalTestApi::class, UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class OnlinePickerKeyboardTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val dir: File = Files.createTempDirectory("tm-online-keyboard").toFile()

    /** Held until a test lets the answer through. */
    private val answer = CountDownLatch(1)

    private val http = HttpTransport { request: HttpRequest ->
        answer.await(20, TimeUnit.SECONDS)
        if ("/subtitles" in request.url) {
            HttpResponse(
                200,
                body = """{"total_count":1,"data":[{"id":"1","type":"subtitle","attributes":{"language":"en",
                    "release":"Night.Sky.2022.WEB","files":[{"file_id":1,"file_name":"a.srt"}]}}]}""".toByteArray(),
            )
        } else {
            HttpResponse(404)
        }
    }

    @After
    fun tearDown() {
        answer.countDown()
        FormFactor.override(false)
        OnlineSubtitles.current = null
        dir.deleteRecursively()
    }

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    private fun takeKeys(root: Any?) {
        val yes = ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true)
        ReflectionHelpers.callInstanceMethod<Any>(root, "ensureTouchMode", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(root, "windowFocusChanged", yes)
    }

    private fun open() {
        FormFactor.override(true)
        val online = OnlineSubtitles(
            apiKey = "test-key",
            store = OnlineSubtitlesStore(File(dir, "online.properties")),
            cache = SubtitleCache(File(dir, "cache")),
            appVersion = "1.0.0",
            http = http,
        )
        OnlineSubtitles.current = online
        val controller = Robolectric.buildActivity(SubMakerPickerBase.Host::class.java).create()
        val activity = controller.get()
        activity.online = online
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        activity.setContentView(R.layout.activity_player)
        controller.start().resume().visible()
        takeKeys(activity.window.decorView.parent)
        TrackPickerFragment.show(activity.supportFragmentManager, R.id.overlay_container, C.TRACK_TYPE_TEXT, online = true)
        idle()
        ShadowDialog.getLatestDialog()?.window?.decorView?.parent?.let { takeKeys(it) }
        idle()
    }

    private fun focus(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
        node.performSemanticsAction(SemanticsActions.RequestFocus)
        idle()
    }

    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        idle()
    }

    private fun byText(text: String) = rule.onAllNodesWithText(text).onFirst()

    @Test
    fun `the page opens with no keyboard, and walking onto the query box raises none`() {
        answer.countDown()
        open()
        assertFalse(editorActive())
        focus(rule.onNodeWithTag(SUBTITLE_QUERY_TAG))
        rule.onNodeWithTag(SUBTITLE_QUERY_TAG).assertIsFocused()
        assertFalse(editorActive())
    }

    @Test
    fun `choosing a language, and then the same one again, raises no keyboard`() {
        answer.countDown()
        open()
        repeat(2) {
            focus(byText(L.onlineMoreLanguages))
            press(Key.DirectionCenter)
            assertFalse(editorActive())
            val spanish = OnlineSubtitles.languageName("es")
            val found = rule.onAllNodesWithText(spanish)
            focus(found[found.fetchSemanticsNodes().lastIndex])
            press(Key.DirectionCenter)
            assertFalse(editorActive())
            // Back on "More languages", not fallen onto the query box.
            assertFalse(rule.onNodeWithTag(SUBTITLE_QUERY_TAG).fetchSemanticsNode().config[SemanticsProperties.Focused])
        }
    }

    @Test
    fun `results that arrive while the query is typed do not take the remote`() {
        open()
        focus(rule.onNodeWithTag(SUBTITLE_QUERY_TAG))
        press(Key.DirectionCenter)
        assertTrue(editorActive())
        answer.countDown()
        repeat(5) { idle() }
        assertTrue("the answer arrived", rule.onAllNodesWithText("Night.Sky.2022.WEB", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag(SUBTITLE_QUERY_TAG).assertIsFocused()
        assertTrue(editorActive())
    }
}
