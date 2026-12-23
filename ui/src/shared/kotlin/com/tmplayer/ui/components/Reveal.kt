package com.tmplayer.ui.components

import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.theme.Motion
import com.tmplayer.data.Effects
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * A row that belongs to the one above it and is only there while that one allows it, such as the
 * Pure black switch under the theme: it unfolds downward and fades in, and folds back the same
 * way, so the rows below move rather than jump. At Subtle it only fades.
 */
@Composable
fun RevealUnder(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val motion = rememberMotion()
    val moves = motion == Effects.Full
    // Below Full nothing slides: the row fades. At Off it is there or not, at once.
    if (motion == Effects.Off) {
        if (visible) Column(modifier) { content() }
        return
    }
    val fadeIn = fadeIn(Motion.enter(Motion.Role.Room, motion))
    val fadeOut = fadeOut(Motion.leave(Motion.Role.Room, motion))
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (moves) expandVertically(Motion.enter(Motion.Role.Room, motion)) + fadeIn else fadeIn,
        exit = if (moves) shrinkVertically(Motion.leave(Motion.Role.Room, motion)) + fadeOut else fadeOut,
    ) {
        Column { content() }
    }
}
