package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.isTouch

/**
 * A search chip's choices under a remote: the panel every television picker uses, as a chat's Sort
 * menu ([VideoSortSheet]) does, in place of the popover a phone and a computer grow out of the chip.
 * The remote starts on the line in force and cannot leave; OK or Back closes it, back on the chip.
 */
@Composable
internal fun TvLibraryChipSheet(view: LibraryView) {
    val browse = view.browse
    val picker = openLibraryChipChoices(view.result, browse.query, { browse.query = it }, browse.menu) ?: return
    val chosen = remember { FocusRequester() }
    // A value in force that the answer no longer lists leaves the remote on the first line.
    val start = picker.choices.indexOfFirst { it.value == picker.selected }.coerceAtLeast(0)
    ChoiceSheet(title = picker.title, onDismiss = browse.menu::close, onClose = browse.menu::close, ignoreRelease = !isTouch()) {
        ChoiceList {
            picker.choices.forEachIndexed { index, choice ->
                ChoiceLine(
                    choice.label,
                    modifier = if (index == start) Modifier.focusRequester(chosen) else Modifier,
                    selected = choice.value == picker.selected,
                    onClick = { picker.onPick(choice.value) },
                )
            }
        }
        FocusOnOpen(chosen)
    }
}
