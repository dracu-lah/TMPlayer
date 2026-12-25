package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.tmplayer.data.Accounts
import com.tmplayer.data.Thumbnails
import kotlinx.coroutines.delay

/*
 * A chat's sharper picture, for the few tiles drawn well over Telegram's small photo. The small one
 * is drawn at once; the big one is fetched when the tile has stayed and the remote is at rest,
 * decoded to the drawn size and no larger, and replaces it where it stands.
 */

/** The side of Telegram's small profile photo. */
private const val SMALL_PHOTO_PX = 160

/** How long a tile stays, with nothing pressed, before its big photo is asked for. */
internal const val PHOTO_REST_MS = 600L

/** The big photo's file id for a tile [drawnPx] wide, or 0 where the small one is enough. */
internal fun bigPhotoFor(bigFileId: Int, drawnPx: Int): Int =
    if (bigFileId > 0 && drawnPx > SMALL_PHOTO_PX * 6 / 5) bigFileId else 0

/** The big photo once it has arrived, else null: the caller's small one stays. */
@Composable
internal fun rememberSharpChatPhoto(
    bigFileId: Int,
    drawnPx: Int,
    quietFor: () -> Long,
    load: suspend (Int, Int) -> ImageBitmap? = { id, px -> Thumbnails.profileBig(id, px, urgent = false) },
): ImageBitmap? {
    val id = bigPhotoFor(bigFileId, drawnPx)
    val profile = Accounts.stamp
    var sharp by remember(id, drawnPx, profile) { mutableStateOf(Thumbnails.peekProfileBig(id, drawnPx)) }
    LaunchedEffect(id, drawnPx, profile) {
        if (id == 0 || sharp != null) return@LaunchedEffect
        var wait = PHOTO_REST_MS
        while (wait > 0) {
            delay(wait)
            wait = PHOTO_REST_MS - quietFor()
        }
        sharp = load(id, drawnPx)
    }
    return sharp
}
