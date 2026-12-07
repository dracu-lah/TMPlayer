package com.tmplayer.data

import android.content.Context

/** Every build but Google Play's: no store tells this app about updates (see [PlayStoreUpdates] in src/playlib). */
@Suppress("UNUSED_PARAMETER")
fun createStoreUpdates(context: Context): StoreUpdates = NoStoreUpdates
