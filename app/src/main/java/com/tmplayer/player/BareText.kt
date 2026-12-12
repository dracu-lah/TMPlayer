package com.tmplayer.player

import android.graphics.Color
import android.widget.TextView

/**
 * The legibility of status text that sits on the picture without a card: the soft dark shadow the
 * scrub preview's fallback time already carries. A line over the controls' scrim needs it less,
 * a line over a bare frame (rebuffering, paused) needs it all; one value so the lines match.
 */
internal fun TextView.bareShadow() {
    val density = resources.displayMetrics.density
    setShadowLayer(6f * density, 0f, 1f * density, Color.argb(0xB0, 0, 0, 0))
}
