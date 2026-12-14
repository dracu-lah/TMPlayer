package com.tmplayer.player

import com.tmplayer.data.MediaItem
import com.tmplayer.ui.components.SensitiveGate

/**
 * Whether the media session (notification, lock screen) names no video and shows the app's own
 * icon: the app lock asks on open, or [item] is 18+ and [SensitiveGate] still hides it (LG7).
 */
internal fun sessionNeutral(sessionPrivate: Boolean, item: MediaItem): Boolean = sessionPrivate || SensitiveGate.hidden(item)
