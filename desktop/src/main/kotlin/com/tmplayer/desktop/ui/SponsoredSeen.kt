package com.tmplayer.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import com.tmplayer.data.isSponsoredBlockShown

/**
 * Calls [onSeen] once the whole block this modifier is on has been inside the window, by the same
 * rule the phone and the television use ([isSponsoredBlockShown], built on isSponsoredTextFullyVisible): Telegram's terms allow the
 * "viewed" signal for a sponsored message only once it is shown, so a card that is composed but
 * scrolled out (a restored scroll position, a lazy prefetch) says nothing. Per [key] once.
 */
@Composable
internal fun Modifier.seenOnce(key: Any, onSeen: () -> Unit): Modifier {
    var fullyVisible by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key, fullyVisible) {
        if (fullyVisible) onSeen()
    }
    return onGloballyPositioned { coordinates ->
        // `boundsInWindow` is clipped (and empty for a block scrolled out), so the unclipped place is measured too.
        val clipped = coordinates.boundsInWindow()
        val top = coordinates.positionInWindow().y
        fullyVisible = isSponsoredBlockShown(
            top, top + coordinates.size.height, clipped.top, clipped.bottom,
            coordinates.findRootCoordinates().size.height.toFloat(),
        )
    }
}
