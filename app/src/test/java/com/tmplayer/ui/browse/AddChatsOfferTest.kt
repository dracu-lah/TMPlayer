package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedFolder
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SyncChats
import com.tmplayer.data.SyncFolder
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The row that offers another device's choice of chats (EG2-2): drawn on a phone and a television at
 * a normal and a large font, a press ticks what this account still has and turns sync on, and on a
 * television it takes the remote only when it was there before the list.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddChatsOfferTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    // A test that idles for ever ends the run with its stack, never hangs it. JUnit's Timeout rule
    // cannot: it moves the test off the main looper, and a busy loop ignores an interrupt.
    @get:Rule
    val watchdog = TestRule { base, description ->
        object : Statement() {
            override fun evaluate() {
                val test = Thread.currentThread()
                val timer = java.util.Timer(true)
                timer.schedule(
                    object : java.util.TimerTask() {
                        override fun run() {
                            System.err.println("$description hung:\n" + test.stackTrace.joinToString("\n"))
                            Runtime.getRuntime().halt(1)
                        }
                    },
                    HUNG_MS,
                )
                try {
                    base.evaluate()
                } finally {
                    timer.cancel()
                }
            }
        }
    }

    private val opened = mutableListOf<ActivityController<ComponentActivity>>()

    @After
    fun tearDown() {
        // A screen left up with a spinner keeps drawing into the next test, whose clock never settles.
        opened.forEach { it.pause().stop().destroy() }
        opened.clear()
        FormFactor.override(false)
        FolderBooks.clear()
        idle()
    }

    private companion object {
        const val HUNG_MS = 180_000L
    }

    private fun chat(id: Long, title: String) =
        ChatSummary(id, title, miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    private val chats = listOf(chat(1, "Harbour Notes"), chat(2, "Garden Diary"), chat(3, "Kitchen Table"))

    /** Chat 9 has been left since. */
    private val offer = SyncChats(false, listOf(1L, 3L, 9L), at = 5L, device = "Pixel 8", folders = listOf(SyncFolder(4, "Trips")))

    private var syncTurnedOn = 0
    private val written = mutableListOf<AddedChoice>()

    private fun model(found: CompletableDeferred<SyncChats?>) = AddChatsViewModel(
        write = {},
        peek = { found.await() },
        syncOn = { syncTurnedOn++ },
        writeChoice = { written += it },
    )

    @Before
    fun folders() {
        FolderBooks.update(Accounts.stamp) { FolderBook(listOf(BookFolder(ChatFolderSummary(4, "Trips", "Custom", -1))), 7L) }
    }

    private fun open(model: AddChatsViewModel, tv: Boolean, font: Float = 1f, required: Boolean = true, complete: Boolean = true): ComponentActivity {
        // A list still loading spins for ever: frames come only as idle() moves the clock, or idling never ends.
        if (!complete) {
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        }
        FormFactor.override(tv)
        if (tv) androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        opened += controller
        val activity = controller.get()
        activity.window.decorView.dispatchWindowFocusChanged(true)
        activity.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, font)) {
                TmMaterialTheme(dark = true) {
                    AddChatsScreen(
                        chats = chats, listComplete = complete, starred = emptySet(), model = model,
                        onClose = {}, required = required,
                    )
                }
            }
        }
        idle()
        return activity
    }

    private fun found(value: SyncChats? = offer) = CompletableDeferred(value)

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `phone, a press ticks the chats still here, keeps the folders and turns sync on`() {
        val model = model(found())
        val activity = open(model, tv = false)
        save("add-chats-offer-phone.png", activity)
        assertTrue(node(activity, "Use the 2 chats from Pixel 8") != null)
        node(activity, "Use the 2 chats from Pixel 8")!!.config[SemanticsActions.OnClick].action!!.invoke()
        idle()
        assertEquals("the fresh start's Saved Messages tick gives way", setOf(1L, 3L), model.state.value.ticked)
        assertEquals(1, syncTurnedOn)
        assertTrue("the row goes", node(activity, "Use the 2 chats from Pixel 8") == null)
        assertTrue("nothing is written before Done", written.isEmpty())
        model.done(chats)
        idle()
        assertEquals(listOf(AddedFolder(4, "Trips", account = 7L)), written.single().folders)
        assertEquals(listOf(1L, 3L), written.single().chats.map { it.id })
        model.stop()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `phone at a large font`() {
        val model = model(found())
        val activity = open(model, tv = false, font = 1.3f)
        save("add-chats-offer-phone-font13.png", activity)
        assertTrue(node(activity, "Use the 2 chats from Pixel 8") != null)
        model.stop()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-port-night-xhdpi")
    fun `no file, an empty choice, or the picker from Settings offers nothing`() {
        for ((value, required) in listOf(null to true, SyncChats(false, emptyList(), 1L) to true, offer to false)) {
            val model = model(found(value))
            val activity = open(model, tv = false, required = required)
            assertTrue("$value $required", node(activity, "Turns sync", part = true) == null && node(activity, "Pixel 8", part = true) == null)
            model.stop()
        }
        assertEquals(0, syncTurnedOn)
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television, a row there before the list takes the remote`() {
        val model = model(found())
        val activity = open(model, tv = true)
        save("add-chats-offer-tv.png", activity)
        assertTrue(focused(activity).any { "Pixel 8" in it })
        model.stop()
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television, a row that lands late never moves the remote`() {
        val late = CompletableDeferred<SyncChats?>()
        val model = model(late)
        val activity = open(model, tv = true, font = 1.3f)
        val now = SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0))
        idle()
        val before = focused(activity)
        late.complete(offer)
        idle()
        save("add-chats-offer-tv-font13.png", activity)
        assertTrue(node(activity, "Use the 2 chats from Pixel 8") != null)
        assertEquals(before, focused(activity))
        model.stop()
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television, an offer not yet drawn leaves the remote on the list`() {
        val model = model(found())
        val activity = open(model, tv = true, complete = false)
        assertTrue(node(activity, "Pixel 8", part = true) == null)
        assertTrue("the remote stands somewhere", focused(activity).isNotEmpty())
        model.stop()
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `television, the press that removes the row leaves the remote on the list`() {
        for (value in listOf(offer, offer.copy(all = true))) {
            val model = model(found(value))
            val activity = open(model, tv = true)
            val row = nodes(activity).first { n -> words(n).any { "Pixel 8" in it } }
            assertTrue(row.config.getOrNull(SemanticsProperties.Focused) == true)
            row.config[SemanticsActions.OnClick].action!!.invoke()
            idle()
            assertTrue(node(activity, "Pixel 8", part = true) == null)
            assertTrue("$value: the remote stands somewhere", focused(activity).isNotEmpty())
            model.stop()
        }
    }

    private fun idle() = repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }

    private fun nodes(activity: ComponentActivity): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun walk(view: View) {
            if (view is ViewRootForTest) out += view.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        return out
    }

    private fun words(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun node(activity: ComponentActivity, text: String, part: Boolean = false): SemanticsNode? =
        nodes(activity).firstOrNull { n -> words(n).any { if (part) text in it else it == text } }

    private fun focused(activity: ComponentActivity): List<String> =
        nodes(activity).filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.flatMap(::words)

    private fun save(name: String, activity: ComponentActivity) {
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File(System.getenv("TMPLAYER_SHOTS") ?: "build/device-test/review").apply { mkdirs() }
        File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
