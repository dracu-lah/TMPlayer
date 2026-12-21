package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

const val SUBTITLE_QUERY_TAG = "subtitle-query"
const val SUBTITLE_SEARCH_TAG = "subtitle-search"

/**
 * The query box and Search button of the online subtitle search. On a television the system
 * keyboard used to stay up with no way out: Back and Enter brought it back and the results could
 * not be reached. Now Back in the box closes the keyboard and puts the remote on Search (the next
 * Back leaves the sheet), Enter or the keyboard's Search key closes it, runs [onSearch] and puts
 * the remote on Search, and the arrows leave the box (the results fill the focus once they load).
 */
@Composable
fun SubtitleQueryField(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    searchLabel: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val searchButton = remember { FocusRequester() }
    fun leaveBox(search: Boolean) {
        keyboard?.hide()
        val _ = runCatching { searchButton.requestFocus() }
        if (search) onSearch()
    }
    Row(
        modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text(hint, maxLines = 1) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { leaveBox(search = true) }),
            modifier = Modifier
                .weight(1f)
                .testTag(SUBTITLE_QUERY_TAG)
                .onPreviewKeyEvent { event ->
                    // While the TV keyboard is up it takes these keys first, so one that arrives
                    // here means the keyboard is down: the box must not keep them or the remote is
                    // trapped (a one line field has nowhere to send an arrow).
                    val direction = when (event.key) {
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionLeft -> FocusDirection.Left
                        Key.DirectionRight -> FocusDirection.Right
                        else -> null
                    }
                    when {
                        direction != null -> {
                            if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                            true
                        }
                        event.key == Key.Back -> {
                            if (event.type == KeyEventType.KeyUp) leaveBox(search = false)
                            true
                        }
                        event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                            if (event.type == KeyEventType.KeyUp) leaveBox(search = true)
                            true
                        }
                        else -> false
                    }
                },
        )
        PressTonalButton(
            onClick = onSearch,
            modifier = Modifier.focusRequester(searchButton).testTag(SUBTITLE_SEARCH_TAG),
        ) {
            Text(searchLabel, maxLines = 1)
        }
    }
}
