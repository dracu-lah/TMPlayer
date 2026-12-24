package com.tmplayer

import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter

/** Below Android 10 the classes naming android.graphics.BlendMode cannot be checked at install. */
internal fun warmsBlendModes(sdk: Int) = sdk < Build.VERSION_CODES.Q

/**
 * Checks Compose's blend mode class away from the main thread: the first tint otherwise pays about
 * 130 ms for it in every start. A frame that needs the class first only waits as it did before.
 */
internal fun warmBlendModes() {
    if (!warmsBlendModes(Build.VERSION.SDK_INT)) return
    // A warm-up that fails, or a thread that cannot start, costs nothing but the time it saves.
    val _ = runCatching {
        Thread({ val _ = runCatching { ColorFilter.tint(Color.Black) } }, "tm-warm").start()
    }
}
