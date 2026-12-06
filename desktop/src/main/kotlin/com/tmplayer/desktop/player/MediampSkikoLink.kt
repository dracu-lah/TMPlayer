package com.tmplayer.desktop.player

import org.jetbrains.skiko.SkiaLayer
import javax.swing.SwingUtilities

/**
 * Proves that mediamp's picture path still links against the Skiko that Compose brought in.
 *
 * mediamp draws mpv's frames into Compose's own [SkiaLayer] and reaches Skiko internals by
 * reflection, some of them in a static initialiser. A Compose or Skiko bump that removes one does
 * not fail the build: the player window opens and dies on Play (2026-12-06, mediamp 0.5.2 asked
 * for `SkiaLayer.getRedrawer$skiko()`, which Skiko 0.156 no longer has, so desktop playback was dead).
 * [check] runs that same path without a window: the unit test and `--self-test` both call it, so a
 * mismatched pair fails CI instead of the viewer's first video.
 */
object MediampSkikoLink {

    /**
     * mediamp classes the player surface needs, loaded and initialised by name (they are Kotlin
     * internal, hence the names). A missing class or a static initialiser that throws fails here;
     * a mediamp bump that renames one fails here too, and the list follows it.
     */
    val CLASSES = listOf(
        "org.openani.mediamp.mpv.MpvMediampPlayer",
        "org.openani.mediamp.mpv.compose.MpvMediampPlayerSurface_desktopKt",
        "org.openani.mediamp.mpv.utils.SkiaLayerRedrawer",
    )

    /**
     * Initialises [CLASSES], then asks mediamp for the redrawer of a layer that was never shown,
     * which goes through the same reflection the surface uses when a video starts. Throws on any
     * failure; answers a short report.
     */
    fun check(): String {
        val loader = MediampSkikoLink::class.java.classLoader
        val classes = CLASSES.map { Class.forName(it, true, loader) }
        // A SkiaLayer is made and disposed of on the AWT thread only, as the player window does.
        if (SwingUtilities.isEventDispatchThread()) return lookUp(classes.last())
        var answer: Result<String>? = null
        SwingUtilities.invokeAndWait { answer = runCatching { lookUp(classes.last()) } }
        return answer?.getOrThrow() ?: error("the AWT thread did not run the check")
    }

    private fun lookUp(redrawerType: Class<*>): String {
        val layer = SkiaLayer()
        try {
            val access = redrawerType.getConstructor(SkiaLayer::class.java).newInstance(layer)
            // Not shown, so no redrawer yet: null, not an exception.
            val redrawer = redrawerType.getMethod("getRedrawerOrNull").invoke(access)
            return "${CLASSES.size} mediamp classes initialised, redrawer lookup ok (${redrawer?.javaClass?.simpleName ?: "none before shown"})"
        } finally {
            layer.dispose()
        }
    }
}
