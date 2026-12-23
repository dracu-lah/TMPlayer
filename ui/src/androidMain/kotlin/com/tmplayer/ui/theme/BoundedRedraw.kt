package com.tmplayer.ui.theme

import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.ceil

/**
 * Keeps what a moving layer in here redraws to this element's own bounds. A Compose layer does not
 * clip to its bounds as Android's renderer counts them, so one that moves by a pixel has the whole
 * window drawn again: too slow for a phone resting at its lowest clock, several times a second
 * (PC-1). Drawn inside a render node, which does clip, only this element is. Nothing may be drawn
 * outside the bounds. Before Android 10, which has no public render node, and on a canvas without
 * one (a screenshot), the content is drawn as usual.
 */
fun Modifier.boundedRedraw(): Modifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) inRenderNode() else this

@RequiresApi(Build.VERSION_CODES.Q)
private fun Modifier.inRenderNode(): Modifier = drawWithCache {
    val node = RenderNode("boundedRedraw")
    node.setPosition(0, 0, ceil(size.width).toInt(), ceil(size.height).toInt())
    onDrawWithContent {
        val page = drawContext.canvas
        if (!page.nativeCanvas.isHardwareAccelerated) {
            drawContent()
            return@onDrawWithContent
        }
        val inside = node.beginRecording()
        try {
            drawContext.canvas = Canvas(inside)
            drawContent()
        } finally {
            drawContext.canvas = page
            node.endRecording()
        }
        page.nativeCanvas.drawRenderNode(node)
    }
}
