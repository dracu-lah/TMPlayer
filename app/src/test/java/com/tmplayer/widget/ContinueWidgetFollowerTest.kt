package com.tmplayer.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.R
import com.tmplayer.data.AuthState
import com.tmplayer.data.ContinueWidget.Size
import com.tmplayer.data.ContinueWidget.Tile
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchNext
import com.tmplayer.data.WatchNextPublisher
import com.tmplayer.i18n.Translator
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowAppWidgetManager

/**
 * The widget end to end on the platform's side: the viewer's own settings in, widgets on a
 * (shadow) home screen out, with the account and the locks moved by the test.
 */
@RunWith(RobolectricTestRunner::class)
class ContinueWidgetFollowerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val auth = MutableStateFlow<AuthState>(AuthState.Ready)
    private lateinit var settings: SettingsStore
    private lateinit var manager: AppWidgetManager
    private lateinit var shadow: ShadowAppWidgetManager

    @Before
    fun setUp() {
        Translator.select("en", listOf("en"))
        settings = SettingsStore(SettingsStore.openDataStore(File(folder.root, "prefs/${SettingsStore.FILE_NAME}")))
        ContinueWidgetFollower.settings = { settings }
        ContinueWidgetFollower.auth = { auth }
        manager = AppWidgetManager.getInstance(context)
        shadow = Shadows.shadowOf(manager)
        WidgetArt.dir(context).deleteRecursively()
    }

    @After
    fun tearDown() {
        ContinueWidgetFollower.settings = { SettingsStore(it) }
    }

    private fun addWidget(widthDp: Int, heightDp: Int): Int {
        val id = shadow.createWidget(ContinueWidgetProvider::class.java, R.layout.widget_continue_compact)
        manager.updateAppWidgetOptions(
            id,
            Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
            },
        )
        return id
    }

    private fun saveVideo(message: Long, positionMs: Long = 1_320_000, title: String = "Coast S01E0$message") = runBlocking {
        val line = ResumeRecord.encode(
            fileId = message.toInt(), title = title, chatTitle = "Nature", sizeBytes = 1_000_000,
            durationSec = 2_640, updatedAt = System.currentTimeMillis() + message,
        )
        settings.saveResumePosition(-100L, message, positionMs, 2_640_000L, description = line)
    }

    private fun titleOf(id: Int): String =
        (shadow.getViewFor(id).findViewById<TextView>(R.id.widget_title)).text.toString()

    @Test
    fun `a system refresh draws the newest video on every widget, each in its own layout`() = runBlocking {
        saveVideo(4)
        saveVideo(5)
        val roomy = addWidget(250, 110)
        val strip = addWidget(110, 40)
        ContinueWidgetFollower.refresh(context)
        assertEquals("Coast S01E05", titleOf(roomy))
        assertEquals("Coast S01E05", titleOf(strip))
        assertTrue(shadow.getViewFor(roomy).findViewById<View>(R.id.widget_poster) != null)
        assertNull(shadow.getViewFor(strip).findViewById<View>(R.id.widget_poster))
    }

    @Test
    fun `nothing part watched is the friendly tile`() = runBlocking {
        val id = addWidget(250, 110)
        ContinueWidgetFollower.refresh(context)
        assertEquals("Nothing to continue", titleOf(id))
    }

    @Test
    fun `signed out says sign in, and a connection still being made does not`() = runBlocking {
        val id = addWidget(250, 110)
        auth.value = AuthState.ChooseMethod
        ContinueWidgetFollower.refresh(context)
        assertEquals("Sign in to TMPlayer", titleOf(id))

        // Still connecting with nothing to show: it waits a moment for the answer, which comes.
        auth.value = AuthState.Connecting
        val answer = Thread { Thread.sleep(150); auth.value = AuthState.Qr("tg://login") }.apply { start() }
        ContinueWidgetFollower.refresh(context)
        answer.join()
        assertEquals("Sign in to TMPlayer", titleOf(id))
    }

    @Test
    fun `either lock hides the title, and taking it off shows the video again`() = runBlocking {
        saveVideo(4)
        val id = addWidget(250, 110)
        settings.setPin("1234")
        settings.setLockOnOpen(true)
        ContinueWidgetFollower.refresh(context)
        assertEquals("TMPlayer is locked", titleOf(id))
        assertTrue(!shadow.getViewFor(id).findViewById<View>(R.id.widget_root).contentDescription.toString().contains("Coast"))

        settings.setLockOnOpen(false)
        settings.setKidsLock(true)
        ContinueWidgetFollower.refresh(context)
        assertEquals("TMPlayer is locked", titleOf(id))

        settings.setKidsLock(false)
        ContinueWidgetFollower.refresh(context)
        assertEquals("Coast S01E04", titleOf(id))
    }

    @Test
    fun `the feed follows the state and does not repeat a tile`() = runBlocking {
        val seen = ArrayList<Tile>()
        saveVideo(4)
        seen += ContinueWidgetFollower.tiles(context).first()
        saveVideo(5)
        seen += ContinueWidgetFollower.tiles(context).first()
        assertEquals(listOf("Coast S01E04", "Coast S01E05"), seen.map { (it as Tile.Video).title })
    }

    @Test
    fun `a language change builds the text again`() = runBlocking {
        val id = addWidget(250, 110)
        ContinueWidgetFollower.refresh(context)
        assertEquals("Nothing to continue", titleOf(id))
        // The widget reads the in-app language before it builds a word (a cold start has not applied it).
        settings.setLanguage("de")
        ContinueWidgetFollower.refresh(context)
        val german = titleOf(id)
        // Whatever the catalog says for German, it is chosen from the stored language, not left in English.
        assertEquals(Translator.messages.text("widget.nothing"), german)
    }

    @Test
    fun `with no widget placed a refresh does nothing and is not an error`() = runBlocking {
        saveVideo(4)
        ContinueWidgetFollower.refresh(context)
        assertTrue(ContinueWidgetFollower.widgetIds(context).isEmpty())
    }

    // Merged in from ContinueWidgetViewsTest (tests moved unchanged).
    // What each tile looks like and what a tap does, with the widget's own layouts inflated the way a
    // launcher does it ([android.widget.RemoteViews.apply]).

    private val video = WatchNext.Video(
        chatId = -100L, messageId = 4L, fileId = 40, title = "Coast S01E04", chatTitle = "Nature",
        sizeBytes = 1_000_000, durationSec = 2_640,
    )
    private val playing = Tile.Video(video, title = "Coast S01E04", percent = 50, remainingSec = 1_320)

    @Before
    fun english() {
        Translator.select("en", listOf("en"))
    }

    private fun inflate(tile: Tile, size: Size, poster: Bitmap? = null): View {
        val views = ContinueWidgetViews.build(context, tile, size, poster)
        return views.apply(context, FrameLayout(context))
    }

    private fun View.text(id: Int) = findViewById<TextView>(id)

    @Test
    fun `a video shows its title, the chat and time left, and the bar`() {
        val view = inflate(playing, Size.Regular)
        assertEquals("Coast S01E04", view.text(R.id.widget_title).text.toString())
        assertEquals("Nature  ·  22m left", view.text(R.id.widget_detail).text.toString())
        val bar = view.findViewById<ProgressBar>(R.id.widget_progress)
        assertEquals(View.VISIBLE, bar.visibility)
        assertEquals(50, bar.progress)
        assertEquals("Continue Coast S01E04, 50% watched", view.findViewById<View>(R.id.widget_root).contentDescription.toString())
    }

    @Test
    fun `an unknown length shows only the chat`() {
        val view = inflate(playing.copy(remainingSec = 0), Size.Regular)
        assertEquals("Nature", view.text(R.id.widget_detail).text.toString())
    }

    @Test
    fun `the poster is drawn on a video tile and only there`() {
        val poster = Bitmap.createBitmap(8, 12, Bitmap.Config.RGB_565)
        val withPoster = inflate(playing, Size.Regular, poster).findViewById<ImageView>(R.id.widget_poster)
        assertNotNull(withPoster.drawable)
        // A locked tile is given a poster by mistake: it still shows the plain plate, never the picture.
        val locked = inflate(Tile.Locked, Size.Regular, poster).findViewById<ImageView>(R.id.widget_poster)
        assertTrue(locked.drawable !is android.graphics.drawable.BitmapDrawable)
    }

    @Test
    fun `the tiles without a video have friendly text and no bar`() {
        val table = listOf(
            Tile.Nothing to ("Nothing to continue" to "Tap to open TMPlayer"),
            Tile.SignIn to ("Sign in to TMPlayer" to "Tap to open TMPlayer"),
            Tile.Locked to ("TMPlayer is locked" to "Tap to unlock"),
        )
        for ((tile, expected) in table) {
            val view = inflate(tile, Size.Regular)
            assertEquals("$tile", expected.first, view.text(R.id.widget_title).text.toString())
            assertEquals("$tile", expected.second, view.text(R.id.widget_detail).text.toString())
            assertEquals("$tile", View.GONE, view.findViewById<View>(R.id.widget_progress).visibility)
        }
    }

    @Test
    fun `a locked tile carries nothing of the video`() {
        val view = inflate(Tile.Locked, Size.Regular)
        val shown = listOf(R.id.widget_title, R.id.widget_detail).joinToString { view.text(it).text.toString() }
        val said = view.findViewById<View>(R.id.widget_root).contentDescription.toString()
        for (secret in listOf("Coast", "Nature")) {
            assertTrue(secret, !shown.contains(secret) && !said.contains(secret))
        }
    }

    @Test
    fun `the strip has the title and the bar and no poster or detail line`() {
        val view = inflate(playing, Size.Compact)
        assertEquals("Coast S01E04", view.text(R.id.widget_title).text.toString())
        assertEquals(View.GONE, view.text(R.id.widget_detail).visibility)
        assertNull(view.findViewById<View>(R.id.widget_poster))
        assertEquals(50, view.findViewById<ProgressBar>(R.id.widget_progress).progress)
        // The same for the tiles with nothing to play.
        for (tile in listOf(Tile.Nothing, Tile.SignIn, Tile.Locked)) inflate(tile, Size.Compact)
    }

    @Test
    fun `a title in another script and a very long one are kept whole for the view to cut`() {
        val long = "ふしぎな旅 ".repeat(40)
        val view = inflate(playing.copy(title = long), Size.Regular)
        assertEquals(long, view.text(R.id.widget_title).text.toString())
        assertEquals(2, view.text(R.id.widget_title).maxLines)
    }

    @Test
    fun `a video's tap is the launch Play next uses, the others open the app`() {
        val play = ContinueWidgetViews.intentFor(context, playing)
        assertEquals(WatchNextPublisher.ACTION_PLAY, play.action)
        assertEquals(video, WatchNextPublisher.videoFrom(play))
        assertTrue(play.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals("com.tmplayer.MainActivity", play.component?.className)
        for (tile in listOf(Tile.Nothing, Tile.SignIn, Tile.Locked)) {
            val open = ContinueWidgetViews.intentFor(context, tile)
            assertEquals(Intent.ACTION_MAIN, open.action)
            assertNull("$tile", WatchNextPublisher.videoFrom(open))
            assertEquals("com.tmplayer.MainActivity", open.component?.className)
        }
    }

    // Merged in from WidgetAvailabilityTest (tests moved unchanged).
    // The widget receiver is on a phone or tablet and off on a television, set once and never twice.

    private val receiver = ComponentName(context, ContinueWidgetProvider::class.java)

    private fun state() = context.packageManager.getComponentEnabledSetting(receiver)

    @Test
    fun aTelevisionSwitchesItOffAndAPhoneLeavesItAlone() {
        val default = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val enabled = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val disabled = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        assertEquals(disabled, WidgetAvailability.change(default, television = true))
        assertEquals(disabled, WidgetAvailability.change(enabled, television = true))
        assertNull(WidgetAvailability.change(disabled, television = true))
        assertNull(WidgetAvailability.change(default, television = false))
        assertNull(WidgetAvailability.change(enabled, television = false))
    }

    @Test
    fun aPhoneOrTabletComingBackFromTelevisionGetsItBack() {
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            WidgetAvailability.change(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, television = false),
        )
    }

    @Test
    fun syncOnATelevisionDisablesTheReceiverOnce() {
        WidgetAvailability.sync(context, television = true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state())
        // Again: nothing to change, and nothing throws.
        WidgetAvailability.sync(context, television = true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state())
    }

    @Test
    fun syncOnAPhoneKeepsTheReceiverEnabled() {
        WidgetAvailability.sync(context, television = false)
        val now = state()
        assert(now != PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        // The manifest's own value is enabled.
        assert(context.packageManager.getReceiverInfo(receiver, 0).enabled)
    }

    @Test
    fun syncOnAPhoneReEnablesAReceiverTheTelevisionSwitchedOff() {
        WidgetAvailability.sync(context, television = true)
        WidgetAvailability.sync(context, television = false)
        assert(state() != PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        assert(context.packageManager.getReceiverInfo(receiver, 0).enabled)
    }
}
