package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.Tone

const val STATUS_SHADE_TAG = "status-bar-shade"

/**
 * The page's ground behind the status bar, [statusBar] high and melting out well under it on the
 * soft curve ([Scrims.statusTop]), so the system's icons read over a picture or over rows passing
 * beneath and no edge shows as a stripe. [solid] is its strength at the top. In the dark theme this
 * is the usual dark shade; in the light one it is light, as the icons there are dark.
 */
@Composable
fun StatusBarShade(statusBar: Dp, modifier: Modifier = Modifier, solid: Float = 0.7f) {
    if (statusBar <= 0.dp) return
    val ground = Tone.background
    Box(
        modifier
            .fillMaxWidth()
            .height(statusBar + STATUS_SHADE_REACH)
            .drawBehind { drawRect(Scrims.statusTop(ground, size.height), alpha = solid) }
            .testTag(STATUS_SHADE_TAG),
    )
}

/** How far under the status bar the shade is gone. */
private val STATUS_SHADE_REACH = 40.dp
