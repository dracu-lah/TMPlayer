package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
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
 * reads the same as a live one; the copies stop the moment the controls go. Below Android 12, or
 * where a blur is not allowed, the glass is its fill alone.
 */
internal class PlayerGlass(private val root: View) {

    /** The video's surface, from the activity; null while there is none (a cast, an error). */
    var surface: () -> SurfaceView? = { null }

    private val hosts = ArrayList<View>()
    private val main = Handler(Looper.getMainLooper())
    private var running = false

    /** The window at 1/[SCALE], black where there is no video; null until the first copy lands. */
    internal var shot: Bitmap? = null
        private set
    private var frame: Bitmap? = null

    private val capture = object : Runnable {
        override fun run() {
            if (!running) return
            copy()
            main.postDelayed(this, EVERY_MS)
        }
    }

    /** Whether this device draws the blur at all: Android 12 and up, and [Frost.allowed]. */
    private val enabled: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Frost.allowed

    /**
     * Puts a blur layer under each view's own glass background. [oval] views are round buttons; the
     * rest are pills and cards, rounded by half their height. Nothing below Android 12.
     */
    fun attach(views: List<View>, oval: (View) -> Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        for (view in views) {
            val own = view.background ?: continue
            view.background = LayerDrawable(arrayOf(BlurBehind(view, this, oval(view)), own))
            hosts += view
        }
    }

    /** The controls came up: copy the picture now and every [EVERY_MS] while they stay. */
    fun start() {
        if (running || !enabled || hosts.isEmpty()) return
        running = true
        main.post(capture)
    }

    /** The controls went: no more copies. The last frame stays for the fade out. */
    fun stop() {
        running = false
        main.removeCallbacks(capture)
    }

    private fun copy() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val view = surface() ?: return
        val holder = view.holder?.surface?.takeIf { it.isValid } ?: return
        if (view.width <= 0 || view.height <= 0 || !view.isShown) return
        val window = root.rootView
        if (window.width <= 0 || window.height <= 0) return
        val small = reuse(frame, view.width / SCALE, view.height / SCALE).also { frame = it }
        val at = IntArray(2)
        view.getLocationInWindow(at)
        val placed = RectF(
            at[0].toFloat() / SCALE,
            at[1].toFloat() / SCALE,
            (at[0] + view.width * view.scaleX) / SCALE,
            (at[1] + view.height * view.scaleY) / SCALE,
        )
        try {
            PixelCopy.request(holder, small, { result ->
                if (result != PixelCopy.SUCCESS || !running) return@request
                val target = reuse(shot, window.width / SCALE, window.height / SCALE)
                Canvas(target).apply {
                    drawColor(Color.BLACK)
                    drawBitmap(small, null, placed, FILTER)
                }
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

    override fun draw(canvas: Canvas) {
        val shot = glass.shot ?: return
        val b = bounds
        if (!canvas.isHardwareAccelerated || b.isEmpty) return
        val blur = Frost.Blur.value * host.resources.displayMetrics.density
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
