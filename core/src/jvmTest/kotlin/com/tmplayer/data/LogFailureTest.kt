package com.tmplayer.data

import com.tmplayer.platform.LogSink
import com.tmplayer.platform.Logger
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class LogFailureTest {

    @Test
    fun `a failure is logged by its kind alone and a success is not`() {
        val lines = mutableListOf<String>()
        val before = Logger.sink
        Logger.sink = object : LogSink {
            override fun i(tag: String, message: String) = Unit
            override fun w(tag: String, message: String, error: Throwable?) {
                lines += "$tag $message ${error?.message.orEmpty()}".trim()
            }
        }
        try {
            val _ = runCatching { Unit }.logFailure("Tag", "settings.save")
            val failed = runCatching<Unit> { throw IOException("/sdcard/Some Title.mkv") }.logFailure("Tag", "settings.save")
            assertEquals(true, failed.isFailure)
            assertEquals(listOf("Tag settings.save failed: IOException"), lines)
        } finally {
            Logger.sink = before
        }
    }
}
