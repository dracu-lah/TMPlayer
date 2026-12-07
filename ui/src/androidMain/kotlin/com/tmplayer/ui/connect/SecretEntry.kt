package com.tmplayer.ui.connect

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/**
 * Around a screen where a secret is typed (HX112's API hash), on Android: the window is
 * FLAG_SECURE while it is shown, so no screenshot, recording or recents thumbnail holds the hash
 * (cleared on leaving unless something else had set it); autofill services are kept out of the
 * screen; and every keyboard opened from it is told not to learn what is typed
 * (IME_FLAG_NO_PERSONALIZED_LEARNING), on top of the password field type.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SecretEntry(content: @Composable () -> Unit) {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.activity()?.window
        val secureBefore = window != null && (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (!secureBefore) runCatching { window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        // On the window's root, not the Compose view, which sets its own: the screen covers the
        // window, so nothing else in it is offered to autofill while it is up either.
        val root: View = view.rootView
        val autofillBefore = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) root.importantForAutofill else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            root.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        onDispose {
            if (!secureBefore) runCatching { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            if (autofillBefore != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) root.importantForAutofill = autofillBefore
        }
    }
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(
                object : PlatformTextInputMethodRequest by request {
                    override fun createInputConnection(outAttributes: EditorInfo) =
                        request.createInputConnection(outAttributes).also {
                            outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        }
                },
            )
        },
        content = content,
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
