package com.tmplayer.ui.theme

import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.view.WindowManager
import com.tmplayer.data.ReduceBlur
import java.util.function.Consumer
import kotlinx.coroutines.flow.flowOf
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** RenderEffect, which the blur behind a frosted surface is, came with Android 12. */
internal val blurSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The developer option "Allow window-level blurs", off. Readable by apps, though hidden in the SDK. */
private const val DISABLE_WINDOW_BLURS = "disable_window_blurs"

/**
 * Whether the system has blur switched off (Android 12 and later), for [Frost.deviceOff]: emits now
 * and on every change. A device that only says it cannot blur between windows is not "off"
 * ([ReduceBlur.androidDeviceOff]).
 */
fun systemBlurOff(context: Context): Flow<Boolean> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return flowOf(false)
    return callbackFlow {
        val app = context.applicationContext
        val windows = app.getSystemService(WindowManager::class.java)
        val power = app.getSystemService(PowerManager::class.java)
        fun read(): Boolean = runCatching {
            ReduceBlur.androidDeviceOff(
                crossWindow = windows?.isCrossWindowBlurEnabled ?: true,
                switchedOff = runCatching { Settings.Global.getInt(app.contentResolver, DISABLE_WINDOW_BLURS, 0) == 1 }.getOrDefault(false),
                powerSave = power?.isPowerSaveMode == true,
            )
        }.getOrDefault(false)
        val listener = Consumer<Boolean> { trySend(read()) }
        val saver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(read())
            }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(read())
            }
        }
        runCatching { windows?.addCrossWindowBlurEnabledListener(app.mainExecutor, listener) }
        // A device without window blur never calls the listener, so battery saver and the switch are watched too.
        runCatching {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) app.registerReceiver(saver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(saver, filter)
        }
        runCatching { app.contentResolver.registerContentObserver(Settings.Global.getUriFor(DISABLE_WINDOW_BLURS), false, observer) }
        trySend(read())
        awaitClose {
            runCatching { windows?.removeCrossWindowBlurEnabledListener(listener) }
            runCatching { app.unregisterReceiver(saver) }
            app.contentResolver.unregisterContentObserver(observer)
        }
    }.distinctUntilChanged()
}

/** Accessibility's High contrast text switch: readable by apps, though not named in the SDK. */
private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"

/**
 * Whether the system asks for high contrast: High contrast text, or (Android 14 and later) the
 * Contrast setting at High. Emits now and on every change, for [Frost.highContrast].
 */
fun systemHighContrast(context: Context): Flow<Boolean> = callbackFlow {
    val app = context.applicationContext
    val modes = app.getSystemService(UiModeManager::class.java)
    fun read(): Boolean {
        val text = runCatching { Settings.Secure.getInt(app.contentResolver, HIGH_TEXT_CONTRAST, 0) == 1 }.getOrDefault(false)
        val level = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            (modes?.contrast ?: 0f) >= 1f
        return text || level
    }
    trySend(read())
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            trySend(read())
        }
    }
    runCatching { app.contentResolver.registerContentObserver(Settings.Secure.getUriFor(HIGH_TEXT_CONTRAST), false, observer) }
    val listener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && modes != null) {
        UiModeManager.ContrastChangeListener { trySend(read()) }.also { modes.addContrastChangeListener(app.mainExecutor, it) }
    } else {
        null
    }
    awaitClose {
        app.contentResolver.unregisterContentObserver(observer)
        if (listener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) modes?.removeContrastChangeListener(listener)
    }
}.distinctUntilChanged()
