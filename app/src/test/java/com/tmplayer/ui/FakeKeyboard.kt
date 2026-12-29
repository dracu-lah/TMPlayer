package com.tmplayer.ui

import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput

/**
 * What a keyboard app sees of Compose: a text input session starting ([opened], [up]) and ending.
 * The keyboard Compose raises by itself on focus never passes through
 * `LocalSoftwareKeyboardController`, so counting that controller's calls misses it. Wrap the content
 * in [Watch]; a dialog window inside it is heard too.
 */
@OptIn(ExperimentalComposeUiApi::class)
class FakeKeyboard {
    var opened = 0
        private set
    var up = false
        private set

    @Composable
    fun Watch(content: @Composable () -> Unit) {
        InterceptPlatformTextInput(
            interceptor = { request, next ->
                opened++
                up = true
                try {
                    next.startInputMethod(request)
                } finally {
                    up = false
                }
            },
            content = content,
        )
    }
}

/**
 * Whether any view in the newest dialog (or [root]) is a text editor to the system: what keeps a
 * keyboard app, and the banner of a phone used as the remote, attached.
 */
fun editorActive(root: View? = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView): Boolean {
    if (root == null) return false
    if (root.onCheckIsTextEditor()) return true
    return root is ViewGroup && (0 until root.childCount).any { editorActive(root.getChildAt(it)) }
}
