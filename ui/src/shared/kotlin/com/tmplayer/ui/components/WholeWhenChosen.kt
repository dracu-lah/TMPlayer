package com.tmplayer.ui.components

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.tmplayer.data.runCatchingInterruptible

/**
 * Scrolls a chip in a sideways row wholly into view, [margin] clear of the edge, when it is chosen:
 * a tap on a half visible one left it cut. Only for a choice made while the chip is up, so a row
 * scrolled by hand and drawn again stays where it was left.
 */
@Composable
fun Modifier.wholeWhenChosen(chosen: Boolean, margin: Dp): Modifier {
    val view = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val atFirst = remember { chosen }
    var changed by remember { mutableStateOf(false) }
    val gap = with(LocalDensity.current) { margin.toPx() }
    // Again when the width changes: a chip that now names its choice grows.
    LaunchedEffect(chosen, size.width) {
        if (chosen != atFirst) changed = true
        if (!chosen || !changed || size == IntSize.Zero) return@LaunchedEffect
        // Once the row has been laid out, or the request finds nothing to scroll.
        withFrameNanos { }
        val _ = runCatchingInterruptible { view.bringIntoView(Rect(-gap, 0f, size.width + gap, size.height.toFloat())) }
    }
    return bringIntoViewRequester(view).onSizeChanged { size = it }
}
