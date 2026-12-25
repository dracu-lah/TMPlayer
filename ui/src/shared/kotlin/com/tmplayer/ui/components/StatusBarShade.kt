package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Tone

const val STATUS_SHADE_TAG = "status-bar-shade"

/**
 * The page's ground behind the status bar, [statusBar] high and fading out just under it, so the
 * system's icons read over a picture or over rows passing beneath. [solid] is its strength at the
 * top. In the dark theme this is the usual dark shade; in the light one it is light, as the icons
 * there are dark.
 */
@Composable
fun StatusBarShade(statusBar: Dp, modifier: Modifier = Modifier, solid: Float = 0.7f) {
    if (statusBar <= 0.dp) return
    val ground = Tone.background
    Box(
        modifier
            .fillMaxWidth()
            .height(statusBar + 12.dp)
            .background(Brush.verticalGradient(0f to ground.copy(alpha = solid), 0.65f to ground.copy(alpha = solid * 0.75f), 1f to ground.copy(alpha = 0f)))
            .testTag(STATUS_SHADE_TAG),
    )
}
