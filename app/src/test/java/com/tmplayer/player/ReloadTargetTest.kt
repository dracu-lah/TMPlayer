package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.FakeTelegram
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** Reload after a process death: the intent's file id is the last run's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ReloadTargetTest {
    private val dir: File = Files.createTempDirectory("tm-reload").toFile()
    private val telegram = FakeTelegram()

    @After
    fun tearDown() = telegram.uninstall()

    /** Two pieces of one size: this video is 12 now, and the id it was opened with, 11, is the other. */
    private fun swapped() {
        telegram.files[12] = FakeTelegram.Held(2_000_000, dir.resolve("own").apply { writeBytes(ByteArray(1_000)) })
        telegram.files[11] = FakeTelegram.Held(2_000_000, dir.resolve("other").apply { writeBytes(ByteArray(2_000)) })
        telegram.install()
    }

    private suspend fun target() = reloadTarget(7, 1, 11, 2_000_000) { Reload.Plan.StartOver }

    @Test
    fun `reload takes the file the message names, not the same sized one the old id names`() = runBlocking {
        swapped()
        telegram.messages[1L] = 12 to 2_000_000L
        assertEquals(Reload.Plan.StartOver to 12, target())
    }

    @Test
    fun `reload with no answer deletes nothing and retries`() = runBlocking {
        swapped()
        assertEquals(Reload.Plan.PlainRetry, target().first)
    }

    @Test
    fun `a profile switched during the wait deletes nothing`() = runBlocking {
        swapped()
        telegram.messages[1L] = 12 to 2_000_000L
        val turn = Class.forName("com.tmplayer.data.ProfileTurn")
        val set = turn.getMethod("setNow", AccountStamp::class.java)
        val before = Accounts.stamp
        telegram.onAsk = { set.invoke(turn.getField("INSTANCE").get(null), AccountStamp(before.generation + 1, "other")) }
        try {
            assertEquals(Reload.Plan.PlainRetry, target().first)
        } finally {
            set.invoke(turn.getField("INSTANCE").get(null), before)
        }
    }

    @Test
    fun `the player deletes only the reload target`() {
        val here = File("src/main/java/com/tmplayer/player/PlayerActivity.kt")
        val body = (if (here.exists()) here else File("app/${here.path}")).readText()
            .substringAfter("private fun reloadFromScratch() {").substringBefore("\n    }\n")
        assertTrue("reloadTarget(" in body)
        assertTrue("Td.deleteFile(target, " in body)
        assertFalse("Td.deleteFile(fileId" in body)
    }
}
