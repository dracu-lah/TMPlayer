package com.tmplayer.desktop.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SourceOrder

/**
 * A press or a key on this card arms its list's own order for the player (GitHub 72), ahead of
 * whatever it opens: the card, its Play button or its menu. An empty [order] arms nothing.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.armsSourceOrder(item: MediaItem, order: () -> List<MediaItem>): Modifier =
    onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { SourceOrder.arm(item, order()) }
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) SourceOrder.arm(item, order())
            false
        }
