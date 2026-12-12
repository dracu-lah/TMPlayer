package com.tmplayer.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.browse.MigrationCard
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The migration card on a phone: its close button lies inside the card, clear of the title. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xxhdpi")
class DismissibleCardPhoneTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @Test
    fun `the close button lies inside the migration card on a phone`() {
        rule.setContent { TmMaterialTheme(dark = true) { MigrationCard() } }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(CARD_CLOSE_TAG)).fetchSemanticsNodes().isNotEmpty() }
        assertCloseInsideCard(rule)
    }
}
