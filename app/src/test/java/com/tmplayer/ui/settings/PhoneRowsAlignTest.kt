package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's Settings list: every row has the same two edges, every heading the same start. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneRowsAlignTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private fun check() {
        FormFactor.override(false)
        rule.setContent {
            TMPlayerTheme { SettingsScreen(chats = emptyList(), onLoggedOut = {}, accountFolders = emptyList()) }
        }
        rule.waitForIdle()
        val inList = hasAnyAncestor(hasScrollToIndexAction())
        // A row just past the fold can be in the list (its gap shows) with nothing of itself in sight.
        val rows = rule.onAllNodes(inList and hasClickAction()).fetchSemanticsNodes().filter { it.boundsInRoot.height > 0f }
        assertTrue("rows on screen", rows.size >= 3)
        for (row in rows) {
            assertEquals("one left edge", rows[0].boundsInRoot.left, row.boundsInRoot.left, 1f)
            assertEquals("one right edge", rows[0].boundsInRoot.right, row.boundsInRoot.right, 1f)
        }
        val headings = rule.onAllNodes(inList and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).fetchSemanticsNodes()
        for (heading in headings) assertEquals("one heading start", headings[0].boundsInRoot.left, heading.boundsInRoot.left, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h640dp-port-night-xhdpi")
    fun `at 320`() = check()

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h852dp-port-night-xhdpi")
    fun `at 393`() = check()
}
