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
    private val SOFTWARE_NAMES = listOf("llvmpipe", "softpipe", "swiftshader", "microsoft basic render")

    /** The render API the window really draws with, once [follow] has read it. */
    @Volatile
    var api: String? = null
        private set

    /** [api] is Skiko's name for the API, [rendererName] what it says about the card; both may be missing. */
    fun isSoftware(api: String?, rendererName: String?): Boolean =
        api in SOFTWARE_APIS || rendererName.orEmpty().lowercase().let { name -> SOFTWARE_NAMES.any { it in name } }

    /** Reads the window's renderer, after its first frame and again whenever Skiko falls back to another. */
    fun apply(window: androidx.compose.ui.awt.ComposeWindow, log: (String) -> Unit) {
        val now = runCatching { window.renderApi.name }.getOrNull()
        val card = runCatching { skiaLayer(window)?.renderInfo }.getOrNull()
        val software = isSoftware(now, card)
        api = now
        Motion.lowEnd = software
        log("Window renderer: ${now ?: "unknown"}, software=$software, ${card?.replace('\n', ' ')?.trim().orEmpty()}")
    }

    internal fun skiaLayer(component: Component): SkiaLayer? = when (component) {
        is SkiaLayer -> component
        is Container -> component.components.firstNotNullOfOrNull(::skiaLayer)
        else -> null
    }
}
