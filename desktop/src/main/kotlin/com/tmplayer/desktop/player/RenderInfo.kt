package com.tmplayer.desktop.player

import java.util.concurrent.atomic.AtomicBoolean
import org.openani.mediamp.InternalMediampApi
import org.openani.mediamp.mpv.MPVHandle
import org.openani.mediamp.mpv.nGetFrameStateD3D11
import org.openani.mediamp.mpv.nGetFrameStateMacos
import org.openani.mediamp.mpv.nGetFrameStateOpenGL
import org.openani.mediamp.mpv.nGetFrameStateWindowsOpenGL

/**
 * One log line, once per run, on the first open: which Skiko render API the window draws with and which
 * mediamp surface backend carries the frames. A Windows report then shows whether the picture
 * fell back to software or to a D3D11 readback (a CPU copy per frame) without a reproduction.
 */
internal object RenderInfo {
    private val logged = AtomicBoolean(false)

    /** True the first time only. */
    fun claim(): Boolean = logged.compareAndSet(false, true)

    fun line(env: String?, prop: String?, skikoApi: String, backend: String): String =
        "Render: SKIKO_RENDER_API=${env ?: "unset"} skiko.renderApi=${prop ?: "unset"} skiko=$skikoApi mediamp surface=$backend"

    /** Reads the live values; never throws, a missing piece reads as "unknown". */
    fun describe(player: Any?): String {
        val api = com.tmplayer.desktop.os.RenderCheck.api ?: "unknown"
        val backend = surface(player) ?: "unknown"
        return line(System.getenv("SKIKO_RENDER_API"), System.getProperty("skiko.renderApi"), api, backend)
    }

    /** mediamp's own name for what carries the frames ("D3D12", "D3D11 readback"), else the backend's class. */
    fun surface(player: Any?): String? = runCatching { rendererName(player) ?: backendName(player) }.getOrNull()

    private fun rendererName(player: Any?): String? = player?.javaClass?.methods
        ?.firstOrNull { it.name.startsWith("getRendererName") && it.parameterCount == 0 }
        ?.invoke(player) as? String

    /** The class of the surface backend mediamp attached, by reflection (its API is internal). */
    private fun backendName(player: Any?): String? {
        if (player == null) return null
        val cls = player.javaClass
        cls.methods.firstOrNull { it.name.startsWith("getRingBackend") && it.parameterCount == 0 }?.let { m ->
            m.invoke(player)?.let { return it.javaClass.simpleName }
        }
        val f = generateSequence<Class<*>>(cls) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .firstOrNull { it.name == "backendSelection" } ?: return null
        f.isAccessible = true
        return f.get(player)?.toString()
    }
}

/**
 * mediamp's packed frame state for [FramePacing], read straight from its native call: the handle's
 * id is looked up once, so a read per drawn frame allocates nothing. The id is safe to use after
 * the handle closes (mediamp never reuses one).
 */
internal class FrameState(private val id: Long) {
    constructor(handle: MPVHandle) : this(idOf(handle))

    /** Which native call carries this surface's frames; [NONE] until its name is known. */
    @Volatile
    private var path = NONE

    fun wantsSurface(): Boolean = path == NONE

    /** [surface] is [RenderInfo.surface]'s name. */
    fun surface(surface: String?) {
        path = pathOf(surface)
    }

    /** The state now, or 0 (which counts for nothing) when it cannot be read. */
    @OptIn(InternalMediampApi::class)
    fun read(): Long = if (id == 0L) {
        0L
    } else {
        when (path) {
            OPENGL -> nGetFrameStateOpenGL(id)
            WGL -> nGetFrameStateWindowsOpenGL(id)
            D3D11 -> nGetFrameStateD3D11(id)
            METAL -> nGetFrameStateMacos(id)
            else -> 0L
        }
    }

    companion object {
        const val NONE = 0
        const val OPENGL = 1
        const val WGL = 2
        const val D3D11 = 3
        const val METAL = 4

        fun pathOf(surface: String?): Int = when {
            surface == null -> NONE
            surface.startsWith("OpenGL/GLX") -> OPENGL
            surface.startsWith("OpenGL/WGL") -> WGL
            surface.startsWith("D3D") -> D3D11
            surface.startsWith("Metal") -> METAL
            else -> NONE
        }

        fun idOf(handle: MPVHandle): Long = runCatching {
            handle.javaClass.methods.first { it.name.startsWith("getPtr") && it.parameterCount == 0 }.invoke(handle) as Long
        }.getOrDefault(0L)
    }
}
