package com.tmplayer.desktop.os

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.desktop.DesktopPaths
import java.awt.Dimension
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.io.File
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the mini player sits: the video's shape, its long side a quarter of the screen wide, bottom
 * right until it has been moved or resized, then where it was left.
 */
object MiniGeometry {
    const val MARGIN = 24
    const val MIN_WIDTH = 400
    const val MAX_WIDTH = 640

    /** The shorter side the controls still fit in. */
    const val MIN_SHORT = 180
    const val WIDE = 16f / 9f

    /** A video's [width] by [height] as a shape the window can take; a very long one is held in. */
    fun shape(width: Int, height: Int): Float =
        if (width <= 0 || height <= 0) WIDE else (width.toFloat() / height).coerceIn(0.5f, 2.4f)

    /** The smallest window of [aspect]. */
    fun minimum(aspect: Float): Pair<Int, Int> =
        if (aspect >= 1f) (MIN_SHORT * aspect).roundToInt() to MIN_SHORT else MIN_SHORT to (MIN_SHORT / aspect).roundToInt()

    /** A window of [aspect] with [long] as its long side, big enough for the controls and inside [screen]. */
    fun size(long: Int, aspect: Float, screen: Bounds): Pair<Int, Int> {
        var width = if (aspect >= 1f) long.toFloat() else long * aspect
        var height = width / aspect
        val grow = max(1f, MIN_SHORT / min(width, height))
        width *= grow
        height *= grow
        val fit = minOf(1f, (screen.width - 2 * MARGIN) / width, (screen.height - 2 * MARGIN) / height)
        return (width * fit).roundToInt().coerceAtLeast(1) to (height * fit).roundToInt().coerceAtLeast(1)
    }

    fun place(screen: Bounds, aspect: Float = WIDE): Bounds {
        val (width, height) = size((screen.width / 4).coerceIn(MIN_WIDTH, MAX_WIDTH), aspect, screen)
        return Bounds(screen.x + screen.width - width - MARGIN, screen.y + screen.height - height - MARGIN, width, height)
    }

    /**
     * [saved], where the window was last left, in the shape of [aspect] and wholly on the screen
     * showing most of it. The edges nearest a screen corner stay put when the shape changes. With
     * nothing saved, or its screen gone, the corner of [current].
     */
    fun restore(saved: Bounds?, screens: List<Bounds>, current: Bounds, aspect: Float): Bounds {
        fun seen(screen: Bounds) = saved?.intersection(screen)?.let { it.width.toLong() * it.height } ?: 0L
        val home = screens.maxByOrNull { seen(it) }
        if (saved == null || home == null || seen(home) * 4 < saved.width.toLong() * saved.height) return place(current, aspect)
        val (width, height) = size(max(saved.width, saved.height), aspect, home)
        val right = saved.x * 2 + saved.width > home.x * 2 + home.width
        val bottom = saved.y * 2 + saved.height > home.y * 2 + home.height
        val x = if (right) saved.x + saved.width - width else saved.x
        val y = if (bottom) saved.y + saved.height - height else saved.y
        return Bounds(
            x.coerceIn(home.x, max(home.x, home.x + home.width - width)),
            y.coerceIn(home.y, max(home.y, home.y + home.height - height)),
            width,
            height,
        )
    }

    /** The size of [aspect] after a resize from [from] to [to], following the side that was pulled most. */
    fun reshaped(from: Pair<Int, Int>, to: Pair<Int, Int>, aspect: Float): Pair<Int, Int> {
        val widthLed = abs(to.first - from.first) >= abs(to.second - from.second) * aspect
        val width = max(if (widthLed) to.first else (to.second * aspect).roundToInt(), minimum(aspect).first)
        return width to (width / aspect).roundToInt()
    }
}

/**
 * The mini player (B1.4, B2.1): the window itself shrinks to a small always on top picture in the
 * video's shape, and [leave] puts it back exactly as it was (size, place, maximised, on top
 * or not). The plan's version is a second undecorated window; moving the libmpv surface between
 * two windows would mean handing the engine across compositions, so this keeps the one window and
 * the one player, and the controls lay out smaller.
 *
 * [WindowMemory] is told to look away meanwhile, so quitting from the mini player does not reopen
 * the app at mini size next time. The mini player's own place and size are kept apart, in [memory].
 */
