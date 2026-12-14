package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * [Modifier.loadWhenShown] fires once when its node enters the window, stays quiet while it stays
 * in view (even as the callback updates), and fires again after it leaves and returns.
 */
class LoadAheadTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun loadWhenShownFiresOncePerAppearanceAndUpdatesCallback() {
        var calls = 0
        var version by mutableIntStateOf(1)
        var shown by mutableStateOf(true)
        var lastVersion = 0

        compose.setContent {
            val current = version
            if (shown) {
                Box(
                    Modifier
                        .size(48.dp)
                        .loadWhenShown {
                            calls++
                            lastVersion = current
                        },
                )
            }
        }
        compose.waitForIdle()
        assertEquals(1, calls)
        assertEquals(1, lastVersion)

        // Updating the callback while staying in view does not refire.
        version = 2
        compose.waitForIdle()
        assertEquals(1, calls)

        // Detaching and re-entering fires again with the latest callback.
        shown = false
        compose.waitForIdle()
        shown = true
        compose.waitForIdle()
        assertEquals(2, calls)
        assertEquals(2, lastVersion)
    }

    @Test
    fun loadWhenShownDoesNotFireWhenZeroSized() {
        var calls = 0
        compose.setContent {
            Box(Modifier.size(0.dp).loadWhenShown { calls++ })
        }
        compose.waitForIdle()
        assertEquals(0, calls)
    }
}
