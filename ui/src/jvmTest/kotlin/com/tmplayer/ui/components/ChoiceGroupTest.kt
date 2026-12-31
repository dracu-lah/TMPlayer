package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Accent
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Effects
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * [ChoiceGroup] and [groupedCard] (settings-expressive E2): two to six answers, long words in four
 * scripts on a narrow phone, keys and roles, the solid chosen fill, motion levels, and the sample
 * sheet in `build/choice-sheet/`.
 */
@OptIn(ExperimentalTestApi::class)
class ChoiceGroupTest {

    @get:Rule
    val compose = createComposeRule()

    private val level = Motion.level

    @After
    fun reset() {
        Motion.level = level
    }

    private var width by mutableStateOf(360.dp)
    private var words by mutableStateOf(listOf("One", "Two"))
    private var picked by mutableStateOf("One")
    private var scale by mutableStateOf(1f)
    private var rtl by mutableStateOf(false)
    private var enabled by mutableStateOf(true)
    private var accent = Color.Unspecified

    private fun show(icons: Boolean = false, form: DeviceForm = DeviceForm.Phone) {
        compose.setContent {
            TmMaterialTheme(dark = true, accent = Accent.Telegram) {
                accent = Tone.accent
                val density = LocalDensity.current.density
                CompositionLocalProvider(
                    LocalDensity provides Density(density, scale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.width(width).background(Tone.groupCard)) {
                        ChoiceGroup(
                            choices = words,
                            selected = picked,
                            title = { it },
                            onPick = { picked = it },
                            label = "Group",
                            icon = if (icons) ({ TmIcons.Sun }) else null,
                            tag = { "c$it" },
                            enabled = enabled,
                            form = form,
                        )
                    }
                }
            }
        }
    }

    private fun bounds(word: String) = compose.onNodeWithTag("c$word", useUnmergedTree = false).getBoundsInRoot()

    private fun lines(): Int = words.map { bounds(it).top.value.toInt() }.distinct().size

    private fun assertNoCutWords(what: String) {
        for (word in words) {
            val results = mutableListOf<TextLayoutResult>()
            val node = compose.onNodeWithTag("c$word").fetchSemanticsNode()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
            val laid = results.single()
            assertFalse("$what: \"$word\" breaks inside a word", breaksInsideAWord(laid))
            // Not hasVisualOverflow: the layout a node hands out for semantics reports it for words that fit.
            val wide = (0 until laid.lineCount).maxOf { laid.getLineRight(it) - laid.getLineLeft(it) }
            val cell = node.size.width - with(compose.density) { 24.dp.toPx() }
            assertTrue("$what: \"$word\" is wider than its cell: $wide of $cell", wide <= cell + 1f)
            assertFalse("$what: \"$word\" is ellipsized", (0 until laid.lineCount).any(laid::isLineEllipsized))
            assertEquals("$what: \"$word\" is all there", word.length, laid.getLineEnd(laid.lineCount - 1))
        }
    }

    @Test
    fun `two lines for four to six answers that do not fit one, else one answer a line`() {
        assertEquals(3, choicesPerLine(3) { true })
        assertEquals(1, choicesPerLine(3) { false })
        assertEquals(2, choicesPerLine(4) { it <= 2 })
        assertEquals(3, choicesPerLine(5) { it <= 3 })
        assertEquals(3, choicesPerLine(6) { it <= 3 })
        assertEquals(1, choicesPerLine(6) { false })
    }

    @Test
    fun `short answers stand on one line at 320 dp up to three, on two from five on`() {
        width = 320.dp
        show()
        for (n in 2..6) {
            words = listOf("On", "Off", "Low", "Mid", "Max", "Own").take(n)
            picked = "On"
            compose.waitForIdle()
            // The check mark's room counts for every cell, so five and six do not fit one line. Four
            // fit or not by the width of the machine's own font, and either is right.
            when (n) {
                4 -> assertTrue("$n answers on ${lines()} lines", lines() in 1..2)
                else -> assertEquals("$n answers", if (n < 4) 1 else 2, lines())
            }
            assertNoCutWords("$n answers")
        }
    }

