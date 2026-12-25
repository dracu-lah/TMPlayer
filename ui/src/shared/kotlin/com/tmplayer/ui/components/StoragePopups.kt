package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.LocalOnFloating
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder
import com.tmplayer.ui.theme.floatingSurface

/**
 * The two storage popups (2026-12-07), one look on every device: a bottom sheet on a phone and a
 * tablet, the desktop's centred card there, a window with large buttons on a television. Popups
 * only: nothing here is a notification, a toast or a Settings row. The rules for when each shows
 * are `StorageNudge` (core); where they may show (never over the player, a lock, the setup or
 * another window) is the host's.
 *
 * - [StorageModePopup]: "Stream videos to save space?", for an install that never chose: one body line
 *   and one hint line, "Stream" full width, then Download while playing and Ask me later side by side.
 *   All three answers are buttons (owner, 2026-12-08).
 * - [StorageSizePopup]: "Make room on this device?", when what can be cleaned up passes the limit.
 *
 * Back, a swipe, a tap outside, Escape and the desktop's X are the quiet answer ([onLater],
 * [onNotNow]). Make room has no Not now button (owner, 2026-12-08), which makes it less
 * discoverable than a button; the migration popup keeps Ask me later as one. Nothing is ever
 * changed without a press on a button. The remote lands on the first button, the one that helps.
 */
@Composable
fun StorageModePopup(
    laterOffered: Boolean,
    onSaveSpace: () -> Unit,
    onKeepVideo: () -> Unit,
    onLater: () -> Unit,
) {
    StoragePopupHost(onDismiss = onLater) { first ->
        StorageModeContent(laterOffered, onSaveSpace, onKeepVideo, onLater, first)
    }
}

/**
 * [cacheBytes] is what Clean up would open for; [freeBytes] is what the device has free (an
 * unknown disk, zero or less, leaves its line out); [switchOffered] is false once Stream is already on.
 */
@Composable
fun StorageSizePopup(
    cacheBytes: Long,
    freeBytes: Long,
    switchOffered: Boolean,
    onCleanUp: () -> Unit,
    onSwitch: () -> Unit,
    onNotNow: () -> Unit,
    onNever: () -> Unit,
) {
    StoragePopupHost(onDismiss = onNotNow) { first ->
        StorageSizeContent(cacheBytes, freeBytes, switchOffered, onCleanUp, onSwitch, onNotNow, onNever, first)
    }
}

/** [StorageModePopup]'s panel without its window, so a test draws it as it stands ([asSheet]: as the phone's sheet at the foot of the screen). */
@Composable
fun StorageModePanel(
    laterOffered: Boolean,
    onSaveSpace: () -> Unit,
    onKeepVideo: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
    asSheet: Boolean = false,
) {
    val first = remember { FocusRequester() }
    FloatingPanel(modifier, asSheet, onClose = onLater) { StorageModeContent(laterOffered, onSaveSpace, onKeepVideo, onLater, first) }
}

/** [StorageSizePopup]'s panel without its window. */
@Composable
fun StorageSizePanel(
    cacheBytes: Long,
    freeBytes: Long,
    switchOffered: Boolean,
    onCleanUp: () -> Unit,
    onSwitch: () -> Unit,
    onNotNow: () -> Unit,
    onNever: () -> Unit,
    modifier: Modifier = Modifier,
    asSheet: Boolean = false,
) {
    val first = remember { FocusRequester() }
    FloatingPanel(modifier, asSheet, onClose = onNotNow) { StorageSizeContent(cacheBytes, freeBytes, switchOffered, onCleanUp, onSwitch, onNotNow, onNever, first) }
}

@Composable
private fun StorageModeContent(
    laterOffered: Boolean,
    onSaveSpace: () -> Unit,
    onKeepVideo: () -> Unit,
    onLater: () -> Unit,
    first: FocusRequester,
) {
    val s = LocalStrings.current
    PopupText(s.storagePopupMigrationTitle, s.storagePopupMigrationBody, note = s.storagePopupMigrationNote)
    PopupButtons {
        // Stream on top; the other two answers side by side under it, equal width and height. Ask me later
        // is only on the first ask (the second is the last).
        PopupButton(s.settingsStreamSave, ButtonKind.Primary, onSaveSpace, Modifier.focusRequester(first))
        QuietAnswerRow(
            listOfNotNull(
                QuietAnswer(s.settingsStreamKeep, onKeepVideo),
                QuietAnswer(s.storagePopupMigrationLater, onLater).takeIf { laterOffered },
            ),
        )
    }
    FocusWhenUp(first, key = "storage-mode")
}

