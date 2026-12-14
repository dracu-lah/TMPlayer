package com.tmplayer.player

import android.view.SurfaceView
import android.view.View

/**
 * Android 12's PixelCopy and RenderEffect blur behind the player's glass pieces (PlayerGlass.kt).
 * On iOS the controls draw their glass fill without PixelCopy, so every lifecycle hook is a no-op.
 */
@Suppress("UNUSED_PARAMETER")
internal class PlayerGlass(root: View, playing: () -> Boolean) {
    var surface: () -> SurfaceView? = { null }

    fun attach(views: List<View>, oval: (View) -> Boolean) = Unit

    fun start() = Unit

    fun stop() = Unit

    fun playingChanged() = Unit

    fun frameShown() = Unit

    fun release() = Unit
}
