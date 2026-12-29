package com.tmplayer.data

import android.content.Context
import androidx.compose.runtime.Composable

/**
 * Nothing about Google Play shows on iPhone and iPad: the same names as Android's PlayListing, which
 * the shared screens call, with nothing ever offered.
 */
object PlayListing {
    const val URL = ""

    @Suppress("UNUSED_PARAMETER")
    fun open(context: Context): Boolean = false
}

@Composable
fun rememberPlayOffered(): Boolean = false

object PlayNotice {
    var due: Boolean = false
}

@Suppress("UNUSED_PARAMETER")
suspend fun followPlayNotice(context: Context, settings: SettingsStore) = Unit