@Composable
private fun StorageSizeContent(
    cacheBytes: Long,
    freeBytes: Long,
    switchOffered: Boolean,
    onCleanUp: () -> Unit,
    onSwitch: () -> Unit,
    onNotNow: () -> Unit,
    onNever: () -> Unit,
    first: FocusRequester,
) {
    val s = LocalStrings.current
    val f = s.formatter
    val free = if (freeBytes > 0L) s.storageFree(size = f.bytes(freeBytes)) else null
    PopupText(
        s.storagePopupSizeTitle,
        s.storagePopupSizeBody(size = f.bytes(cacheBytes.coerceAtLeast(0L))),
        note = free,
    )
    PopupButtons {
        PopupButton(s.storagePopupSizeClean, ButtonKind.Primary, onCleanUp, Modifier.focusRequester(first))
        // One quiet row (owner, 2026-12-08): Switch to Stream (only while on Download while playing) and Don't ask
        // again, the clear second step, last so it is never what a careless OK lands on. Not now is the plain
        // dismiss (swipe, tap outside, Back, Esc, the desktop's X), not a button of its own.
        QuietAnswerRow(
            listOfNotNull(
                QuietAnswer(s.storagePopupSizeSwitch, onSwitch).takeIf { switchOffered },
                QuietAnswer(s.storagePopupSizeNever, onNever),
            ),
        )
        if (switchOffered) PopupHint(s.storagePopupSizeSwitchHint)
    }
    FocusWhenUp(first, key = "storage-size")
}

/** The sheet where the platform has one, else a window; the content gets the requester for its first button. */
@Composable
private fun StoragePopupHost(onDismiss: () -> Unit, content: @Composable (FocusRequester) -> Unit) {
    val first = remember { FocusRequester() }
    val sheet = LocalSheetHost.current?.takeIf { isTouch() }
    if (sheet != null) {
        // The popups end in their own quiet answers ("Not now"), so the sheet adds no Close.
        CompositionLocalProvider(LocalSheetOwnsClose provides true) {
            sheet.Sheet(onDismiss, false) {
                CompositionLocalProvider(LocalOnFloating provides true) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = SHEET_PAD, end = SHEET_PAD, top = SHEET_TOP, bottom = SHEET_PAD)) {
                        content(first)
                    }
                }
            }
        }
        return
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val width = min(maxWidth - 32.dp, if (isTouch()) 520.dp else if (deviceForm() == DeviceForm.Desktop) 420.dp else 640.dp)
            FloatingPanel(Modifier.width(width).heightIn(max = maxHeight - if (maxHeight < 480.dp) 16.dp else 48.dp), asSheet = false, onClose = onDismiss) { content(first) }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FloatingPanel(modifier: Modifier, asSheet: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val pad = if (deviceForm() == DeviceForm.Tv) 32.dp else 24.dp
    CompositionLocalProvider(LocalOnFloating provides true) {
        if (asSheet) {
            // The phone's sheet as the host draws it, for a picture: the same fill, edge and padding.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Column(
                    modifier.fillMaxWidth()
                        .clip(Floating.SheetShape)
                        .background(FloatingTone.sheet)
                        .border(floatingBorder(), Floating.SheetShape)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { androidx.compose.material3.BottomSheetDefaults.DragHandle() }
                    Column(Modifier.padding(start = SHEET_PAD, end = SHEET_PAD, top = SHEET_TOP, bottom = SHEET_PAD)) { content() }
                }
            }
        } else {
            Box(modifier.floatingSurface()) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(pad)) { content() }
                // A computer has no swipe or Back: a small X is the plain dismiss beside Esc and a click outside.
                if (deviceForm() == DeviceForm.Desktop) {
                    val s = LocalStrings.current
                    IconTip(s.commonClose, Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        PressIconButton(onClick = onClose) {
                            Icon(TmIcons.Close, contentDescription = s.commonClose, tint = Tone.muted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

private val SHEET_PAD = 24.dp
private val SHEET_TOP = 4.dp

@Composable
private fun PopupText(title: String, body: String, note: String?) {
    val tv = !isTouch()
    Text(
        title,
        style = if (tv) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
        color = Tone.text,
        // Room for the desktop's X in the corner.
        modifier = Modifier.padding(end = if (deviceForm() == DeviceForm.Desktop) 28.dp else 0.dp).semantics { heading() },
    )
    Text(
        body,
        style = if (tv) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        color = Tone.muted,
        modifier = Modifier.padding(top = 8.dp),
    )
    if (note != null) {
        Text(
            note,
            style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = Tone.muted,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** Steps of 8 and 16 dp: 16 under the text, 12 between the primary and the quiet row. Stacked and full width on every device (a thumb, a remote or a pointer reaches each); the quiet answers share one row ([QuietAnswerRow]). */
@Composable
private fun PopupButtons(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/** The one muted line under a row of answers. */
@Composable
private fun PopupHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Tone.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
}

/** A button of the popups: large under a remote, with the one line of what it does under it where there is one. */
@Composable
private fun PopupButton(label: String, kind: ButtonKind, onClick: () -> Unit, modifier: Modifier = Modifier, hint: String? = null) {
    val tv = !isTouch()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        ReviewButton(
            label,
            null,
            onClick,
            kind,
            modifier = modifier.fillMaxWidth().heightIn(min = if (tv) 56.dp else 48.dp),
            large = tv,
        )
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = Tone.muted,
                modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp),
            )
        }
    }
}
