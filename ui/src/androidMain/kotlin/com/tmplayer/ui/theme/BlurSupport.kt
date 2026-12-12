package com.tmplayer.ui.theme

import android.os.Build

/** RenderEffect, which the blur behind a frosted surface is, came with Android 12. */
internal val blurSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
