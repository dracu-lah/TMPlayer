package com.tmplayer.ui.components

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/** A moving circle of [color]: Material's indicator. [modifier] carries the size. */
@Composable
fun platformSpinner(modifier: Modifier, color: Color, strokeWidth: Dp) {
    CircularProgressIndicator(modifier = modifier, color = color, strokeWidth = strokeWidth)
}