class MiniPlayerWindow(
    private val window: Frame,
    private val memory: WindowMemoryStore = WindowMemoryStore(File(DesktopPaths.configDir, "mini-window.properties"), WindowMemory::currentScreens),
) {

    private data class Saved(val bounds: Rectangle, val state: Int, val onTop: Boolean, val minimum: Dimension?)

    private var saved: Saved? = null

    /** The content size the shape was last put right at, and the one it was put right from. */
    private var fitted = 0 to 0
    private var corrected: Pair<Int, Int>? = null

    /** A resize or a move is taken in once it has stopped, so nothing fights the pointer. */
    private val settle = Timer(SETTLE_MS) { settled() }.apply { isRepeats = false }

    private val watch = object : ComponentAdapter() {
        override fun componentResized(e: ComponentEvent) = settle.restart()
        override fun componentMoved(e: ComponentEvent) = settle.restart()
    }

    val active: Boolean get() = saved != null

    fun toggle() = if (active) leave() else enter()

    fun enter() {
        if (active) return
        // The window is put away from its pages: the visit to Chats ends, the video goes on.
        com.tmplayer.data.ChatsUnlock.lock()
        saved = Saved(window.bounds, window.extendedState, window.isAlwaysOnTop, window.minimumSize)
        WindowMemory.freeze(WindowMemory.Hold.MiniPlayer, true)
        if (window.extendedState and Frame.MAXIMIZED_BOTH != 0) window.extendedState = Frame.NORMAL
        val kept = memory.read()?.let { s -> if (s.x == null || s.y == null) null else Bounds(s.x, s.y, s.width, s.height) }
        fit(kept)
        window.isAlwaysOnTop = true
        window.addComponentListener(watch)
        current = this
        shown = true
    }

    fun leave() {
        val s = saved ?: return
        settle.stop()
        window.removeComponentListener(watch)
        remember()
        saved = null
        current = null
        shown = false
        window.isAlwaysOnTop = s.onTop
        window.minimumSize = s.minimum
        window.bounds = s.bounds
        if (s.state != window.extendedState) window.extendedState = s.state
        WindowMemory.freeze(WindowMemory.Hold.MiniPlayer, false)
    }

    /** Puts the window at [from] (or the corner) in the video's shape. */
    private fun fit(from: Bounds?) {
        val config = window.graphicsConfiguration.bounds
        val screens = WindowMemory.currentScreens()
        val here = screens.firstOrNull { config.contains(it.x + it.width / 2, it.y + it.height / 2) }
            ?: Bounds(config.x, config.y, config.width, config.height)
        val spot = MiniGeometry.restore(from, screens, here, aspect)
        val min = MiniGeometry.minimum(aspect)
        window.minimumSize = Dimension(min(min.first, spot.width), min(min.second, spot.height))
        window.bounds = Rectangle(spot.x, spot.y, spot.width, spot.height)
        fitted = content()
        corrected = null
    }

    /** The picture's part of the window: a system title bar and borders are not the video's shape. */
    private fun content(): Pair<Int, Int> =
        window.insets.let { window.width - it.left - it.right to window.height - it.top - it.bottom }

    private fun settled() {
        if (!active || window.extendedState != Frame.NORMAL) return
        val now = content()
        val want = MiniGeometry.reshaped(fitted, now, aspect)
        // A tiling window manager hands the same size back; asking again would never end.
        if (now != fitted && now != corrected && (abs(want.first - now.first) > 1 || abs(want.second - now.second) > 1)) {
            corrected = now
            val insets = window.insets
            window.setSize(want.first + insets.left + insets.right, want.second + insets.top + insets.bottom)
        }
        fitted = if (now == corrected) want else now
        remember()
    }

    private fun remember() {
        if (window.extendedState != Frame.NORMAL) return
        memory.write(SavedWindow(window.x, window.y, window.width, window.height, SavedPlacement.Floating))
    }

    companion object {
        private const val SETTLE_MS = 200

        /** Whether the window is the mini player now; the player draws its small controls then. */
        var shown by mutableStateOf(false)
            private set

        private var current: MiniPlayerWindow? = null
        private var aspect = MiniGeometry.WIDE
        private var grabbed: Pair<Point, Point>? = null

        /** Back to full size for what does not fit the small window, a question above all. */
        fun expand() {
            current?.leave()
        }

        /** The video's size, as it is known or changes; the mini player takes its shape. */
        fun shape(width: Int, height: Int) {
            val next = MiniGeometry.shape(width, height)
            if (next == aspect) return
            aspect = next
            current?.run { fit(Bounds(window.x, window.y, window.width, window.height)) }
        }

        /** A drag on the picture began: the window follows the pointer from here ([drag]). */
        fun dragStart() {
            val window = current?.window ?: return
            val pointer = MouseInfo.getPointerInfo()?.location ?: return
            grabbed = pointer to window.location
        }

        fun drag() {
            val window = current?.window ?: return
            val (from, at) = grabbed ?: return
            val pointer = MouseInfo.getPointerInfo()?.location ?: return
            window.setLocation(at.x + pointer.x - from.x, at.y + pointer.y - from.y)
        }
    }
}
