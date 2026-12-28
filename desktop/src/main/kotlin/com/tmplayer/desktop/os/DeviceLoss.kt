package com.tmplayer.desktop.os

import com.tmplayer.platform.Logger
import org.jetbrains.skiko.GraphicsApi
import org.jetbrains.skiko.SkiaLayer

/** Skiko's Direct3D swap chain, as the patched `Direct3DContextHandler` drives it. */
interface SwapChain {
    /** Whether the size differs from the last one asked, which it remembers, or a surface is missing. */
    fun needsSurfaces(width: Int, height: Int): Boolean

    fun closeSurfaces()

    fun flushContext()

    /** True when the swap chain was made just now. */
    fun resize(width: Int, height: Int): Boolean

    fun makeSurface(index: Int, width: Int, height: Int)

    fun initFence()

    fun useBackBuffer()

    /** Skiko's `RenderException`, which Kotlin outside Skiko cannot name. */
    fun lost(message: String): RuntimeException
}

/**
 * Turns a lost Direct3D device into Skiko's own `RenderException` before Skiko asks the swap chain
 * for a buffer: it ignores the error there and calls the null pointer it got, which ends the
 * process. The exception instead disposes the renderer and starts the next one.
 *
 * [reason] is 0 while the device is well. [device] tells one device from another: Direct3D hands the
 * lost one out again while anything still holds it, and asking for it then is no use.
 */
class DeviceLoss(
    private val reason: () -> Int,
    private val device: () -> Long,
    private val retryDirect3d: () -> Unit,
    private val session: Session = Session.shared,
) {
    /** What outlives a renderer: how often Direct3D was asked for again, and why the device was lost. */
    class Session {
        var retries = 0
        var lostDevice = 0L

        /** The last loss not yet told to the log, or 0. */
        @Volatile
        var lastReason = 0

        companion object {
            val shared = Session()
        }
    }

    /** What `initCanvas` does, with the device asked before each step that would die on a lost one. */
    fun draw(chain: SwapChain, width: Int, height: Int, buffers: Int) {
        check(chain)
        if (chain.needsSurfaces(width, height)) {
            chain.closeSurfaces()
            chain.flushContext()
            val fresh = chain.resize(width, height)
            for (index in 0 until buffers) {
                check(chain)
                chain.makeSurface(index, width, height)
            }
            if (fresh) chain.initFence()
        }
        chain.useBackBuffer()
    }

    private fun check(chain: SwapChain) {
        val why = reason()
        if (why == 0) return
        val lost = device()
        if (lost != session.lostDevice && session.retries < MOST_RETRIES) {
            session.retries++
            retryDirect3d()
        }
        session.lostDevice = lost
        session.lastReason = why
        val line = "Graphics device lost (0x${Integer.toHexString(why)})"
        Logger.w(TAG, line)
        throw chain.lost(line)
    }

    companion object {
        private const val TAG = "Window"
        private const val MOST_RETRIES = 2

        /** For [redrawer], the Direct3D renderer of [layer]. Without a reading it never throws. */
        @JvmStatic
        fun of(layer: SkiaLayer, redrawer: Any): DeviceLoss {
            val gpu = GpuDevice.of(redrawer)
            return DeviceLoss(
                reason = { if (gpu == null) 0 else runCatching(gpu::removedReason).getOrDefault(0) },
                device = { gpu?.address ?: 0L },
                retryDirect3d = { askForDirect3d(layer) },
            )
        }

        /** Puts Direct3D first among the renderers Skiko falls back to, so the next one is a new device. */
        private fun askForDirect3d(layer: SkiaLayer) {
            runCatching {
                fun Any.field(owner: Class<*>, name: String) = owner.getDeclaredField(name).apply { isAccessible = true }.get(this)
                val manager = checkNotNull(layer.field(SkiaLayer::class.java, "redrawerManager"))
                @Suppress("UNCHECKED_CAST")
                val queue = manager.field(manager.javaClass, "fallbackRenderApiQueue") as MutableList<GraphicsApi>
                queue.add(0, GraphicsApi.DIRECT3D)
            }.onFailure { Logger.w(TAG, "Cannot ask Skiko for Direct3D again: ${it.javaClass.simpleName}") }
        }
    }
}
