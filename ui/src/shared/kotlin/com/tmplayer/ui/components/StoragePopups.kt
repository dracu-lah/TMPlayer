package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.i18n.LocalStrings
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
 * - [StorageModePopup]: "Save space on this device?", for an install that never chose.
 * - [StorageSizePopup]: "Make room on this device?", when what can be cleaned up passes the limit.
 *
 * Back, a tap outside or Escape is the quiet answer ([onLater], [onNotNow]); nothing is ever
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
 * unknown disk, zero or less, leaves its line out); [switchOffered] is false once Save space is already on.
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
    FloatingPanel(modifier, asSheet) { StorageModeContent(laterOffered, onSaveSpace, onKeepVideo, onLater, first) }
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
    FloatingPanel(modifier, asSheet) { StorageSizeContent(cacheBytes, freeBytes, switchOffered, onCleanUp, onSwitch, onNotNow, onNever, first) }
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
        PopupButton(s.settingsStreamSave, ButtonKind.Primary, onSaveSpace, Modifier.focusRequester(first))
        PopupButton(s.settingsStreamKeep, ButtonKind.Quiet, onKeepVideo)
        if (laterOffered) PopupButton(s.storagePopupMigrationLater, ButtonKind.Quiet, onLater)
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
        // The desktop's buttons sit in one wrapping row with no room under each, so its hint is a line of the text.
        note = listOfNotNull(free, s.storagePopupSizeSwitchHint.takeIf { switchOffered && deviceForm() == DeviceForm.Desktop }).joinToString(" ").ifEmpty { null },
    )
    PopupButtons {
        PopupButton(s.storagePopupSizeClean, ButtonKind.Primary, onCleanUp, Modifier.focusRequester(first))
        if (switchOffered) PopupButton(s.storagePopupSizeSwitch, ButtonKind.Quiet, onSwitch, hint = s.storagePopupSizeSwitchHint.takeIf { deviceForm() != DeviceForm.Desktop })
        PopupButton(s.mainLowStorageNotNow, ButtonKind.Quiet, onNotNow)
        // The clear second step: last, so it is never what a careless OK lands on.
        PopupButton(s.storagePopupSizeNever, ButtonKind.Quiet, onNever)
    }
    FocusWhenUp(first, key = "storage-size")
}

/** The sheet where the platform has one, else a window; the content gets the requester for its first button. */
@Composable
private fun StoragePopupHost(onDismiss: () -> Unit, content: @Composable (FocusRequester) -> Unit) {
    val first = remember { FocusRequester() }
    val sheet = LocalSheetHost.current?.takeIf { isTouch() }
    if (sheet != null) {
        sheet.Sheet(onDismiss, false) {
            CompositionLocalProvider(LocalOnFloating provides true) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = SHEET_PAD, end = SHEET_PAD, top = SHEET_TOP, bottom = SHEET_PAD)) {
                    content(first)
                }
            }
        }
        return
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val width = min(maxWidth - 32.dp, if (isTouch()) 520.dp else 640.dp)
            FloatingPanel(Modifier.width(width).heightIn(max = maxHeight - if (maxHeight < 480.dp) 16.dp else 48.dp), asSheet = false) { content(first) }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FloatingPanel(modifier: Modifier, asSheet: Boolean, content: @Composable () -> Unit) {
    val pad = if (isTouch()) 24.dp else 32.dp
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
            Column(modifier.floatingSurface().verticalScroll(rememberScrollState()).padding(pad)) { content() }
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
        modifier = Modifier.semantics { heading() },
    )
    Text(
        body,
        style = if (tv) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        color = Tone.muted,
        modifier = Modifier.padding(top = 10.dp),
    )
    if (note != null) {
        Text(
            note,
            style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = Tone.muted,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** Stacked and full width on a phone, tablet and television (a thumb or a remote reaches each); a wrapping row at the end on the desktop. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopupButtons(content: @Composable () -> Unit) {
    if (deviceForm() == DeviceForm.Desktop) {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    } else {
        Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(if (isTouch()) 8.dp else 12.dp)) { content() }
    }
}

/** A button of the popups: large under a remote, with the one line of what it does under it where there is one. */
@Composable
private fun PopupButton(label: String, kind: ButtonKind, onClick: () -> Unit, modifier: Modifier = Modifier, hint: String? = null) {
    val tv = !isTouch()
    val stacked = deviceForm() != DeviceForm.Desktop
    Column(if (stacked) Modifier.fillMaxWidth() else Modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        ReviewButton(
            label,
            null,
            onClick,
            kind,
            modifier = (if (stacked) modifier.fillMaxWidth() else modifier).heightIn(min = if (tv) 56.dp else 48.dp),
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
