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
import com.tmplayer.ui.theme.Motion

/**
 * The blur behind the player's glass (design/player-glass): the round buttons, pills and cards are
 * their XML drawables (bg_glass_disc, bg_glass_card, bg_glass_pill: [com.tmplayer.ui.theme.VideoGlass]'s
 * fill and hairline), and on Android 12 and up, where [Frost.allowed] (the viewer's Blur switch, no
 * high contrast, not a television or a low-end device), the picture under each is drawn blurred
 * behind that fill, as the phone's frosted bar blurs the page under it.
 *
 * The video goes to a SurfaceView, whose pixels never pass through the views over it, so nothing
 * over it can blur it as it draws: a [RenderEffect] only reaches what the window itself draws, and
 * the platform's blur of what lies behind (a window's background blur) blurs a whole window, not a
 * button. Instead, while the controls are up, the picture is copied ([PixelCopy]) at an eighth of
 * its size into one small frame of the window (black where the video is not), blurred once into a
 * single shared [RenderNode] with a [RenderEffect] of [Frost.Blur] scaled to that frame, and each
 * glass piece clips and draws its own patch of that shared node. While the video plays the copies
 * run at 15 fps ([FRAME_MS] after the last landed; [TV_FRAME_MS] on a television), one at a time,
 * so a slow copy only spaces them out and never queues them; one that never answers is given up
 * after [STUCK_MS] ([CopyTurn]). Paused, a copy is taken when a new frame is shown ([frameShown]:
 * a seek, a step), so the glass matches the still frame. The copies stop the moment the controls go
 * or the window is put away. Below Android 12, where a blur is not allowed or its radius is 0, the
 * glass is its fill alone.
 */
internal class PlayerGlass(private val root: View, private val playing: () -> Boolean) {

    /** The video's surface, from the activity; null while there is none (a cast, an error). */
    var surface: () -> SurfaceView? = { null }

    private val hosts = ArrayList<View>()
    private var shared: SharedBlur? = null
    private val main = Handler(Looper.getMainLooper())
    private var running = false

    /** The copy under way, if any: the next waits for it, or for [STUCK_MS] if it never answers. */
    private val turn = CopyTurn(main) { landed() }

    /** A copy was asked for while one was under way: another follows when it lands. */
    private var again = false

    /** Whether the last copy that answered succeeded. */
    private var lastOk = true

    /** The window at 1/[SCALE], black where there is no video; null until the first copy lands. */
    internal var shot: Bitmap? = null
        private set
    private var shotVersion = 0
    private var frame: Bitmap? = null

    // One canvas over [shot], pointed at a new bitmap only when the window's size changes.
    private val painter = Canvas()
    private val toWindow = Matrix()
    private val placed = RectF()
    private val origin = IntArray(2)

    private val capture = object : Runnable {
        override fun run() {
            if (!running) return
            if (turn.pending) {
                again = true
                return
            }
            // No surface to copy yet (or a copy that could not be asked for): try again a little later.
            if (!copy()) retry()
        }
    }

    /** Paused copies that failed since the last good one: three more tries, then it waits for a new frame. */
    private var failures = 0
    private var lastW = 0
    private var lastH = 0

    /** Another try after [RETRY_MS]: always while playing, [MAX_RETRIES] times while paused. */
    private fun retry() {
        if (!running) return
        if (!playing() && failures++ >= MAX_RETRIES) return
        main.postDelayed(capture, RETRY_MS)
    }

    /** A copy landed (or failed): while the video plays the next follows; paused, this was the still frame. */
    private fun landed() {
        val more = again || playing()
        again = false
        if (running && !more && !playing() && !lastOk && failures < MAX_RETRIES) {
            retry()
            return
        }
        if (running && more) main.postDelayed(capture, restMs(Motion.television))
    }

    /** Whether this device draws the blur at all: Android 12 and up, [Frost.allowed] and a radius. */
    private val enabled: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Frost.allowed && Frost.Blur.value > 0f &&
            com.tmplayer.ui.theme.systemAnimatorsEnabled(root.context)

