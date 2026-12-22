package com.tmplayer.player

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.PlayAll
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.LocalChoicePageHost
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * A press against each Default player setting (TG-F): the player is opened or asked for, or the
 * press goes on into TMPlayer's player with the reason waiting for it, or a window says it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ExternalPlayRouterTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val settings get() = SettingsStore(context)
    private val launched = mutableListOf<Intent>()
    private val vlc = PlayerChoice.App("org.videolan.vlc", "org.videolan.vlc.Video")

    private fun item(message: Long = 2L, chat: Long = 1L, name: String = "video.mkv") = MediaItem(
        chatId = chat,
        messageId = message,
        fileId = 7,
        title = "Video",
        sizeBytes = 6L * GB,
        durationSec = 600,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = name,
    )

    private val defaults = Triple(ExternalPlayRouter.lookup, ExternalPlayRouter.freeBytes, ExternalPlayRouter.makeRoom)
    private val defaultStream = ExternalPlayRouter.openStream

    @Before
    fun setUp() {
        ExternalPlayRouter.reset()
        val pm = shadowOf(context.packageManager)
        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = vlc.packageName
                name = vlc.className
                exported = true
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = vlc.packageName }
            }
            nonLocalizedLabel = "VLC"
        }
        pm.addResolveInfoForIntent(InstalledPlayers.probe(InstalledPlayers.FILE_ADDRESS), info)
        pm.addResolveInfoForIntent(InstalledPlayers.probe(InstalledPlayers.STREAM_ADDRESS), info)
        ExternalPlayRouter.lookup = { chat, message -> MessageLookup.Found(item(message, chat)) }
        ExternalPlayRouter.freeBytes = { 100L * GB }
        ExternalPlayRouter.makeRoom = { _, _, _ -> }
        ExternalPlayRouter.openStream = { _, _, _, _, _ -> "http://127.0.0.1:1/video" }
        ExternalPlayRouter.launcher = { launched += it }
        use(vlc)
    }

    @After
    fun tearDown() {
        ExternalPlayRouter.lookup = defaults.first
        ExternalPlayRouter.freeBytes = defaults.second
        ExternalPlayRouter.makeRoom = defaults.third
        ExternalPlayRouter.openStream = defaultStream
        ExternalPlayRouter.launcher = null
        ExternalPlayRouter.playBuiltIn = null
        ExternalPlayRouter.reset()
        FormFactor.override(false)
    }

    private fun use(choice: PlayerChoice) = runBlocking { settings.setDefaultPlayer(choice) }

    private fun press(item: MediaItem = item()) = runBlocking { ExternalPlayRouter.take(context, settings, item, "Chat") }

    private fun note(item: MediaItem = item()) = ExternalPlayRouter.takeNote(item.chatId, item.messageId)

    @Test
    fun `built in plays with no word, one player opens it, ask asks`() {
        use(PlayerChoice.TmPlayer)
        assertFalse(press())
        assertNull(note())
        use(vlc)
        assertTrue(press())
        assertEquals(vlc.packageName, launched.single().component?.packageName)
        use(PlayerChoice.Ask)
        assertTrue(press())
        assertNotNull(ExternalPlayRouter.chooser.value)
        assertEquals(1, launched.size)
    }

    @Test
    fun `an uninstalled player asks again and says which`() {
        use(PlayerChoice.App("is.xyz.mpv", "is.xyz.mpv.MPVActivity"))
        assertTrue(press())
        assertEquals("is.xyz.mpv", ExternalPlayRouter.chooser.value?.gone?.packageName)
    }

    @Test
    fun `a failed hand over plays on in this press and the next press asks the player again`() {
        ExternalPlayRouter.launcher = { launched += it; throw android.content.ActivityNotFoundException() }
        assertFalse(press())
        assertEquals(L.externalNotHanded(app = "VLC"), note())
        assertNull(note())
        assertFalse(press())
        assertEquals(2, launched.size)
    }

    @Test
    fun `a restricted chat never leaves, and is said once per chat`() {
        ExternalPlayRouter.lookup = { chat, message -> MessageLookup.Found(item(message, chat).copy(canBeSaved = false)) }
        for (choice in listOf(vlc, PlayerChoice.Ask)) {
            use(choice)
            assertFalse(press())
        }
        assertNull(ExternalPlayRouter.chooser.value)
        assertTrue(launched.isEmpty())
        ExternalPlayRouter.reset()
        assertFalse(press())
        assertEquals(L.externalProtected, note())
        assertFalse(press(item(message = 3L)))
        assertNull(note(item(message = 3L)))
        assertFalse(press(item(chat = 9L)))
        assertEquals(L.externalProtected, note(item(chat = 9L)))
    }

    @Test
    fun `no answer from Telegram is tried twice and said as that`() {
        var asked = 0
        ExternalPlayRouter.lookup = { _, _ -> asked++; MessageLookup.Unreachable }
        assertFalse(press())
        assertEquals(2, asked)
        assertEquals(L.externalNotChecked, note())
        assertTrue(launched.isEmpty())
    }

    @Test
    fun `no room is a window, not a passing line, and freeing the watched video is tried first`() {
        ExternalPlayRouter.freeBytes = { GB }
        assertTrue(press())
        assertNotNull(ExternalPlayRouter.noRoom.value)
        assertTrue(launched.isEmpty())
        var free = GB
        ExternalPlayRouter.freeBytes = { free }
        ExternalPlayRouter.makeRoom = { _, _, _ -> free = 3L * GB }
        assertTrue(press(item(message = 3L)))
        assertEquals(1, launched.size)
    }

    @Test
    fun `play in TMPlayer from the window plays once and the choice is asked again after`() {
        ExternalPlayRouter.freeBytes = { GB }
        var played = 0
        ExternalPlayRouter.playBuiltIn = { item, chat -> played++; assertFalse(press(item)) }
        press()
        ExternalPlayRouter.playHereFromNoRoom()
        assertEquals(1, played)
        assertNull(ExternalPlayRouter.noRoom.value)
        assertTrue(press())
        assertNotNull(ExternalPlayRouter.noRoom.value)
    }

    @Test
    fun `archives, cut videos and Play all stay here and say why`() {
        assertFalse(press(item(name = "video.rar")))
        assertEquals(L.externalArchive, note())
        assertFalse(press(item(name = "video.mkv.001")))
        assertEquals(L.externalCannotHand, note())
        PlayAll.arm(PlayAll.Request(1L, 2L, PlayAll.Mode.Chat))
        assertFalse(press())
        assertEquals(L.externalPlayAll, note())
        assertNotNull(PlayAll.take(1L, 2L))
        assertTrue(launched.isEmpty())
    }

    private fun windowHoldsFocus(tv: Boolean) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                // The sheet as a page of the test's own window: a dialog's window has no focus here.
                CompositionLocalProvider(LocalChoicePageHost provides { page -> Column { page.content(this) } }) {
                    PlayHereSheet("Not enough room", "Words", {}, {})
                }
            }
        }
        // Out of touch mode with the window focused, as a television's remote leaves it.
        val viewRoot = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "ensureTouchMode", ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        ReflectionHelpers.callInstanceMethod<Any>(viewRoot, "windowFocusChanged", ClassParameter.from(Boolean::class.javaPrimitiveType, true))
        rule.waitForIdle()
        rule.onNodeWithText(L.externalPlayInTmplayer).assertIsFocused()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television's room window holds the remote on Play in TMPlayer`() = windowHoldsFocus(tv = true)

    private companion object {
        const val GB = 1024L * 1024 * 1024
    }
}
