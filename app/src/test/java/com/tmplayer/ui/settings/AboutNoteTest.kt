package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** About's privacy note on a phone is small print under the card, not the card's last row. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h4000dp-port-night-xhdpi")
class AboutNoteTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    @Test
    fun `the privacy note stands below the card with room under it`() {
        FormFactor.override(false)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.About, accountFolders = emptyList())
                }
            }
        }
        rule.waitForIdle()
        val about = rule.onNode(hasText(L.settingsAbout) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val note = rule.onNode(hasText(L.settingsPrivacyNote)).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        // The card ends 6dp under its last row; the note keeps clear room beyond that.
        val above = with(rule.density) { 20.dp.toPx() }
        val under = with(rule.density) { 12.dp.toPx() }
        assertTrue("the note is below the card (note $note, About $about)", note.top >= about.bottom + above - 1f)
        assertTrue("there is room under the note (note $note in $root)", note.bottom <= root.bottom - under)
    }
}