    init {
        // The window gone (the activity destroyed): its bitmaps and render nodes go with it.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) = release()
        })
    }

    /**
     * The window changed size (a rotation, a resize): the picture on the glass was sized for the old
     * one, so a copy is forced even paused, when no copies run.
     */
    private val resized = View.OnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
        val w = r - l
        val h = b - t
        if (w == lastW && h == lastH) return@OnLayoutChangeListener
        val first = lastW == 0
        lastW = w
        lastH = h
        if (first || !running) return@OnLayoutChangeListener
        failures = 0
        main.removeCallbacks(capture)
        main.post(capture)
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
        }
    }

    /** The controls came up: copy the picture now and, while it plays, again after each copy lands. */
    fun start() {
        if (running || !enabled || hosts.isEmpty()) return
        running = true
        failures = 0
        root.addOnLayoutChangeListener(resized)
        main.post(capture)
    }

    /** The controls went, or the window was put away: no more copies. The last frame stays for the fade out. */
    fun stop() {
        running = false
        root.removeOnLayoutChangeListener(resized)
        turn.cancel()
        again = false
        main.removeCallbacks(capture)
    }

    /** The video started or stopped: copies again while it plays, one last copy when it stops. */
    fun playingChanged() {
        if (!running) return
        failures = 0
        main.removeCallbacks(capture)
        main.post(capture)
    }

    /**
     * A new frame is on the screen while the controls are up: after a seek or a step while paused,
     * when no copies run. While playing the running copies already follow it.
     */
    fun frameShown() {
        if (!running || playing()) return
        failures = 0
        main.removeCallbacks(capture)
        main.post(capture)
    }

    /**
     * For good: no more copies, the frames and the shared render node let go. The pieces keep
     * their fill, and their blur layer draws nothing from here on.
     */
    fun release() {
        stop()
        shot = null
        shotVersion = 0
        frame = null
        painter.setBitmap(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            shared?.discard()
            shared = null
        }
        hosts.clear()
    }

    /** Returns the single pre-blurred [RenderNode] for [shot], updating it only when [shot] or [blurPx] changes. */
    @RequiresApi(Build.VERSION_CODES.S)
    internal fun sharedNode(blurPx: Float): RenderNode? {
        val current = shot ?: return null
        val holder = shared ?: SharedBlur().also { shared = it }
        return holder.nodeFor(current, shotVersion, blurPx)
    }

    /** Installs a frame directly for unit tests without needing a live SurfaceView/PixelCopy. */
    internal fun setShotForTest(bitmap: Bitmap) {
        shot = bitmap
        shotVersion += 1
    }

    /** How many times the shared [RenderNode] has been recorded (for unit tests). */
    internal val blurRecordings: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) shared?.recordings ?: 0 else 0

    /** Asks for one copy of the picture; false when there is nothing to copy now. */
    private fun copy(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val view = surface() ?: return false
        val holder = view.holder?.surface?.takeIf { it.isValid } ?: return false
        if (view.width <= 0 || view.height <= 0 || !view.isShown) return false
        val window = root.rootView
        if (window.width <= 0 || window.height <= 0) return false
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
        val mine = turn.begin()
        try {
            PixelCopy.request(holder, small, { result ->
                // Stopped, or given up as stuck, while the copy was under way: this answer is stale.
                if (!turn.end(mine)) return@request
                lastOk = result == PixelCopy.SUCCESS
                if (lastOk) {
                    failures = 0
                    val target = reuse(shot, window.width / SCALE, window.height / SCALE)
                    if (target !== shot) painter.setBitmap(target)
                    painter.drawColor(Color.BLACK)
                    painter.drawBitmap(small, null, at, FILTER)
                    shot = target
                    shotVersion += 1
                    for (host in hosts) host.invalidate()
                }
                landed()
            }, main)
        } catch (_: IllegalArgumentException) {
            // A surface released between the check and the copy: the next try asks again.
            turn.cancel()
            return false
        }
        return true
    }

    private fun reuse(old: Bitmap?, width: Int, height: Int): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        return old?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    internal companion object {
        /** How much smaller than the screen the copy is. */
        const val SCALE = 8

        /**
         * The rest between one copy landing and the next being asked for while the video plays:
         * about 15 copies a second, keeping GPU blur work low so 120 Hz UI and video stay smooth.
         */
        const val FRAME_MS = 66L

        /**
         * The same rest on a television, half the pace ([Frost.allowed] keeps the blur off a
         * television today; this holds if that changes).
         */
        const val TV_FRAME_MS = 132L

        /** A copy that has not answered by now never will (its surface torn down, the engine switched). */
        const val STUCK_MS = 500L

        fun restMs(television: Boolean): Long = if (television) TV_FRAME_MS else FRAME_MS

        /** How soon a copy is tried again when there was no surface to copy. */
        const val RETRY_MS = 250L

        /** How many times a paused copy that failed is asked for again. */
        const val MAX_RETRIES = 3

        val FILTER = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}

