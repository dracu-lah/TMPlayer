package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.tmplayer.ui.components.GlideMark
import com.tmplayer.ui.components.glideMark
import com.tmplayer.ui.components.glideSlot

internal val LocalChipSlider = staticCompositionLocalOf<GlideMark?> { null }

/** Puts the row's pill ([ChipSliderBox]) under this chip while [selected]. Nothing outside one. */
@Composable
internal fun Modifier.chipSlot(selected: Boolean): Modifier = glideSlot(LocalChipSlider.current, selected)

/**
 * A row of [TouchFilterChip]s with the one pill that glides behind them ([GlideMark]). [content] is
 * the row itself; it goes inside whatever scrolls, so the pill scrolls with the chips.
 */
@Composable
internal fun ChipSliderBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val mark = remember { GlideMark() }
    val fill = MaterialTheme.colorScheme.secondaryContainer
    Box(
        modifier.glideMark(mark) { rect, alpha ->
            // The chip's own height, not its touch target's, centred where the chip is.
            val height = FilterChipDefaults.Height.toPx()
            drawRoundRect(fill, Offset(rect.left, rect.center.y - height / 2), Size(rect.width, height), CornerRadius(height / 2), alpha = alpha)
        },
    ) {
        CompositionLocalProvider(LocalChipSlider provides mark) { content() }
    }
}
