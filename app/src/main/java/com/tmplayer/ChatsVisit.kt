package com.tmplayer

import android.app.Activity
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.tmplayer.data.ChatsTab

/**
 * Whether an activity stopping ends the visit to Chats. It does when the main window is left, even
 * with the player's small window still playing; not for a rotation, and not while our own full
 * player covers it.
 */
internal fun chatsVisitEndsOnStop(main: Boolean, rotating: Boolean, playerOver: Boolean): Boolean =
    main && !rotating && !playerOver

/** The recents picture would show the chat list past its PIN. */
internal fun hidesFromRecents(mode: ChatsTab, chatsUp: Boolean): Boolean = mode == ChatsTab.Pin && chatsUp

/**
 * No picture in recents while [hidesFromRecents]; screenshots still work. Android 13 and later:
 * older versions can only forbid screenshots too, so they keep the picture.
 */
@Composable
internal fun HideChatsFromRecents(mode: ChatsTab, chatsUp: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val activity = LocalContext.current as? Activity ?: return
    val hide = hidesFromRecents(mode, chatsUp)
    DisposableEffect(activity, hide) {
        activity.setRecentsScreenshotEnabled(!hide)
        onDispose { activity.setRecentsScreenshotEnabled(true) }
    }
}
