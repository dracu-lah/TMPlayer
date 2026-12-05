package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import com.tmplayer.data.FormFactor
import com.tmplayer.player.browse.BrowseRoot
import com.tmplayer.player.browse.FakeBrowseAccess
import com.tmplayer.player.browse.FakeBrowseFs
import com.tmplayer.player.browse.FakeBrowseFs.Companion.dir
import com.tmplayer.player.browse.FakeBrowseFs.Companion.file
import com.tmplayer.player.browse.StorageRoots
import com.tmplayer.player.browse.SubtitleBrowserSheet
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration

/**
 * The subtitle file browser drawn on a 1080p television at 1.3 times the system font, in English,
 * German (long words) and Arabic (right to left, with Arabic file names): the volumes and a folder
 * of files, to `build/device-test/review/browser-*.png` for a look, and checked for the parts a
 * picture cannot be trusted with: no line cut at the font scale, the layout direction really
 * flipped, every name on the page.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleBrowserRenderTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        RuntimeEnvironment.setFontScale(1f)
    }

    private val usb = BrowseRoot("USB drive", "/storage/ABCD-1234", BrowseRoot.Kind.Removable)
    private val app = BrowseRoot("TMPlayer folder", "/storage/emulated/0/Android/data/org.tmplayer/files", BrowseRoot.Kind.App)

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25)) }
        rule.waitForIdle()
    }

    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: String, done: () -> Boolean) {
        repeat(100) {
            idle()
            if (done()) return
            Thread.sleep(20)
        }
        throw AssertionError("never happened: $what")
    }

    private fun save(bitmap: Bitmap, name: String) {
        val file = File("../build/device-test/review/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private fun shot(activity: ComponentActivity, name: String) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        root.draw(canvas)
        canvas.drawColor(0x99000000.toInt())
        requireNotNull(ShadowDialog.getLatestDialog()?.window) { "no dialog up" }.decorView.draw(canvas)
        save(bitmap, name)
    }

    /** Every text on the page whole: laid out in the room it has, nothing cut or clipped. */
    private fun assertNoneCut(label: String) {
        val cut = mutableListOf<String>()
        for (node in rule.onAllNodesWithText("", substring = true).fetchSemanticsNodes()) {
            val layouts = mutableListOf<TextLayoutResult>()
            val _ = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            if (layouts.any { it.hasVisualOverflow }) cut += layouts.first().layoutInput.text.text.take(40)
        }
        assertTrue("$label: cut text $cut", cut.isEmpty())
    }

    private fun named(name: String) = "⁨$name⁩"

    private fun render(tag: String, names: List<String>, expectRtl: Boolean) {
        FormFactor.override(true)
        RuntimeEnvironment.setFontScale(1.3f)
        val fs = FakeBrowseFs().apply {
            folder(usb.path, dir(names[0]), dir(names[1]), *names.drop(2).map { file(it, 52_000) }.toTypedArray(), file("big.srt", 9_000_000))
            folder("${usb.path}/${names[0]}")
            folder("${usb.path}/${names[1]}")
            folder(app.path)
        }
        val access = FakeBrowseAccess(fs, listOf(usb, app), StorageRoots.Access(granted = true, askable = false, limited = true))
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val rtl = activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        assertEquals("layout direction", expectRtl, rtl)
        activity.setContent {
            TMPlayerTheme {
                SubtitleBrowserSheet(browse = access, systemPicker = {}, onLeave = {}, onClose = {}, onPick = {})
            }
        }
        idle()
        shot(activity, "browser-$tag-volumes.png")
        assertNoneCut("$tag volumes")
        rule.onAllNodesWithText(usb.label).onFirst().performClick()
        await("the folder") { shown(named(names[0])) }
        shot(activity, "browser-$tag-folder.png")
        for (name in names.take(2)) assertTrue("$name on the page", shown(named(name)))
        assertNoneCut("$tag folder")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun english() {
        render("en", listOf("Shows", "Films", "Night.Sky.S01E02.1080p.WEB.en.srt", "Night.Sky.S01E02.1080p.WEB.fr.srt", "intro.ass"), expectRtl = false)
    }

    @Test
    @Config(sdk = [35], qualifiers = "de-w960dp-h540dp-land-television-night-xhdpi")
    fun german() {
        render(
            "de",
            listOf("Serien und Filme", "Kinderprogramm", "Untertitel_fuer_die_Aerzteserie_Staffel_eins_Folge_zehn_Deutsch_barrierefrei.srt", "Geschwindigkeitsbegrenzung.de.srt", "Ausfuehrliche_Beschreibung.vtt"),
            expectRtl = false,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "ar-rAE-ldrtl-w960dp-h540dp-land-television-night-xhdpi")
    fun arabicRightToLeft() {
        render(
            "ar",
            listOf("مسلسلات", "أفلام", "المسلسل الممتاز الموسم الأول.ar.srt", "Show.S01E02.ar.srt", "ترجمة.ass"),
            expectRtl = true,
        )
    }
}
