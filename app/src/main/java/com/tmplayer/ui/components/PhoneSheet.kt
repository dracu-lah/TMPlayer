package com.tmplayer.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.floatingBorder

/**
 * The phone's bottom sheet, with the floating hairline and the drag handle drawn inside it.
 *
 * [ModalBottomSheet] applies its `modifier` before the step that slides the sheet up into place,
 * so a border handed to it outlines where the sheet would sit unmoved: a box from the top of the
 * screen, with a line straight across the sheet. Drawn on the content instead, the hairline moves
 * with the sheet. The content takes the whole surface (no window insets of the sheet's own) and
 * pads itself for the navigation bar, so the edge runs down to the bottom of the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneSheet(
    onDismissRequest: () -> Unit,
    /**
     * Fully open from the start. Material's default stops a tall sheet at half the screen, which
     * left the long-press menus showing half their actions with the rest of the screen free.
     * A sheet shorter than the screen still opens at its own height.
     */
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    /** The whole height and no drag handle, for a page-like sheet with its own close. */
    fullScreen: Boolean = false,
    /** Close at the end of the handle's row. Off where the content has a way out of its own. */
    closeButton: Boolean = !LocalSheetOwnsClose.current,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val drag = rememberSheetDrag(sheetState)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = (if (fullScreen) Modifier else Modifier.belowStatusBar()).nestedScroll(drag.around),
        sheetState = sheetState,
        shape = Floating.SheetShape,
        containerColor = FloatingTone.sheet,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .sheetDrag(drag)
                .then(if (fullScreen) Modifier.fillMaxHeight() else Modifier)
                .border(floatingBorder(), Floating.SheetShape)
                .windowInsetsPadding(
                    if (fullScreen) BottomSheetDefaults.windowInsets else WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
                ),
        ) {
            if (!fullScreen) {
                // The handle's row is 48 dp high already, so Close costs the sheet no height.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    BottomSheetDefaults.DragHandle()
                    if (closeButton) {
                        CloseButton(
                            { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() } },
                            Modifier.align(Alignment.CenterEnd).padding(end = 8.dp),
                        )
                    }
                }
            }
            content()
        }
    }
}

/**
 * The sheet's room ends under the status bar. Padding the content for the bar instead, as Material
 * does, made a tall sheet a pixel taller for every pixel it came near the top: its resting place moved
 * with it and threw it back under the finger. Read in the sheet's own window, not the page's.
 */
private fun Modifier.belowStatusBar(): Modifier =
    composed { windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) }

/**
 * Keeps a list's scrolling inside the list. Without it, a drag that carries on past the top of the
 * list pulls the whole sheet down, and on release the sheet springs back up past where it rests and
 * settles: the sheet jumps every time the list reaches its top. The sheet still moves by its handle
 * and by anything above the list.
 */
fun Modifier.keepScrollInSheet(): Modifier = nestedScroll(KeepScrollInSheet)

private object KeepScrollInSheet : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/** [PhoneSheet] as the shared screens' [SheetHost] (a video's copies list opens in it). */
val PhoneSheetHost = SheetHost { onDismiss, fullScreen, content -> PhoneSheetForHost(onDismiss, fullScreen, content) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneSheetForHost(onDismiss: () -> Unit, fullScreen: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = fullScreen)
    PhoneSheet(onDismissRequest = onDismiss, sheetState = state, fullScreen = fullScreen, content = content)
}
