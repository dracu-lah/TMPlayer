package com.tmplayer.ui.theme

import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityDarkerSystemColorsEnabled
import platform.UIKit.UIAccessibilityIsReduceTransparencyEnabled
import platform.UIKit.UIAccessibilityReduceTransparencyStatusDidChangeNotification

/** Not yet on iOS: the frosted surfaces there are their plain fill until the port is checked on a device. */
internal val blurSupported: Boolean get() = false

/** Whether iOS's Reduce Transparency is on, now and on every change, for [Frost.deviceOff]. */
@Suppress("UNUSED_PARAMETER")
fun systemBlurOff(context: Context): Flow<Boolean> = callbackFlow {
    trySend(UIAccessibilityIsReduceTransparencyEnabled())
    val observer = NSNotificationCenter.defaultCenter.addObserverForName(
        name = UIAccessibilityReduceTransparencyStatusDidChangeNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _ -> trySend(UIAccessibilityIsReduceTransparencyEnabled()) }
    awaitClose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
}.distinctUntilChanged()

/** Whether iOS's Increase Contrast setting is on, for [Frost.highContrast]. */
@Suppress("UNUSED_PARAMETER")
fun systemHighContrast(context: Context): Flow<Boolean> = flowOf(UIAccessibilityDarkerSystemColorsEnabled())
