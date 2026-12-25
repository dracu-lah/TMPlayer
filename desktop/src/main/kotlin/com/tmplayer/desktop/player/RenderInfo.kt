package com.tmplayer.desktop.player

import java.util.concurrent.atomic.AtomicBoolean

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
