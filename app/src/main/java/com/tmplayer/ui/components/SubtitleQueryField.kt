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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

const val SUBTITLE_QUERY_TAG = "subtitle-query"
const val SUBTITLE_SEARCH_TAG = "subtitle-search"

/**
 * The query box and Search button of the online subtitle search. On a television the box follows
 * [state] ([tvField]): focus alone raises no keyboard, OK opens it, Back closes it and stays, the
 * keyboard's Search (or Enter) closes it, runs [onSearch] and puts the remote on Search, and the
 * arrows leave the box (the results fill the focus once they load).
 */
@Composable
fun SubtitleQueryField(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    searchLabel: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    state: TvFieldState = rememberTvFieldState(),
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val searchButton = remember { FocusRequester() }
    fun search() {
        keyboard?.hide()
        state.close()
        val _ = runCatching { searchButton.requestFocus() }
        onSearch()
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
            readOnly = !state.typing,
            placeholder = { Text(hint, maxLines = 1) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier
                .weight(1f)
                .testTag(SUBTITLE_QUERY_TAG)
                .tvField(state, onDone = ::search),
        )
        PressTonalButton(
            onClick = onSearch,
            modifier = Modifier.focusRequester(searchButton).testTag(SUBTITLE_SEARCH_TAG),
        ) {
            Text(searchLabel, maxLines = 1)
        }
    }
}
