package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import com.tmplayer.data.CoverSize
import com.tmplayer.data.SettingsStore
import kotlin.concurrent.Volatile

/**
 * The television's cover size ([CoverSize]) for everything drawn in the theme. Always
 * [CoverSize.Normal] on a phone, a tablet, the desktop and wherever a screen is drawn outside the
 * app's theme (a preview test), so only a television that chose another size sees one.
 */
val LocalCoverSize = compositionLocalOf { CoverSize.DEFAULT }

/**
 * The stored cover size as state. It starts from the last size seen in this process rather than
 * from Normal, so a screen opened after the first one does not draw at one size and jump to the
 * other; the very first frame of a cold start is Normal and then corrects, as nothing here waits on
 * the settings file (a television's cold start is slow enough already).
 */
@Composable
fun rememberCoverSize(settings: SettingsStore): State<CoverSize> {
    val state = settings.coverSize.collectAsState(initial = CoverSizeMemory.last)
    CoverSizeMemory.last = state.value
    return state
}

private object CoverSizeMemory {
    @Volatile var last: CoverSize = CoverSize.DEFAULT
}
