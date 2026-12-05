package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The sponsored card's "viewed" signal (Telegram: only for a message that was shown): it goes out
 * once the whole card has been inside the window, never for one that is composed but out of sight.
 */
class SponsoredSeenTest {

    private fun seenCount(offsetY: Int, cardHeight: Int = 80, windowHeight: Int = 400): Int {
        var seen = 0
        ImageComposeScene(400, windowHeight, Density(1f)) {
            // The window's own root, as the app has it: a Box that fills the window the card is placed in.
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(y = offsetY.dp).fillMaxWidth().height(cardHeight.dp).seenOnce("ad-1") { seen++ })
            }
        }.use { scene ->
            repeat(4) { scene.render(it * 16_000_000L) }
        }
        return seen
    }

    @Test
    fun aCardInsideTheWindowIsSeen() {
        assertEquals(1, seenCount(offsetY = 100))
    }

    @Test
    fun aCardComposedBelowTheWindowIsNotSeen() {
        assertEquals(0, seenCount(offsetY = 1_000))
    }

    @Test
    fun aCardOnlyPartlyInsideIsNotSeen() {
        // 80 dp tall starting at 350 of a 400 px window: the bottom is out.
        assertEquals(0, seenCount(offsetY = 350))
        // Starting above the top edge: the top is out.
        assertEquals(0, seenCount(offsetY = -40))
    }
}
