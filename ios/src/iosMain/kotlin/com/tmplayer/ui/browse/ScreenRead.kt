package com.tmplayer.ui.browse

import android.content.Intent
import androidx.compose.ui.Modifier

/** The Android television's launch extra that keeps the accessibility tree; iOS has no such thing. */
internal object ScreenSemantics {
    fun note(intent: Intent?) = Unit
}

/** The Android television's accessibility check; iOS keeps its content for VoiceOver, always. */
internal fun Modifier.hideUnreadContent(): Modifier = this
