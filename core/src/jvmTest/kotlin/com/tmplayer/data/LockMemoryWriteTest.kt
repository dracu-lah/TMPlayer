package com.tmplayer.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The byte beside the settings on a first start, and on a disk that will not take it. */
class LockMemoryWriteTest {
    private val pin = stringPreferencesKey("app_pin")
    private val dir = Files.createTempDirectory("tm-locks").toFile()
    private val pinned = mutablePreferencesOf(pin to "hash")

    private fun locks(file: File) = LockMemory(file, pin, booleanPreferencesKey("app_lock_on_open"), booleanPreferencesKey("kids_lock"))

    @Test
    fun `the settings folder is made before the first write`() {
        val file = File(dir, "datastore/settings.locks")
        locks(file).keep(pinned)
        assertTrue(locks(file).hadPin())
    }

    @Test
    fun `a write that keeps failing is logged once, without the stack`() {
        val blocked = File(dir, "datastore").apply { writeText("a file where the folder should be") }
        val logged = mutableListOf<Throwable?>()
        val before = Logger.sink
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) = Unit
            override fun w(tag: String, message: String, error: Throwable?) {
                if (tag == "LockMemory") logged += error
            }
        }
        try {
            val locks = locks(File(blocked, "settings.locks"))
            repeat(5) { locks.keep(pinned) }
        } finally {
            Logger.sink = before
        }
        assertEquals(1, logged.size)
        assertNull(logged.single())
    }
}
