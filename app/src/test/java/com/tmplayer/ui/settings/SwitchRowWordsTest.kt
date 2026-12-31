package com.tmplayer.ui.settings

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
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
 * Every switch row of the phone's Settings at its narrowest and largest (German, 320 dp, font 2):
 * no sentence cut off and no word broken across lines. Pictures in build/switch-rows/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwitchRowWordsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = Translator.use("en")

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h4000dp-port-night-mdpi")
    fun `German sentences are whole at 320 and font 2`() {
        FormFactor.override(false)
        Translator.use("de")
        val pages = SettingsPage.entries
        val shown = mutableStateOf(pages.first())
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 2f)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        key(shown.value) {
                            SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = shown.value, accountFolders = emptyList())
                        }
                    }
                }
            }
        }
        val failures = mutableListOf<String>()
        var rows = 0
        for (page in pages) {
            shown.value = page
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(1_500)
            rule.waitForIdle()
            val file = File("build/switch-rows/${page.name}.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            for (row in rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState), useUnmergedTree = true).fetchSemanticsNodes()) {
                rows++
                for (node in texts(row)) {
                    val results = mutableListOf<TextLayoutResult>()
                    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                    val laid = results.firstOrNull() ?: continue
                    val words = laid.layoutInput.text.text
                    val cut = (0 until laid.lineCount).any(laid::isLineEllipsized) || laid.getLineEnd(laid.lineCount - 1) < words.length
                    val broken = (0 until laid.lineCount - 1).any {
                        val end = laid.getLineEnd(it)
                        end in 1 until words.length && words[end - 1].isLetter() && words[end].isLetter()
                    }
                    if (cut) failures += "${page.name}: cut: $words"
                    if (broken) failures += "${page.name}: broken word: $words"
                }
            }
        }
        assertTrue("no switch rows looked at", rows > 0)
        assertEquals(emptyList<String>(), failures)
    }

    private fun texts(node: SemanticsNode): List<SemanticsNode> =
        (if (SemanticsActions.GetTextLayoutResult in node.config) listOf(node) else emptyList()) + node.children.flatMap(::texts)
}
