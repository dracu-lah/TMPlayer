package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.annotation.RequiresApi
import com.tmplayer.ui.theme.Frost

/**
 * The blur behind the player's glass (design/player-glass): the round buttons, pills and cards are
 * their XML drawables (bg_glass_disc, bg_glass_card, bg_glass_pill: [com.tmplayer.ui.theme.VideoGlass]'s
 * fill and hairline), and on Android 12 and up, where [Frost.allowed] (the viewer's Blur switch, no
 * high contrast, not a television or a low-end device), the picture under each is drawn blurred
 * behind that fill, as the phone's frosted bar blurs the page under it.
 *
 * The video goes to a SurfaceView, whose pixels never pass through the views over it, so nothing
 * over it can blur it as it draws. Instead, while the controls are up, the picture is copied
 * ([PixelCopy]) at an eighth of its size every [EVERY_MS] into one small frame of the window (black
 * where the video is not), and each glass piece draws its own patch of that frame through a
 * [RenderEffect] blur of [Frost.Blur]. Scaled up eightfold and blurred, a copy a quarter second old
 * reads the same as a live one. The copies run only while the video plays (a pause takes one last
 * copy, so the glass matches the still frame) and stop the moment the controls go or the window is
 * put away. Below Android 12, where a blur is not allowed or its radius is 0, the glass is its fill
 * alone.
 */
internal class PlayerGlass(private val root: View, private val playing: () -> Boolean) {

    /** The video's surface, from the activity; null while there is none (a cast, an error). */
    var surface: () -> SurfaceView? = { null }

    private val hosts = ArrayList<View>()
    private val layers = ArrayList<BlurBehind>()
    private val main = Handler(Looper.getMainLooper())
    private var running = false

    /** The window at 1/[SCALE], black where there is no video; null until the first copy lands. */
    internal var shot: Bitmap? = null
        private set
    private var frame: Bitmap? = null

    // One canvas over [shot], pointed at a new bitmap only when the window's size changes.
    private val painter = Canvas()
    private val toWindow = Matrix()
    private val placed = RectF()
    private val origin = IntArray(2)

    private val capture = object : Runnable {
        override fun run() {
            if (!running) return
            copy()
            // Paused: this copy is the still frame, and [playingChanged] starts the copies again.
            if (playing()) main.postDelayed(this, EVERY_MS)
        }
    }

    /** Whether this device draws the blur at all: Android 12 and up, [Frost.allowed] and a radius. */
    private val enabled: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Frost.allowed && Frost.Blur.value > 0f

