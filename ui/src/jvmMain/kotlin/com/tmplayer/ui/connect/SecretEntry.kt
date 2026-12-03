package com.tmplayer.ui.connect

import androidx.compose.runtime.Composable

/**
 * Around a screen where a secret is typed (HX112's API hash). The desktop and iOS (compiled from
 * here) have no window flag against screenshots or keyboard learning to set from Compose: the hash
 * is masked until Show, and the field is a password one, which the system keyboards do not learn.
 */
@Composable
fun SecretEntry(content: @Composable () -> Unit) {
    content()
}
