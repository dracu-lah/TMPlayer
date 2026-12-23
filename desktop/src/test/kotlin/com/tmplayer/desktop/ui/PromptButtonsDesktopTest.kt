package com.tmplayer.desktop.ui

import com.tmplayer.data.SupportRegion
import com.tmplayer.ui.about.SupportDialog
import com.tmplayer.ui.about.SupportActions
import com.tmplayer.i18n.Translator
import com.tmplayer.i18n.L
import androidx.compose.ui.test.hasText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** A desktop prompt's buttons share top, height and label baseline, or both edges when stacked; drawn into build/prompt-shots/. */
@OptIn(ExperimentalTestApi::class)
class PromptButtonsDesktopTest {

    private fun check(name: String, cancel: String, confirm: String, font: Float = 1f) = runComposeUiTest {
        setContent {
            TmMaterialTheme(dark = true) {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                    Box(Modifier.size(900.dp, 600.dp)) {
                        TmAlertDialog(
                            onDismissRequest = {},
                            title = { Text(confirm) },
                            text = { Text("TMPlayer's copy goes once it is saved.") },
                            confirmButton = { PressButton(onClick = {}) { Text(confirm) } },
                            dismissButton = { TextButton(onClick = {}) { Text(cancel) } },
                        )
                    }
                }
            }
        }
        waitForIdle()
        val buttons = onAllNodes(hasAnyAncestor(isDialog()) and hasClickAction()).fetchSemanticsNodes()
        assertEquals(2, buttons.size)
        val (a, b) = buttons
        val baselines = buttons.map { button ->
            val label = onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and
                    hasAnyAncestor(SemanticsMatcher("that button") { it.id == button.id }),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().first { it.config.getOrNull(SemanticsProperties.Text) != null }
            val layouts = mutableListOf<TextLayoutResult>()
            val _ = label.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            label.positionInRoot.y + layouts.first().firstBaseline - button.positionInRoot.y
        }
        assertEquals("$name: one height", a.size.height.toFloat(), b.size.height.toFloat(), 1f)
        assertEquals("$name: one baseline", baselines[0], baselines[1], 1f)
        if (kotlin.math.abs(a.positionInRoot.y - b.positionInRoot.y) > 1f) {
            assertEquals("$name: stacked, one left edge", a.positionInRoot.x, b.positionInRoot.x, 1f)
            assertEquals("$name: stacked, one width", a.size.width.toFloat(), b.size.width.toFloat(), 1f)
        }
        val file = File("build/prompt-shots/$name.png").apply { parentFile?.mkdirs() }
        ImageIO.write(onNode(isDialog()).captureToImage().toAwtImage(), "png", file)
    }

    @Test
    fun english() = check("desktop-en", "Cancel", "Remove")

    @Test
    fun `long German labels`() = check("desktop-de", "Abbrechen und nichts ändern", "Von allen Geräten und dem Telegram Konto abmelden")

    @Test
    fun `Arabic words`() = check("desktop-ar", "إلغاء", "تسجيل الخروج")

    @Test
    fun `twice the font`() = check("desktop-font2", "Abbrechen", "Zeile entfernen", 2f)

    @Test
    fun `the support pair is one height when one label takes two lines`() = runComposeUiTest {
        Translator.use("de")
        try {
            setContent {
                TmMaterialTheme(dark = true) {
                    val base = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(base.density, 1.3f)) {
                        Box(Modifier.size(360.dp, 1200.dp)) {
                            SupportDialog(
                                order = SupportRegion.order("US", null),
                                title = L.supportPlaceCard,
                                text = L.supportPlaceCard,
                                actions = SupportActions(openLink = { true }, copy = { true }, openUpiApp = null),
                                onClose = {},
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val (sponsor, star) = listOf(L.supportSponsorGithub, L.supportStarGithub)
                .map { onNode(hasText(it) and hasClickAction()).fetchSemanticsNode() }
            assertEquals("one top", sponsor.positionInRoot.y, star.positionInRoot.y, 1f)
            assertEquals("one height", sponsor.size.height.toFloat(), star.size.height.toFloat(), 1f)
        } finally {
            Translator.use("en")
        }
    }
}
