package com.tmplayer.player

import android.content.Context

/** The buffer this picks is Android's AudioTrack's; on iOS the engine has its own. */
@Suppress("UNUSED_PARAMETER")
internal fun bluetoothSound(context: Context): Boolean = false
