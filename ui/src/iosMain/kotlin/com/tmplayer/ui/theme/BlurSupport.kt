package com.tmplayer.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import platform.UIKit.UIAccessibilityDarkerSystemColorsEnabled

/** Not yet on iOS: the frosted surfaces there are their plain fill until the port is checked on a device. */
internal val blurSupported: Boolean get() = false

/** Whether iOS's Increase Contrast setting is on, for [Frost.highContrast]. */
@Suppress("UNUSED_PARAMETER")
fun systemHighContrast(context: Context): Flow<Boolean> = flowOf(UIAccessibilityDarkerSystemColorsEnabled())
