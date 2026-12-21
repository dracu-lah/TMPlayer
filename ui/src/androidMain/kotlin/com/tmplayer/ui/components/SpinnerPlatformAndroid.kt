package com.tmplayer.ui.components

import android.content.res.ColorStateList
import android.widget.ProgressBar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * A moving circle of [color]: the platform's indeterminate [ProgressBar]. Its animation is an
 * animated vector drawable that Android runs on the RenderThread, so it keeps turning while the
 * main thread is stalled. [modifier] carries the size; the arc's thickness is the platform's.
 */
@Composable
fun platformSpinner(modifier: Modifier, color: Color, strokeWidth: Dp) {
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context ->
                ProgressBar(context).apply {
                    isIndeterminate = true
                    // The composable around it says "loading" once; the view stays silent.
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            },
            update = { it.indeterminateTintList = ColorStateList.valueOf(color.toArgb()) },
            modifier = Modifier.fillMaxSize().aspectRatio(1f),
        )
    }
}
