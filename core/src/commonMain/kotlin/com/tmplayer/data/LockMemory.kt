package com.tmplayer.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.tmplayer.platform.Logger
import java.io.File

/** No hash has this shape, so nothing verifies against it. */
internal const val UNREAD_PIN = "unread"

/**
 * Which locks the settings file held when it was last read or written, one byte beside it, for a
 * run that cannot read that file: the locks then stand as they were, and a device with no PIN opens
 * as usual. Only what is kept here locks: with nothing kept (or nothing readable) nothing is, so
 * nobody who never set a PIN is asked for one. The PIN itself is never copied here, so no PIN opens
 * anything until the settings are read.
 */
internal class LockMemory(
    private val file: File,
    private val pin: Preferences.Key<String>,
    private val onOpen: Preferences.Key<Boolean>,
    private val kids: Preferences.Key<Boolean>,
) {
    private var written: Int? = null

    /** A failure is logged once: an unwritable folder would fill the log, asked on every read. */
    private var warned = false

    /** The settings as far as the locks go, while the file that holds them cannot be read. */
    @Synchronized
    fun standIn(): Preferences {
        val held = read() ?: 0
        if (held and PIN == 0) return emptyPreferences()
        return mutablePreferencesOf().also {
            it[pin] = UNREAD_PIN
            it[onOpen] = held and ON_OPEN != 0
            it[kids] = held and KIDS != 0
        }.toPreferences()
    }

    /** Whether the settings last read or written held a PIN; false with nothing kept. */
    @Synchronized
    fun hadPin(): Boolean = (read() ?: 0) and PIN != 0

    /** Drops what was kept, so nothing is locked until the settings are read again. */
    @Synchronized
    fun forget() {
        written = null
        val _ = file.delete()
    }

    /** Keeps the locks of [settings], as the file now has them. */
    @Synchronized
    fun keep(settings: Preferences) = write(bits(settings))

    /** Keeps the locks of both sides of a write not yet on disk, so a crash in it leaves none out. */
    @Synchronized
    fun keepBoth(before: Preferences, after: Preferences) = write(bits(before) or bits(after))

    private fun bits(settings: Preferences): Int =
        if (settings[pin] == null) {
            0
        } else {
            PIN or (if (settings[onOpen] == true) ON_OPEN else 0) or (if (settings[kids] == true) KIDS else 0)
        }

    private fun read(): Int? = runCatching {
        file.readBytes().singleOrNull()?.toInt()?.takeIf { it in 0..(PIN or ON_OPEN or KIDS) }
    }.getOrNull()

    private fun write(held: Int) {
        if (held == written) return
        written = runCatching {
            if (read() != held) {
                // Missing on the very first start: the settings file has not been written yet.
                file.parentFile?.mkdirs()
                file.writeBytes(byteArrayOf(held.toByte()))
            }
            held
        }.onFailure {
            // A byte left saying a PIN that is gone would ask for it; one saying too little stays
            // better than none.
            if (held == 0) { val _ = file.delete() }
            if (!warned) Logger.w(TAG, "the locks could not be remembered: ${it.javaClass.simpleName}")
            warned = true
        }.getOrNull()
    }

    private companion object {
        const val PIN = 1
        const val ON_OPEN = 2
        const val KIDS = 4
        const val TAG = "LockMemory"
    }
}
