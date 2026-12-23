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
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.ChatGate
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GoneReason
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

    private fun install(app: PlayerChoice.App, label: String) {
        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = app.packageName
                name = app.className
                exported = true
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = app.packageName }
            }
            nonLocalizedLabel = label
        }
        val pm = shadowOf(context.packageManager)
        pm.addResolveInfoForIntent(InstalledPlayers.probe(InstalledPlayers.FILE_ADDRESS), info)
        pm.addResolveInfoForIntent(InstalledPlayers.probe(InstalledPlayers.STREAM_ADDRESS), info)
    }

    @Test
    fun `Nova chosen as the default opens Nova, and ask lists it`() {
        val nova = PlayerChoice.App("org.courville.nova", "com.archos.mediacenter.video.player.PlayerActivity")
        install(nova, "Video")
        use(nova)
        assertTrue(press())
        assertEquals(nova.className, launched.single().component?.className)
        use(PlayerChoice.Ask)
        assertTrue(press())
        assertTrue(ExternalPlayRouter.chooser.value!!.apps.any { it.app.packageName == nova.packageName })
    }

    @Test
    fun `no player installed plays here and says so, whatever was chosen`() {
        val pm = shadowOf(context.packageManager)
        for (address in listOf(InstalledPlayers.FILE_ADDRESS, InstalledPlayers.STREAM_ADDRESS)) {
            pm.setResolveInfosForIntent(InstalledPlayers.probe(address), emptyList())
        }
        for (choice in listOf(vlc, PlayerChoice.Ask)) {
            use(choice)
            assertFalse(press())
            assertEquals(L.externalNoApps, note())
        }
        assertNull(ExternalPlayRouter.chooser.value)
        assertTrue(launched.isEmpty())
    }

    @Test
    fun `the kids lock keeps every choice here and says so on every press`() {
        ChatGate.set(setOf(1L))
        try {
            assertFalse(press())
            assertEquals(L.externalKidsLock, note())
            assertFalse(press())
            assertEquals(L.externalKidsLock, note())
            assertTrue(launched.isEmpty())
        } finally {
            ChatGate.set(null)
        }
    }

    @Test
    fun `the menu's open in another app asks and never starts TMPlayer's player`() {
        fun menu() = runBlocking { ExternalPlayRouter.take(context, settings, item(), "Chat", forceAsk = true) }
        use(PlayerChoice.TmPlayer)
        assertTrue(menu())
        assertNotNull(ExternalPlayRouter.chooser.value)
        ExternalPlayRouter.reset()
        ExternalPlayRouter.lookup = { chat, message -> MessageLookup.Found(item(message, chat).copy(canBeSaved = false)) }
        assertTrue(menu())
        assertNull(ExternalPlayRouter.chooser.value)
        assertNull(note())
    }

    /** [ExternalPlayRouter.chosen] works off the test's thread. */
    private fun answer(choice: PlayerChoice, done: () -> Boolean) {
        ExternalPlayRouter.chosen(context, settings, requireNotNull(ExternalPlayRouter.chooser.value), choice, always = false)
        rule.waitUntil(5_000) { done() }
    }

    @Test
    fun `ask every time opens the picked player once and asks again`() {
        use(PlayerChoice.Ask)
        assertTrue(press())
        answer(vlc) { launched.size == 1 }
        assertEquals(PlayerChoice.Ask, runBlocking { settings.defaultPlayerNow() })
        assertTrue(press())
        assertNotNull(ExternalPlayRouter.chooser.value)
    }

    @Test
    fun `picking TMPlayer in the chooser, or a player that will not open, plays here`() {
        use(PlayerChoice.Ask)
        var played = 0
        ExternalPlayRouter.playBuiltIn = { item, _ -> played++; assertFalse(press(item)) }
        press()
        answer(PlayerChoice.TmPlayer) { played == 1 }
        ExternalPlayRouter.launcher = { throw android.content.ActivityNotFoundException() }
        assertTrue(press())
        answer(vlc) { played == 2 }
    }

    @Test
    fun `a video deleted from its chat plays here with no word about Telegram`() {
        ExternalPlayRouter.lookup = { _, _ -> MessageLookup.Gone(GoneReason.Deleted) }
        assertFalse(press())
        assertNull(note())
        assertTrue(launched.isEmpty())
    }

    @Test
    fun `a Play next tap is played at once, or waits for the shell and then asks`() {
        use(PlayerChoice.TmPlayer)
        assertFalse(runBlocking { ExternalPlayRouter.homeTap(settings, item(), "Chat") })
        assertNull(ExternalPlayRouter.asked.value)
        use(PlayerChoice.Ask)
        assertTrue(runBlocking { ExternalPlayRouter.homeTap(settings, item(), "Chat") })
        val waiting = requireNotNull(ExternalPlayRouter.asked.value)
        assertTrue(runBlocking { ExternalPlayRouter.mayStillPlay(settings, waiting) })
        assertTrue(press(waiting.item))
        assertNotNull(ExternalPlayRouter.chooser.value)
    }

    @Test
    fun `a home press that is old, another profile's or locked out is not played`() {
        fun may(press: ExternalPlayRouter.HomePress) = runBlocking { ExternalPlayRouter.mayStillPlay(settings, press) }
        val fresh = ExternalPlayRouter.HomePress(item(), "Chat")
        assertTrue(may(fresh))
        assertFalse(may(fresh.copy(at = fresh.at - 60_000)))
        assertFalse(may(fresh.copy(owner = AccountStamp(-1, "other"))))
        ChatGate.set(setOf(99L))
        try {
            assertFalse(may(fresh))
        } finally {
            ChatGate.set(null)
        }
    }

    @Test
    fun `a cast says why the other player is not used, without the player becoming ready`() {
        val here = java.io.File("src/main/java/com/tmplayer/player/PlayerActivity.kt")
        val source = (if (here.exists()) here else java.io.File("app/${here.path}")).readText()
        val unprepared = source.substringAfter("if (cast?.connected != true && cast?.casting != true) {\n                built.prepare()")
            .substringBefore("player = exo")
        assertTrue("} else {" in unprepared && "ExternalPlayRouter.takeNote(chatId, messageId)" in unprepared)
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

    @Test
    fun `play in TMPlayer survives a slow look up, but not a press on another video`() {
        ExternalPlayRouter.bypassNext(item())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(20))
        assertFalse(press())
        assertTrue(launched.isEmpty())
        ExternalPlayRouter.bypassNext(item())
        assertTrue(press(item(message = 3L)))
        assertTrue(press())
        assertEquals(2, launched.size)
    }

    /** A video sent as a file has no length, and MX Player may answer with none either. */
    @Test
    fun `finished in the other app with no length leaves no place to resume`() {
        val video = item().copy(durationSec = 0)
        runBlocking { settings.saveResumePosition(video.chatId, video.messageId, 60_000L, 600_000L) }
        assertTrue(press(video))
        ExternalPlayRouter.onResult(context, settings, Intent().putExtra("end_by", "playback_completion"))
        rule.waitUntil(5_000) { runBlocking { settings.resumeRecord(video.chatId, video.messageId) == null } }
    }

    @Test
    fun `play in TMPlayer holds for whichever copy plays, once`() {
        val other = item(message = 3L)
        val shown = item().copy(versions = listOf(item(), other))
        ExternalPlayRouter.bypassNext(shown)
        assertFalse(press(other))
        assertTrue(press(other))
        assertTrue(press())
        assertEquals(2, launched.size)
    }
}