    @Test
    fun `no word is cut at 320 dp in German, Malayalam and Arabic at any text size`() {
        width = 320.dp
        val sets = listOf(
            listOf("System", "Hell", "Dunkel"),
            listOf("Automatisch", "Eingeschaltet", "Ausgeschaltet"),
            listOf("Ursprünglich", "Benachrichtigungen", "Synchronisierung", "Zurücksetzen", "Wiedergabe", "Untertitel"),
            listOf("സിസ്റ്റം", "വെളിച്ചം", "ഇരുട്ട്"),
            listOf("സ്വയമേവ", "പ്രവർത്തനക്ഷമമാക്കി", "പ്രവർത്തനരഹിതം", "ഡൗൺലോഡ്", "സ്ട്രീമിംഗ്"),
            listOf("النظام", "فاتح", "داكن"),
            listOf("تلقائي", "قيد التشغيل", "متوقف", "التشغيل المباشر"),
        )
        show()
        run {
            for (set in sets) {
                for (size in listOf(1f, 1.3f, 2f)) {
                    words = set
                    picked = set.first()
                    scale = size
                    rtl = set.first().first().code in 0x0600..0x06FF
                    compose.waitForIdle()
                    assertNoCutWords("$set at $size")
                }
            }
        }
    }

    @Test
    fun `picking never moves a cell`() {
        width = 320.dp
        words = listOf("Automatisch", "Eingeschaltet", "Ausgeschaltet")
        picked = words.first()
        scale = 1.3f
        show()
        val before = words.map { bounds(it) }
        picked = words.last()
        compose.waitForIdle()
        assertEquals(before, words.map { bounds(it) })
    }

    @Test
    fun `right to left starts on the right`() {
        rtl = true
        show()
        assertTrue(bounds("One").left > bounds("Two").left)
    }

    @Test
    fun `icons sit beside the word in a wide cell and over it in a narrow one`() {
        words = listOf("A", "B", "C")
        picked = "A"
        width = 320.dp
        show(icons = true)
        assertEquals(56f, bounds("A").let { (it.bottom - it.top).value }, 1f)
        width = 400.dp
        compose.waitForIdle()
        assertEquals(48f, bounds("A").let { (it.bottom - it.top).value }, 1f)
    }

    @Test
    fun `the desktop's row is 40 dp`() {
        show(form = DeviceForm.Desktop)
        assertEquals(40f, bounds("One").let { (it.bottom - it.top).value }, 1f)
    }

    @Test
    fun `each answer is a radio button that a click or a key picks`() {
        words = listOf("One", "Two", "Three")
        show()
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.onNodeWithTag("cOne").assert(radio).assertIsSelected()
        compose.onNodeWithTag("cTwo").assert(radio).assertIsNotSelected()
        compose.onNodeWithTag("cTwo").performClick()
        compose.onNodeWithTag("cTwo").assertIsSelected()
        for ((tag, key) in listOf("cThree" to Key.Enter, "cOne" to Key.Spacebar)) {
            compose.onNodeWithTag(tag).requestFocus()
            compose.onNodeWithTag(tag).performKeyInput { pressKey(key) }
            compose.onNodeWithTag(tag).assertIsSelected()
        }
    }

    @Test
    fun `a disabled group takes no pick`() {
        enabled = false
        show()
        compose.onNodeWithTag("cTwo").assertIsNotEnabled().performClick()
        assertEquals("One", picked)
    }

    /** The pixel a few dp inside a cell's side, half way down: its fill, clear of the words. */
    private fun fill(word: String): Int {
        val image = compose.onNodeWithTag("c$word").captureToImage().toAwtImage()
        return image.getRGB(8, image.height / 2)
    }

    /** The pixel in a cell's inner top corner: filled while the corner is small, bare once it is round. */
    private fun corner(word: String): Int {
        val image = compose.onNodeWithTag("c$word").captureToImage().toAwtImage()
        return image.getRGB(image.width - 7, 4)
    }

    @Test
    fun `the chosen fill is the accent, pure, and its corners are round`() {
        show()
        assertEquals(accent.toArgb(), fill("One"))
        assertNotEquals("round", accent.toArgb(), corner("One"))
    }

    @Test
    fun `at Full the colour eases, at Off and Subtle the corners are there at once`() {
        show()
        for (effects in listOf(Effects.Full, Effects.Subtle, Effects.Off)) {
            Motion.level = effects
            picked = "One"
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            val rounded = corner("One")
            compose.mainClock.autoAdvance = false
            picked = "Two"
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            val early = fill("Two")
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals("$effects ends chosen", accent.toArgb(), fill("Two"))
            if (effects == Effects.Off) assertEquals("Off lands at once", accent.toArgb(), early)
            else assertNotEquals("$effects fades", accent.toArgb(), early)
            assertNotEquals(rounded, fill("Two"))
            compose.mainClock.autoAdvance = true
        }
    }

    private fun layered(tag: String): Boolean = compose.onNodeWithTag(tag).fetchSemanticsNode().layoutInfo
        .getModifierInfo().any { "GraphicsLayer" in it.modifier.javaClass.simpleName }

