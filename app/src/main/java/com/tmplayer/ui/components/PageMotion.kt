package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Retained root hook: no page opens from the last tap position ([SlideUpPage] decides how one
 * opens), so this costs nothing at runtime.
 */
internal fun Modifier.noteTouchOrigin(): Modifier = this

/**
 * Hosts a full-screen detail or show page inside its own [androidx.compose.ui.window.Dialog]
 * window: on a touch screen it rises from the bottom from the first frame via [SlideUpPage], supports drag-down to
 * close at the top of the page, hides any open IME in the opening frame, and wires Android 14+
 * predictive back; on a television it keeps a stationary fade with drag disabled.
 */
@Stable
internal class PageMotion(
    val sheetState: SlideUpPageState,
    private val touch: Boolean,
    private val onDismissState: State<() -> Unit>,
) {
    private val backProgressState = mutableFloatStateOf(0f)

    /** Closes the window through [SlideUpPageState.requestClose]; idempotent on double taps. */
    val close: () -> Unit = {
        sheetState.requestClose()
    }

    /**
     * Wraps the dialog's [content] in [SlideUpPage], turning off the dialog window's stock
     * animation and dim so [SlideUpPage]'s 0.5f scrim and entrance drive the window cleanly.
     *
     * When [onBack] is non-null (a stacked page lies under this one in the same dialog), Back
     * turns down to that underlying page without sliding the dialog window closed.
     */
    @Composable
    fun Frame(
        onBack: (() -> Unit)? = null,
        atTop: () -> Boolean = { true },
        content: @Composable SlideUpScope.() -> Unit,
    ) {
        val view = LocalView.current
        HideKeyboardOnOpen()
        val closing = sheetState.isClosing
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setWindowAnimations(0)
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0f)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                // A page on its way out takes no key: the card under it has the remote at once.
                val keys = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                if (closing) window.addFlags(keys) else window.clearFlags(keys)
            }
        }

        val currentOnBack = rememberUpdatedState(onBack)
        if (touch) {
            PredictivePageBack(
                progress = backProgressState,
                enabled = !sheetState.isClosing,
                onBack = { (currentOnBack.value ?: close)() },
            )
        }

        SlideUpPage(
            onDismiss = { onDismissState.value.invoke() },
            state = sheetState,
            dragEnabled = touch && onBack == null,
            atTop = atTop,
            backProgress = if (touch && onBack == null) backProgressState.floatValue else 0f,
            content = content,
        )
    }
}

/** Remembers a [PageMotion] whose root dismissal calls [onDismiss], hiding any open IME at once. */
@Composable
internal fun rememberPageMotion(onDismiss: () -> Unit): PageMotion {
    val touch = isTouch()
    HideKeyboardOnOpen()
    val dismissState = rememberUpdatedState(onDismiss)
    val sheetState = rememberSlideUpPageState(onDismiss)
    return remember(sheetState, touch) { PageMotion(sheetState, touch, dismissState) }
}

@Composable
private fun HideKeyboardOnOpen() {
    val keyboard = LocalSoftwareKeyboardController.current
    val hidden = remember { OnceFlag() }
    SideEffect {
        if (!hidden.set) {
            hidden.set = true
            keyboard?.hide()
        }
    }
}

private class OnceFlag(var set: Boolean = false)
