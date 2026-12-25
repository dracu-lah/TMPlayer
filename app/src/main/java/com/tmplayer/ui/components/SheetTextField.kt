package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.HomeLayout
import com.tmplayer.ui.browse.LocalHeldWindow
import com.tmplayer.ui.browse.LocalHomeNameField
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone

/**
 * One line to type into, inside a [ChoiceSheet]: a bookmark's note, a video's name. The grey
 * [hint] in the empty field, a ring while it has the focus, Done on the keyboard is [onDone].
 *
 * On a remote it behaves as the search box does: while the keyboard is down Up and Down leave it,
 * so focus can never be trapped in a line.
 */
@Composable
fun SheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val touch = isTouch()
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .heightIn(min = if (isTouch()) 52.dp else 56.dp)
            .background(Tone.surfaceHigh, RoundedCornerShape(Corner.Medium))
            .border(if (focused) 2.dp else 1.dp, if (focused) Tone.accent else Tone.outline, RoundedCornerShape(Corner.Medium))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(hint, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            // BasicTextField does not read LocalContentColor; without a colour it paints black.
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Tone.text),
            cursorBrush = SolidColor(Tone.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = modifier
                .fillMaxWidth()
                // The hint is drawn beside the field, so TalkBack is told it here.
                .semantics { if (value.isEmpty()) contentDescription = hint }
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    val direction = when (event.key) {
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        else -> null
                    }
                    if (direction != null && !touch) {
                        if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                        true
                    } else {
                        false
                    }
                },
        )
    }
}

/**
 * My channels' editor inside [content] types its name into a [SheetTextField], which a remote can
 * leave, and Home's row menu ignores the release of the OK that was held to open it.
 */
@Composable
fun TvHomeNameField(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalHomeNameField provides { value, onValueChange, hint, onDone ->
            SheetTextField(value, onValueChange, hint, onDone)
        },
        LocalHeldWindow provides { Modifier.ignoreStrayRelease() },
        content = content,
    )
}