    @Test
    fun `a television's card takes no clip layer, and a folded row takes no gap`() {
        val middle = GroupPlace(first = false, last = false)
        var folded by mutableStateOf(false)
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Column {
                    Box(Modifier.testTag("tv").groupedCard(middle, form = DeviceForm.Tv).fillMaxWidth().height(40.dp))
                    Box(Modifier.testTag("phone").groupedCard(middle, form = DeviceForm.Phone).fillMaxWidth().height(40.dp))
                    Box(Modifier.testTag("fold")) {
                        Box(Modifier.groupedCard(middle, form = DeviceForm.Phone).fillMaxWidth().height(if (folded) 0.dp else 40.dp))
                    }
                }
            }
        }
        assertFalse(layered("tv"))
        assertTrue(layered("phone"))
        fun tall() = compose.onNodeWithTag("fold").getBoundsInRoot().let { it.bottom - it.top }
        assertEquals(42f, tall().value, 0.5f)
        folded = true
        compose.waitForIdle()
        assertEquals(0f, tall().value, 0.5f)
    }

    @Composable
    private fun Sample(name: String, chosen: String, choices: List<String>, icons: Boolean = false, on: Boolean = true, w: Dp = 360.dp, direction: LayoutDirection = LayoutDirection.Ltr) {
        Text(name, color = Tone.muted)
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            ChoiceGroup(
                choices, chosen, { it }, {}, Modifier.width(w), enabled = on,
                icon = if (icons) ({ if (it == choices.first()) TmIcons.Settings else if (it == choices[1]) TmIcons.Sun else TmIcons.Theme }) else null,
                form = DeviceForm.Phone,
            )
        }
    }

    @Test
    fun `the sample sheet`() {
        var theme by mutableStateOf(Triple("light", false, false))
        var high by mutableStateOf(false)
        compose.setContent {
            TmMaterialTheme(dark = theme.second, black = theme.third, highContrast = high, accent = Accent.Telegram) {
                Row(
                    Modifier.testTag("sheet").background(Tone.background).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(
                        Modifier.width(424.dp).background(Tone.groupCard).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Sample("Two", "On", listOf("On", "Off"), w = 392.dp)
                        Sample("Three with icons", "System", listOf("System", "Light", "Dark"), icons = true, w = 392.dp)
                        Sample("Three, icons over, 320", "Light", listOf("System", "Light", "Dark"), icons = true, w = 320.dp)
                        Sample("Disabled", "Off", listOf("On", "Off", "Auto"), on = false)
                        Sample("Five, two lines", "Small", listOf("Auto", "Small", "Medium", "Large", "Huge"), w = 392.dp)
                    }
                    Column(
                        Modifier.width(272.dp).background(Tone.groupCard).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Sample("One a line", "Ursprünglich", listOf("Ursprünglich", "Zurücksetzen", "Wiedergabe", "Untertitel", "Vollbild"), w = 240.dp)
                        Sample("Long words", "Eingeschaltet", listOf("Automatisch eingeschaltet lassen", "Eingeschaltet", "Ausgeschaltet"), w = 240.dp)
                        Sample("Right to left", "تلقائي", listOf("تلقائي", "فاتح", "داكن"), w = 240.dp, direction = LayoutDirection.Rtl)
                    }
                    Column(Modifier.width(240.dp)) {
                        Text("Grouped card", color = Tone.muted)
                        val rows = listOf("First row", "Middle row", "Middle row", "Last row")
                        rows.forEachIndexed { at, text ->
                            val place = GroupPlace(first = at == 0, last = at == rows.lastIndex)
                            Box(Modifier.fillMaxWidth().groupedCard(place, form = DeviceForm.Phone).padding(16.dp)) { Text(text, color = Tone.text) }
                        }
                        Text("Television list", Modifier.padding(top = 16.dp), color = Tone.muted)
                        rows.forEachIndexed { at, text ->
                            val place = GroupPlace(first = at == 0, last = at == rows.lastIndex)
                            Box(Modifier.fillMaxWidth().groupedCard(place, form = DeviceForm.Tv).padding(16.dp)) { Text(text, color = Tone.text) }
                        }
                    }
                }
            }
        }
        val out = File("build/choice-sheet").apply { mkdirs() }
        for (next in listOf(Triple("light", false, false), Triple("dark", true, false), Triple("black", true, true))) {
            for (contrast in listOf(false, true)) {
                theme = next
                high = contrast
                compose.mainClock.advanceTimeBy(1_000)
                compose.waitForIdle()
                val name = next.first + if (contrast) "-high-contrast" else ""
                ImageIO.write(compose.onNodeWithTag("sheet").captureToImage().toAwtImage(), "png", File(out, "$name.png"))
            }
        }
    }
}
