package com.tmplayer.desktop.os

import com.tmplayer.ui.theme.Motion
import org.jetbrains.skiko.SkiaLayer
import java.awt.Component
import java.awt.Container

/**
 * Whether the window is drawn by the processor rather than a graphics card (a virtual machine, a
 * missing driver). There every frame costs a core, so the blur goes and Home's hero stops turning
 * by itself ([Motion.lowEnd]).
 */
internal object RenderCheck {
    private val SOFTWARE_APIS = setOf("SOFTWARE_COMPAT", "SOFTWARE_FAST")
    private val CARD_KEYS = listOf("Video card:", "Model:")
    private val SOFTWARE_NAMES = listOf("llvmpipe", "softpipe", "swiftshader", "microsoft basic render")

    /** The render API the window really draws with, once [follow] has read it. */
    @Volatile
    var api: String? = null
        private set

    /** The graphics card's name as Skiko says it, once [apply] has read it. */
    @Volatile
    var card: String? = null
        private set

    private var window = java.lang.ref.WeakReference<java.awt.Window>(null)

    /** The graphics card in Skiko's render info: `Video card:` for Direct3D and Metal, `Model:` for OpenGL. */
    fun cardName(info: String?): String? = info.orEmpty().lineSequence()
        .firstNotNullOfOrNull { line -> CARD_KEYS.firstOrNull(line::startsWith)?.let { line.removePrefix(it).trim() } }
        ?.takeIf { it.isNotEmpty() && it != "null" }

    /** The refresh rate of the window's display: what LinuxDisplayRate measured, else what Java says. */
    fun displayHz(): Double? = System.getProperty("tmplayer.display.hz")?.toDoubleOrNull()
        ?: runCatching { window.get()?.graphicsConfiguration?.device?.displayMode?.refreshRate?.takeIf { it > 0 }?.toDouble() }.getOrNull()

    /** The displays' rates, the window's size and its scale, for the log. */
    private fun screens(window: java.awt.Window): String = runCatching {
        val all = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
            .joinToString("/") { it.displayMode.refreshRate.takeIf { hz -> hz > 0 }?.toString() ?: "unknown" }
        "display=${displayHz() ?: "unknown"} Hz, displays=$all Hz, window=${window.width}x${window.height} " +
            "scale=${window.graphicsConfiguration?.defaultTransform?.scaleX}"
    }.getOrDefault("display=unknown")

    /** [api] is Skiko's name for the API, [rendererName] what it says about the card; both may be missing. */
    fun isSoftware(api: String?, rendererName: String?): Boolean =
        api in SOFTWARE_APIS || rendererName.orEmpty().lowercase().let { name -> SOFTWARE_NAMES.any { it in name } }

    /** Reads the window's renderer, after its first frame and again whenever Skiko falls back to another. */
    fun apply(window: androidx.compose.ui.awt.ComposeWindow, log: (String) -> Unit) {
        val now = runCatching { window.renderApi.name }.getOrNull()
        val card = runCatching { skiaLayer(window)?.renderInfo }.getOrNull()
        val software = isSoftware(now, card)
        api = now
        this.window = java.lang.ref.WeakReference(window)
        this.card = cardName(card)
        Motion.lowEnd = software
        log("Window renderer: ${now ?: "unknown"}, software=$software, ${screens(window)}, ${card?.replace('\n', ' ')?.trim().orEmpty()}")
    }

    internal fun skiaLayer(component: Component): SkiaLayer? = when (component) {
        is SkiaLayer -> component
        is Container -> component.components.firstNotNullOfOrNull(::skiaLayer)
        else -> null
    }
}
