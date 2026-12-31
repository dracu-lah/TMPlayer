package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.LocalSheetHost
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.tipFadeIn
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingBorder
import kotlinx.coroutines.launch

/** The test tag of the info button that opens the meanings of the labels. */
const val COPY_TAGS_INFO_TAG = "copy-tags-info"

/** The test tag of the meanings once open: the panel, the sheet or the tooltip. */
const val COPY_TAGS_PANEL_TAG = "copy-tags-panel"

/**
 * "What the labels mean" as an info icon beside a versions list's Close: [notes] are the lines of
 * [copyTagNotes] for the copies on screen, and with none there is no icon. A television opens the
 * app's dialog and gets the remote back on the icon; a phone or tablet opens the platform's sheet
 * (a dialog where there is none); a computer shows the lines in a tooltip on hover or keyboard
 * focus, a click keeps it open and Escape closes only it.
 */
@Composable
fun CopyTagsInfo(notes: List<String>, modifier: Modifier = Modifier) {
    if (notes.isEmpty()) return
    val s = LocalStrings.current
    val form = deviceForm()
    var open by remember { mutableStateOf(false) }
    if (form == DeviceForm.Desktop) {
        DesktopTagsInfo(notes, open, onOpen = { open = it }, modifier = modifier)
        return
    }
    val self = remember { FocusRequester() }
    // A dialog window hands focus back by itself on some platforms only.
    if (form == DeviceForm.Tv) MoreFocusReturn(open, self)
    SecondaryRoundIconButton(
        label = s.detailCopyTagsHeading,
        icon = TmIcons.Info,
        onClick = { open = true },
        modifier = modifier.focusRequester(self).testTag(COPY_TAGS_INFO_TAG),
    )
    if (!open) return
    val close = { open = false }
    val sheet = LocalSheetHost.current?.takeIf { form != DeviceForm.Tv }
    if (sheet != null) {
        sheet.Sheet(onDismiss = close, fullScreen = false) {
            Column(Modifier.fillMaxWidth().testTag(COPY_TAGS_PANEL_TAG).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 16.dp)) {
                Text(
                    s.detailCopyTagsHeading,
                    style = MaterialTheme.typography.titleMedium,
                    color = Tone.text,
                    modifier = Modifier.padding(bottom = 12.dp).semantics { heading() },
                )
                TagLines(notes, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
            }
        }
        return
    }
    val button = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 120.dp.toPx() }
    if (form == DeviceForm.Tv) LaunchedEffect(Unit) { requestFocusWhenReady(button) }
    TmAlertDialog(
        onDismissRequest = close,
        modifier = Modifier.testTag(COPY_TAGS_PANEL_TAG),
        title = { Text(s.detailCopyTagsHeading) },
        text = { TagLines(notes, Modifier.verticalScroll(scroll)) },
        confirmButton = {
            TextButton(
                onClick = close,
                // Close is the panel's one stop, so Up and Down move the lines above it.
                modifier = Modifier.focusRequester(button).onPreviewKeyEvent { event ->
                    val by = when (event.key) {
                        Key.DirectionDown -> step
                        Key.DirectionUp -> -step
                        else -> return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(by, Motion.standard()) }
                    true
                },
            ) { Text(s.commonClose) }
        },
    )
}

@Composable
private fun TagLines(notes: List<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        notes.forEach { line -> Text(line, style = MaterialTheme.typography.bodyMedium, color = Tone.muted) }
    }
}

@Composable
private fun DesktopTagsInfo(notes: List<String>, pinned: Boolean, onOpen: (Boolean) -> Unit, modifier: Modifier) {
    val s = LocalStrings.current
    val button = remember { MutableInteractionSource() }
    val overPanel = remember { MutableInteractionSource() }
    val hovered by button.collectIsHoveredAsState()
    val panelHovered by overPanel.collectIsHoveredAsState()
    val input = LocalInputModeManager.current
    var keyed by remember { mutableStateOf(false) }
    // Escape puts a tooltip away until the pointer or the focus comes back.
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) { if (hovered) dismissed = false }
    val shown = pinned || (!dismissed && (hovered || panelHovered || keyed))
    Box(
        modifier
            .hoverable(button)
            .onFocusChanged {
                keyed = it.hasFocus && input.inputMode == InputMode.Keyboard
                if (keyed) dismissed = false
            }
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Escape || !shown) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    dismissed = true
                    onOpen(false)
                }
                true
            },
    ) {
        SecondaryRoundIconButton(
            label = s.detailCopyTagsHeading,
            icon = TmIcons.Info,
            onClick = {
                dismissed = pinned
                onOpen(!pinned)
            },
            modifier = Modifier.testTag(COPY_TAGS_INFO_TAG),
        )
        if (shown) {
            val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
            Popup(
                popupPositionProvider = remember(gap) { UnderOrOver(gap) },
                onDismissRequest = { onOpen(false) },
                properties = PopupProperties(focusable = pinned),
            ) {
                val shape = Floating.DialogShape
                // Pinned, the panel holds the keys, so Escape closes it and nothing under it.
                val keys = remember { FocusRequester() }
                if (pinned) LaunchedEffect(Unit) { requestFocusWhenReady(keys) }
                Box(
                    Modifier
                        .tipFadeIn()
                        .widthIn(max = 360.dp)
                        .heightIn(max = 480.dp)
                        .clip(shape)
                        .background(FloatingTone.dialog)
                        .border(floatingBorder(), shape)
                        .hoverable(overPanel)
                        .focusRequester(keys)
                        .onPreviewKeyEvent { event ->
                            if (event.key != Key.Escape) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown) {
                                dismissed = true
                                onOpen(false)
                            }
                            true
                        }
                        .focusable()
                        .testTag(COPY_TAGS_PANEL_TAG),
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text(
                            s.detailCopyTagsHeading,
                            style = MaterialTheme.typography.titleSmall,
                            color = Tone.text,
                            modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
                        )
                        TagLines(notes)
                    }
                }
            }
        }
    }
}

/** Under the icon, ending where it ends (over it where there is no room below), inside the window. */
private class UnderOrOver(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Rtl) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height) below else anchorBounds.top - gap - popupContentSize.height
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}