    init {
        // The window gone (the activity destroyed): its bitmaps and render nodes go with it.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) = release()
        })
    }

    /**
     * Puts a blur layer under each view's own glass background. [oval] views are round buttons; the
     * rest are pills and cards, rounded by half their height. Nothing below Android 12.
     */
    fun attach(views: List<View>, oval: (View) -> Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        for (view in views) {
            val own = view.background ?: continue
            val layer = BlurBehind(view, this, oval(view))
            view.background = LayerDrawable(arrayOf(layer, own))
            hosts += view
            layers += layer
        }
    }

    /** The controls came up: copy the picture now and every [EVERY_MS] while they stay. */
    fun start() {
        if (running || !enabled || hosts.isEmpty()) return
        running = true
        main.post(capture)
    }

    /** The controls went, or the window was put away: no more copies. The last frame stays for the fade out. */
    fun stop() {
        running = false
        main.removeCallbacks(capture)
    }

    /** The video started or stopped: copies again while it plays, one last copy when it stops. */
    fun playingChanged() {
        if (!running) return
        main.removeCallbacks(capture)
        main.post(capture)
    }

    /**
     * For good: no more copies, the frames and each piece's render node let go. The pieces keep
     * their fill, and their blur layer draws nothing from here on.
     */
    fun release() {
        stop()
        shot = null
        frame = null
        painter.setBitmap(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) for (layer in layers) layer.discard()
        layers.clear()
        hosts.clear()
    }

    private fun copy() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val view = surface() ?: return
        val holder = view.holder?.surface?.takeIf { it.isValid } ?: return
        if (view.width <= 0 || view.height <= 0 || !view.isShown) return
        val window = root.rootView
        if (window.width <= 0 || window.height <= 0) return
        val small = reuse(frame, view.width / SCALE, view.height / SCALE).also { frame = it }
        // Where the picture stands in the window, through every scale and move on the surface and
        // its parents (the zoom and the shapes scale it): the same window space the pieces place
        // their patches in with getLocationInWindow.
        toWindow.reset()
        view.transformMatrixToGlobal(toWindow)
        window.getLocationOnScreen(origin)
        toWindow.postTranslate(-origin[0].toFloat(), -origin[1].toFloat())
        toWindow.postScale(1f / SCALE, 1f / SCALE)
        placed.set(0f, 0f, view.width.toFloat(), view.height.toFloat())
        toWindow.mapRect(placed)
        val at = RectF(placed)
        try {
            PixelCopy.request(holder, small, { result ->
                if (result != PixelCopy.SUCCESS || !running) return@request
                val target = reuse(shot, window.width / SCALE, window.height / SCALE)
                if (target !== shot) painter.setBitmap(target)
                painter.drawColor(Color.BLACK)
                painter.drawBitmap(small, null, at, FILTER)
                shot = target
                for (host in hosts) host.invalidate()
            }, main)
        } catch (_: IllegalArgumentException) {
            // A surface released between the check and the copy: the next tick tries again.
        }
    }

    private fun reuse(old: Bitmap?, width: Int, height: Int): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        return old?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    internal companion object {
        /** How much smaller than the screen the copy is. */
        const val SCALE = 8

        /** How often the picture is copied while the controls are up. */
        const val EVERY_MS = 250L

        val FILTER = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}

/**
 * One glass piece's blur: its patch of [PlayerGlass.shot], blurred by [Frost.Blur] and clipped to
 * the piece's shape, drawn under the piece's fill. Draws nothing until a copy has landed, or on a
 * canvas that is not hardware drawn (where a RenderNode cannot go).
 */
@RequiresApi(Build.VERSION_CODES.S)
private class BlurBehind(private val host: View, private val glass: PlayerGlass, private val oval: Boolean) : Drawable() {
    // Made on the first hardware draw: a software canvas (a test's, a screenshot's) never needs one.
    private var node: RenderNode? = null
    private val clip = Path()
    private val box = RectF()
    private val at = IntArray(2)
    private var radius = -1f

    /** Lets the render node and the frame it recorded go ([PlayerGlass.release]). */
    fun discard() {
        node?.discardDisplayList()
        node = null
    }

    override fun draw(canvas: Canvas) {
        val shot = glass.shot ?: return
        val b = bounds
        if (!canvas.isHardwareAccelerated || b.isEmpty) return
        val blur = Frost.Blur.value * host.resources.displayMetrics.density
        // No radius (Blur at 0): the fill alone, as below Android 12.
        if (blur <= 0f) return
        // The patch reaches a blur's width past the piece, so its edge blurs the picture beside it.
        val reach = blur.toInt()
        val width = b.width() + 2 * reach
        val height = b.height() + 2 * reach
        val node = node ?: RenderNode("glass").also { node = it }
        node.setPosition(0, 0, width, height)
        if (blur != radius) {
            node.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
            radius = blur
        }
        host.getLocationInWindow(at)
        val recording = node.beginRecording(width, height)
        recording.translate(-(at[0] + b.left - reach).toFloat(), -(at[1] + b.top - reach).toFloat())
        recording.scale(PlayerGlass.SCALE.toFloat(), PlayerGlass.SCALE.toFloat())
        recording.drawBitmap(shot, 0f, 0f, PlayerGlass.FILTER)
        node.endRecording()
        box.set(b)
        clip.reset()
        if (oval) clip.addOval(box, Path.Direction.CW) else clip.addRoundRect(box, box.height() / 2f, box.height() / 2f, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.translate((b.left - reach).toFloat(), (b.top - reach).toFloat())
        canvas.drawRenderNode(node)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
