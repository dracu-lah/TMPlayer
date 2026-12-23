package com.tmplayer.ui.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every prompt's buttons, on a television and a phone: on one line they share top, height and label
 * baseline; stacked (a long translation, a large font) they share both edges and the height, and no
 * label is cut. Each prompt is also drawn into build/prompt-shots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PromptButtonsAlignTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        Translator.use("en")
    }

    private enum class Kind { RemoveFromHistory, Invitation, SignOut, Phone, LanguageNotice, WhatsNew }

    private fun show(tv: Boolean, kind: Kind, language: String, font: Float) {
        FormFactor.override(tv)
        Motion.reduced = true
        Translator.use(language)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) { Prompt(kind) }
                }
            }
        }
        rule.waitForIdle()
        val viewRoot = rule.activity.window.decorView.parent
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
            viewRoot, "ensureTouchMode",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, !tv),
        )
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Composable
    private fun Prompt(kind: Kind) {
        when (kind) {
            Kind.RemoveFromHistory -> TvConfirm(
                title = L.homeRemoveRow,
                message = L.homeRowRemoved(L.settingsPageHomeLibrary),
                confirmLabel = L.homeRemoveRow,
                onConfirm = {},
                onDismiss = {},
            )
            Kind.Invitation -> TvConfirm(
                title = L.settingsSignOutConfirm,
                message = L.settingsSignOutDownloadsStay,
                confirmLabel = L.settingsSignOutConfirm,
                onConfirm = {},
                onDismiss = {},
                destructive = false,
                focusConfirm = true,
            )
            Kind.SignOut -> TmAlertDialog(
                onDismissRequest = {},
                title = { Text(L.settingsSignOutConfirm) },
                text = { Text(L.settingsSignOutDownloadsStay) },
                confirmButton = { TmButton(onClick = {}, destructive = true) { Text(L.settingsSignOutConfirm) } },
                dismissButton = { TextButton(onClick = {}) { Text(L.commonCancel) } },
            )
            Kind.LanguageNotice -> com.tmplayer.ui.settings.LanguageNoticeCard(language = "de", onKeep = {}, onChange = {})
            Kind.WhatsNew -> com.tmplayer.ui.settings.WhatsNewPanel(sections = emptyList(), touch = !FormFactor.isTv(rule.activity), onClose = {}, onChangelog = {})
            Kind.Phone -> TmAlertDialog(
                onDismissRequest = {},
                title = { Text(L.homeChooseChannels) },
                confirmButton = { PressButton(onClick = {}) { Text(L.commonDone) } },
                dismissButton = { TextButton(onClick = {}) { Text(L.homeRowDefault) } },
            )
        }
    }

    private var dialog = true

    private fun buttons(): List<SemanticsNode> =
        rule.onAllNodes((if (dialog) hasAnyAncestor(isDialog()) else SemanticsMatcher("on the page") { true }) and hasClickAction())
            .fetchSemanticsNodes()

    /** The first baseline of a button's label, in pixels from the button's own top. */
    private fun baseline(button: SemanticsNode): Float {
        val label = rule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and hasAnyAncestor(SemanticsMatcher("that button") { it.id == button.id }),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().first { it.config.getOrNull(SemanticsProperties.Text)?.joinToString { t -> t.text }?.isNotBlank() == true }
        val layouts = mutableListOf<TextLayoutResult>()
        val _ = label.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.first()
        assertTrue("the label is whole", (0 until layout.lineCount).none { layout.isLineEllipsized(it) } && label.size.width <= button.size.width && label.size.height <= button.size.height)
        return label.positionInRoot.y + layouts.first().firstBaseline - button.positionInRoot.y
    }

    private fun check(name: String, tv: Boolean, kind: Kind, language: String = "en", font: Float = 1f) {
        dialog = kind < Kind.LanguageNotice
        show(tv, kind, language, font)
        val image = (if (dialog) rule.onNode(isDialog()) else rule.onRoot()).captureToImage().asAndroidBitmap()
        File("build/prompt-shots/$name.png").apply { parentFile?.mkdirs() }.outputStream()
            .use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val (a, b) = buttons().also { assertEquals("two buttons", 2, it.size) }
        val density = rule.density.density
        val words = buttons().map { baseline(it) }
        println(
            "PROMPT $name: " + buttons().zip(words).joinToString { (node, line) ->
                val r = node.boundsInRoot
                "x ${r.left / density}..${r.right / density} y ${r.top / density} h ${r.height / density} baseline ${line / density}"
            },
        )
        assertEquals("$name: one height", a.size.height.toFloat(), b.size.height.toFloat(), 1f)
        assertEquals("$name: the label sits the same in both", words[0], words[1], 1f)
        if (kotlin.math.abs(a.positionInRoot.y - b.positionInRoot.y) > 1f) {
            assertEquals("$name: stacked, one left edge", a.positionInRoot.x, b.positionInRoot.x, 1f)
            assertEquals("$name: stacked, one width", a.size.width.toFloat(), b.size.width.toFloat(), 1f)
        }
        // The label stands in the middle of its button, not at its top.
        val middle = words[0] - a.size.height / 2f
        assertTrue("$name: the label is centred (baseline ${middle / density} dp under the middle)", middle / density in 2f..8f * font)
    }

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `tv remove`() = check("tv-remove-1080", true, Kind.RemoveFromHistory)

    @Test
    @Config(sdk = [35], qualifiers = TV_540)
    fun `tv remove at 540 pixels`() = check("tv-remove-540", true, Kind.RemoveFromHistory)

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `tv invitation`() = check("tv-signout-1080", true, Kind.Invitation)

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `tv in German`() = check("tv-remove-de", true, Kind.RemoveFromHistory, "de")

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-$TV")
    fun `tv in Arabic`() = check("tv-remove-ar", true, Kind.RemoveFromHistory, "ar")

    @Test
    @Config(sdk = [35], qualifiers = PHONE_320)
    fun `phone 320 destructive`() = check("phone320-remove", false, Kind.RemoveFromHistory)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_320)
    fun `phone 320 German at twice the font`() = check("phone320-signout-de-2", false, Kind.SignOut, "de", 2f)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_393)
    fun `phone 393 sign out`() = check("phone393-signout", false, Kind.SignOut)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_393)
    fun `phone 393 filled beside a text button`() = check("phone393-done", false, Kind.Phone)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_393)
    fun `phone 393 at 1_3`() = check("phone393-done-13", false, Kind.Phone, "en", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_320)
    fun `phone 320 German at 1_3`() = check("phone320-done-de-13", false, Kind.Phone, "de", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-$PHONE_393")
    fun `phone in Arabic`() = check("phone393-signout-ar", false, Kind.SignOut, "ar")

    @Test
    @Config(sdk = [35], qualifiers = PHONE_320)
    fun `language notice at 320 in German at twice the font`() = check("phone320-language-de-2", false, Kind.LanguageNotice, "de", 2f)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_360)
    fun `language notice at 360`() = check("phone360-language", false, Kind.LanguageNotice)

    @Test
    @Config(sdk = [35], qualifiers = PHONE_LAND)
    fun `whats new on its side in German`() = check("phone-land-whatsnew-de", false, Kind.WhatsNew, "de", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = TABLET)
    fun `whats new on a tablet`() = check("tablet-whatsnew", false, Kind.WhatsNew)

    @Test
    @Config(sdk = [35], qualifiers = "ar-ldrtl-$PHONE_360")
    fun `whats new in Arabic`() = check("phone360-whatsnew-ar", false, Kind.WhatsNew, "ar")

    @Test
    @Config(sdk = [35], qualifiers = TV)
    fun `whats new on a television in German`() = check("tv-whatsnew-de", true, Kind.WhatsNew, "de")

    private companion object {
        const val PHONE_360 = "w360dp-h740dp-port-night-xhdpi"
        const val PHONE_LAND = "w740dp-h360dp-land-night-xhdpi"
        const val TABLET = "w800dp-h1280dp-port-night-xhdpi"
        const val TV = "w960dp-h540dp-land-television-night-xhdpi"
        const val TV_540 = "w960dp-h540dp-land-television-night-mdpi"
        const val PHONE_320 = "w320dp-h640dp-port-night-xhdpi"
        const val PHONE_393 = "w393dp-h852dp-port-night-xhdpi"
    }
}
