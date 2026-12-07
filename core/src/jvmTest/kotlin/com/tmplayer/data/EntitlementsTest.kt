package com.tmplayer.data

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Supporter state on disk (T10b): one tiny device-local file, read back as written, garbage
 * read as nothing, and trusted for 7 days while Google Play cannot be asked.
 */
class EntitlementsTest {

    private val day = 24L * 60 * 60 * 1000
    private val dir: File = Files.createTempDirectory("supporter").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
        Entitlements.reset()
    }

    @Test
    fun `the default is not a supporter, in every build`() {
        Entitlements.reset()
        assertEquals(SupporterStatus.None, Entitlements.status.value)
        assertFalse(Entitlements.supporter)
        Entitlements.update(SupporterStatus.Pending)
        assertFalse(Entitlements.supporter, "a payment that waits is not granted")
        Entitlements.update(SupporterStatus.Supporter)
        assertTrue(Entitlements.supporter)
    }

    @Test
    fun `a record reads back as written`() {
        for (record in listOf(
            SupporterRecord(owned = true, confirmedAtMs = 1_800_000_000_000L),
            SupporterRecord(owned = false, pending = true, confirmedAtMs = 5),
            SupporterRecord(owned = false, pending = false, confirmedAtMs = 0),
            SupporterRecord(gave = true, pending = true, confirmedAtMs = 9, sinceMs = 3),
            SupporterRecord(owned = true, gave = true, confirmedAtMs = 9, sinceMs = 1_800_000_000_000L),
        )) {
            assertEquals(record, SupporterRecord.decode(record.encode()))
        }
    }

    @Test
    fun `garbage, another version and a half written file read as nothing`() {
        for (text in listOf(
            null, "", " ", "v=1", "v=2\nowned=1\nconfirmed=5", "v=1\nowned=yes\nconfirmed=5", "v=1\nowned=1\nconfirmed=-5",
            "v=1\nowned=1\nconfirmed=99999999999999999999", "v=1\nowned=1\n", "owned=1\nconfirmed=5", "=\n=\n=", "{\"owned\":true}",
            "v=1\nowned=1\nconfirmed=5" + "x".repeat(SupporterRecord.MAX_CHARS), "\u0000\uD800", "v=1\r\nowned=1\r\nconfirmed=\r\n",
        )) {
            assertNull(SupporterRecord.decode(text), "read a record from \"$text\"")
        }
        // Windows line ends, extra keys from a newer app and spaces are fine.
        assertEquals(SupporterRecord(owned = true, confirmedAtMs = 7), SupporterRecord.decode("v=1\r\nowned = 1\r\nconfirmed=7\r\nnext=feature\r\n"))
        // Owned and pending at once is owned.
        assertEquals(SupporterRecord(owned = true, pending = false, confirmedAtMs = 7), SupporterRecord.decode("v=1\nowned=1\npending=1\nconfirmed=7"))
        // A record from before the sponsor steps has no gift and no date; a broken one reads as none of either.
        assertEquals(SupporterRecord(owned = true, confirmedAtMs = 7), SupporterRecord.decode("v=1\nowned=1\nconfirmed=7\ngave=maybe\nsince=-4"))
        assertEquals(SupporterRecord(confirmedAtMs = 7, gave = true), SupporterRecord.decode("v=1\nowned=0\nconfirmed=7\ngave=1\nsince=x"))
    }

    @Test
    fun `the cache stands in for 7 days, then waits for the store`() {
        val confirmed = 1_800_000_000_000L
        val owned = SupporterRecord(owned = true, confirmedAtMs = confirmed)
        assertEquals(SupporterStatus.Supporter, SupporterCache.status(owned, confirmed))
        assertEquals(SupporterStatus.Supporter, SupporterCache.status(owned, confirmed + 7 * day))
        assertEquals(SupporterStatus.None, SupporterCache.status(owned, confirmed + 7 * day + 1))
        // A clock put back a few hours still trusts it; one set years back does not.
        assertEquals(SupporterStatus.Supporter, SupporterCache.status(owned, confirmed - 3 * 60 * 60 * 1000))
        assertEquals(SupporterStatus.None, SupporterCache.status(owned, confirmed - 400 * day))
        assertEquals(SupporterStatus.Pending, SupporterCache.status(SupporterRecord(pending = true, confirmedAtMs = confirmed), confirmed + day))
        assertEquals(SupporterStatus.None, SupporterCache.status(SupporterRecord(confirmedAtMs = confirmed), confirmed))
        assertEquals(SupporterStatus.None, SupporterCache.status(null, confirmed))
        // A sponsor step is an honour record the store cannot confirm once consumed: no time limit.
        val gave = SupporterRecord(gave = true, confirmedAtMs = confirmed)
        assertEquals(SupporterStatus.Supporter, SupporterCache.status(gave, confirmed + 400 * day))
        assertEquals(SupporterStatus.Supporter, SupporterCache.status(gave, confirmed - 400 * day))
    }

    @Test
    fun `the file is read back, and a missing, huge or garbage file reads as none`() {
        val file = File(dir, "supporter")
        val store = SupporterRecordFile(file)
        assertNull(store.read())
        val record = SupporterRecord(owned = true, confirmedAtMs = 42)
        store.write(record)
        assertEquals(record, store.read())
        assertFalse(File(dir, "supporter.tmp").exists(), "no temporary file left behind")
        file.writeText("garbage")
        assertNull(store.read())
        file.writeText("v=1\nowned=1\nconfirmed=1\n" + "#".repeat(10_000))
        assertNull(store.read())
        // A folder where the file should be: nothing read, the write fails quietly.
        file.delete()
        file.mkdirs()
        assertNull(store.read())
        store.write(record)
    }
}
