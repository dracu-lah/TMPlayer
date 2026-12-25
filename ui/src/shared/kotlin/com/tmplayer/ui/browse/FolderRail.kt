package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing

/** The width of the television's rail of chats' scopes and folders, on Choose chats and on Chats. */
internal val RAIL_WIDTH = 210.dp

/** One entry of the Chats page's rail; a null [id] is All chats, a null [count] is not known yet. */
@androidx.compose.runtime.Immutable
data class RailFolder(val id: Int?, val label: String, val mark: com.tmplayer.data.FolderMark?, val count: String?)

/**
 * The television's Chats page rail: All chats and the viewer's folders. Moving over it reads
 * nothing; OK, or the key towards the list, calls [onOpen], which says whether it took the key.
 * It moves the remote only when the remote is already in it: [chosenFocus] stands on the chosen
 * entry, and a folder deleted under the remote hands it there.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChatFolderRail(
    folders: List<RailFolder>,
    chosen: Int?,
    chosenFocus: FocusRequester,
    onOpen: (Int?) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var standing by remember { mutableStateOf<Int?>(null) }
    var inside by remember { mutableStateOf(false) }
    val ids = folders.map { it.id }
    // Read as the list changes, before the removed entry drops the focus and says so.
    val lost = remember(ids) { inside && standing !in ids }
    LaunchedEffect(ids) {
        if (lost) {
            withFrameNanos { }
            val _ = runCatching { chosenFocus.requestFocus() }
        }
    }
    Column(
        modifier
            .width(RAIL_WIDTH)
            .onFocusChanged { inside = it.hasFocus }
            .focusRestorer(chosenFocus)
            .focusGroup()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        folders.forEachIndexed { index, folder ->
            key(folder.id) {
                RailEntry(
                    label = folder.label,
                    icon = if (folder.mark == null) com.tmplayer.ui.icons.TmIcons.Chats else null,
                    mark = folder.mark,
                    detail = folder.count,
                    chosen = folder.id == chosen,
                    dim = false,
                    onClick = { val _ = onOpen(folder.id) },
                    modifier = Modifier
                        .then(if (folder.id == chosen) Modifier.focusRequester(chosenFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) standing = folder.id }
                        // Nothing lies past the rail's outer side or under its last entry.
                        .focusProperties {
                            if (rtl) right = FocusRequester.Cancel else left = FocusRequester.Cancel
                            if (index == folders.lastIndex) down = FocusRequester.Cancel
                        }
                        .onPreviewKeyEvent { event ->
                            val towardsList = if (rtl) Key.DirectionLeft else Key.DirectionRight
                            event.type == KeyEventType.KeyDown && event.key == towardsList && onOpen(folder.id)
                        },
                )
            }
        }
    }
}

/** One stop of the television's rail: a scope (marked when it is the one shown) or Search. */
@Composable
internal fun RailEntry(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    mark: com.tmplayer.data.FolderMark? = null,
    detail: String?,
    chosen: Boolean,
    dim: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val round = RoundedCornerShape(com.tmplayer.ui.theme.Corner.Medium)
    val ink = when {
        focused -> Tone.onFocusFill
        dim -> Tone.muted
        else -> Tone.text
    }
    Row(
        modifier
            .fillMaxWidth()
            .tvPressScale(interactions)
            .clip(round)
            .background(if (focused) Tone.focusFill else if (chosen) Tone.surface else Color.Transparent)
            .focusRing(focused, round)
            .semantics(mergeDescendants = true) { selected = chosen }
            .clickable(interactionSource = interactions, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp), // size-ok: the rail row as Add chats drew it
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mark != null) {
            com.tmplayer.ui.components.FolderMarkTile(mark, 24.dp)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) Tone.onFocusFill else Tone.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
