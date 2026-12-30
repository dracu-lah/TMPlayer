package com.tmplayer.ui.settings

import org.junit.Assert.assertFalse
import com.tmplayer.data.ChatsTab
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's Chats tab choice is the same segmented row as the other choices of Settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-port-night-xhdpi")
class ChatsTabSettingTest {
    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        FormFactor.override(false)
        com.tmplayer.i18n.Translator.select("en", listOf("en"))
    }

    private fun check(font: Float, out: String) {
        FormFactor.override(false)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Privacy, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasAnyDescendant(hasTestTag("chats-tab-Shown")))
        rule.onNodeWithTag("chats-tab-Shown").assertIsSelected()
        rule.onNodeWithTag("chats-tab-Hidden").assertExists()
        val shot = rule.onRoot().captureToImage().asAndroidBitmap()
        java.io.File("build/$out").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Segments where every name is whole in them, else radio rows; never a cut name either way. */
    private fun whole(language: String, font: Float, rtl: Boolean = false) {
        com.tmplayer.i18n.Translator.select(language, listOf(language))
        FormFactor.override(false)
        var width by androidx.compose.runtime.mutableStateOf(320)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, font),
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
                TMPlayerTheme {
                    Box(Modifier.width(width.dp).fillMaxHeight().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.Privacy, accountFolders = emptyList())
                    }
                }
            }
        }
        for (w in listOf(320, 360, 393)) {
            width = w
            rule.waitForIdle()
            rule.onNode(hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasAnyDescendant(hasTestTag("chats-tab-Hidden")))
            val list = rule.onAllNodes(hasTestTag("chats-tab-list")).fetchSemanticsNodes().isNotEmpty()
            for (tab in ChatsTab.entries) {
                val name = com.tmplayer.ui.lock.ChatsTabWords.name(tab)
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNode(hasText(name) and hasAnyAncestor(hasTestTag("chats-tab-${tab.name}")) or (hasText(name) and hasTestTag("chats-tab-${tab.name}")), useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val cut = layouts.single().let { it.didOverflowHeight || (0 until it.lineCount).any(it::isLineEllipsized) }
                assertFalse("$language $w dp font $font: \"$name\" is cut (${if (list) "list" else "segments"})", cut)
            }
            val shot = rule.onRoot().captureToImage().asAndroidBitmap()
            java.io.File("build/chats-tab-$language-$w-$font.png").outputStream().use { shot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in English`() = whole("en", 1f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in English at 1_3`() = whole("en", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in German at twice the font`() = whole("de", 2f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in German at 1_3`() = whole("de", 1.3f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in Malayalam`() = whole("ml", 1f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in Malayalam at twice the font`() = whole("ml", 2f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole right to left`() = whole("ar", 1.3f, rtl = true)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in English at twice the font`() = whole("en", 2f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in German at the usual font`() = whole("de", 1f)

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h800dp-port-xhdpi")
    fun `the names are whole in Malayalam at 1_3`() = whole("ml", 1.3f)

    @Test
    fun `three segments`() = check(1f, "chats-tab-setting.png")

    @Test
    fun `three segments at twice the font`() = check(2f, "chats-tab-setting-font2.png")
}
