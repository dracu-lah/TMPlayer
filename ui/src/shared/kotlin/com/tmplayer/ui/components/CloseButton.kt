package com.tmplayer.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

/** The tag of every [CloseButton], for tests. */
const val CLOSE_BUTTON_TAG = "close-button"

/**
 * The one way out of a sheet, a panel or a dialog. A television always gets a text pill, 48 dp high,
 * which the caller places last in the focus order (Back closes too). A phone or a computer gets a
 * text button; [tight] places (a mini player, a search field, a corner over a picture) get the X
 * alone, named for a screen reader, in Material's 48 dp icon button.
 */
@Composable
fun CloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = LocalStrings.current.commonClose,
    tight: Boolean = false,
) {
    val tagged = modifier.testTag(CLOSE_BUTTON_TAG)
    when {
        // Focusable whatever the input mode, as the app's television buttons are: a sheet's first
        // focus request must land even before the first press of the remote.
        !isTouch() -> ReviewButton(label, null, onClick, ButtonKind.Quiet, tagged.focusProperties { canFocus = true })
        tight -> IconTip(label) {
            PressIconButton(onClick = onClick, modifier = tagged) { Icon(TmIcons.Close, contentDescription = label, tint = Tone.text) }
        }
        else -> TextButton(onClick = onClick, modifier = tagged.heightIn(min = 48.dp)) { Text(label, maxLines = 1) }
    }
}

/**
 * True where a sheet's content already ends in a way out of its own ("Not now", "Cancel"), so the
 * platform's sheet ([SheetHost]) adds no second one in its handle row.
 */
val LocalSheetOwnsClose = staticCompositionLocalOf { false }
