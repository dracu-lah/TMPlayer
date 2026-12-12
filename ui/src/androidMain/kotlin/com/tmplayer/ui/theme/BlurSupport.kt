package com.tmplayer.ui.theme

import android.app.UiModeManager
import android.content.Context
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
