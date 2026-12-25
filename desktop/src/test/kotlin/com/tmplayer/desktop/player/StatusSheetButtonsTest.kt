package com.tmplayer.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.i18n.L
import com.tmplayer.ui.i18n.ProvideStrings
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/** The end and error sheet's buttons answer a press as every other button does (motion.md, Press). */
@OptIn(ExperimentalTestApi::class)
class StatusSheetButtonsTest {

    @After
    fun restore() {
        Motion.level = Effects.Full
    }

    private fun sinks(phase: Phase, vararg words: String) = runComposeUiTest {
        Motion.level = Effects.Full
        setContent {
            TmMaterialTheme(dark = true) {
                ProvideStrings {
                    Box(Modifier.size(1000.dp, 700.dp)) {
                        StatusSheet(phase = phase, title = "Harbour", subtitle = "", onRetry = {}, onBack = {}, onWatchAgain = {}, onPlayNext = {}, onCancelNext = {})
                    }
                }
            }
        }
        for (word in words) {
            val node = onNodeWithText(word)
            val rest = node.fetchSemanticsNode().boundsInRoot.width
            node.performMouseInput { moveTo(center); press() }
            mainClock.advanceTimeBy(300)
            val down = node.fetchSemanticsNode().boundsInRoot.width
            assertTrue("$word does not sink: $rest then $down", down < rest - 0.5f)
            node.performMouseInput { release() }
            mainClock.advanceTimeBy(300)
        }
    }

    @Test
    fun `the end's buttons sink under a press`() = sinks(Phase.Finished, L.playerWatchAgain, L.commonBack)

    @Test
    fun `the error's buttons sink under a press`() =
        sinks(Phase.Failed("It could not be played"), L.commonTryAgain, L.commonBack, L.playerCopyDetails)
}