/**
 * One copy at a time for [PlayerGlass]: [begin] hands out a ticket, and only the answer to the
 * latest counts ([end]). A copy that never answers is given up after [PlayerGlass.STUCK_MS] and
 * [onGiveUp] carries on as if it had landed, so the copies never stop waiting on it.
 */
internal class CopyTurn(private val handler: Handler, private val onGiveUp: () -> Unit) {
    private var ticket = 0

    var pending = false
        private set

    private val giveUp = Runnable {
        if (!pending) return@Runnable
        cancel()
        onGiveUp()
    }

    fun begin(): Int {
        handler.removeCallbacks(giveUp)
        pending = true
        ticket += 1
        handler.postDelayed(giveUp, PlayerGlass.STUCK_MS)
        return ticket
    }

    /** True when [ticket] is the copy under way: its answer counts, and the turn is free again. */
    fun end(ticket: Int): Boolean {
        if (!pending || ticket != this.ticket) return false
        handler.removeCallbacks(giveUp)
        pending = false
        return true
    }

    /** The copy under way no longer counts: its answer, if it comes, is dropped. */
    fun cancel() {
        handler.removeCallbacks(giveUp)
        pending = false
        ticket += 1
    }
}

/**
 * Single pre-blurred [RenderNode] shared across all glass views in [PlayerGlass].
 *
 * Blurs [PlayerGlass.shot] once at its 1/[PlayerGlass.SCALE] resolution into a compositing layer
 * when a new copy lands (or the blur radius changes), so every glass piece only clips and samples
 * the already-blurred node instead of running its own Gaussian blur pass.
 */
@RequiresApi(Build.VERSION_CODES.S)
private class SharedBlur {
    private var node: RenderNode? = null
    private var version = -1
    private var radius = -1f
    private var width = 0
    private var height = 0

    var recordings = 0
        private set

    fun nodeFor(shot: Bitmap, shotVersion: Int, blurPx: Float): RenderNode? {
        val scaledBlur = blurPx / PlayerGlass.SCALE
        if (scaledBlur <= 0f || shot.width <= 0 || shot.height <= 0) return null
        val current = node ?: RenderNode("player-glass").also {
            it.setUseCompositingLayer(true, PlayerGlass.FILTER)
            node = it
        }
        if (version != shotVersion || radius != scaledBlur || width != shot.width || height != shot.height) {
            current.setPosition(0, 0, shot.width, shot.height)
            if (radius != scaledBlur) {
                current.setRenderEffect(RenderEffect.createBlurEffect(scaledBlur, scaledBlur, Shader.TileMode.CLAMP))
                radius = scaledBlur
            }
            val recording = current.beginRecording(shot.width, shot.height)
            recording.drawBitmap(shot, 0f, 0f, PlayerGlass.FILTER)
            current.endRecording()
            version = shotVersion
            width = shot.width
            height = shot.height
            recordings += 1
        }
        return current
    }

    fun discard() {
        node?.discardDisplayList()
        node = null
        version = -1
        radius = -1f
        width = 0
        height = 0
    }
}

/**
 * One glass piece's blur: its clipped patch of [PlayerGlass]'s single shared blurred [RenderNode],
 * drawn under the piece's fill. Draws nothing until a copy has landed, or on a canvas that is not
 * hardware drawn (where a RenderNode cannot go).
 */
@RequiresApi(Build.VERSION_CODES.S)
private class BlurBehind(private val host: View, private val glass: PlayerGlass, private val oval: Boolean) : Drawable() {
    private val clip = Path()
    private val box = RectF()
    private val at = IntArray(2)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (!canvas.isHardwareAccelerated || b.isEmpty) return
        val blur = Frost.Blur.value * host.resources.displayMetrics.density
        // No radius (Blur at 0): the fill alone, as below Android 12.
        if (blur <= 0f) return
        val node = glass.sharedNode(blur) ?: return
        host.getLocationInWindow(at)
        box.set(b)
        clip.reset()
        if (oval) clip.addOval(box, Path.Direction.CW) else clip.addRoundRect(box, box.height() / 2f, box.height() / 2f, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.translate(-at[0].toFloat(), -at[1].toFloat())
        canvas.scale(PlayerGlass.SCALE.toFloat(), PlayerGlass.SCALE.toFloat())
        canvas.drawRenderNode(node)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
