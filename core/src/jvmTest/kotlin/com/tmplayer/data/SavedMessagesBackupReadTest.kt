package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Restore's look into Saved Messages: which file is taken, what is passed over, and what a profile
 * switch during the load leaves (nothing). What a taken file may change is [Backups]' own rules.
 */
class SavedMessagesBackupReadTest {

    private fun backup(createdAt: Long, version: Int = Backups.VERSION) =
        """{"format":"${Backups.FORMAT}","version":$version,"createdAt":$createdAt}"""

    private val fetched = mutableListOf<Long>()

    private fun candidate(
        id: Long,
        date: Int = id.toInt(),
        text: String = backup(id),
        name: String = "tmplayer-backup-2026-12-0$id.json",
        size: Long = 1_000,
        own: Boolean = true,
        forwarded: Boolean = false,
        sending: Boolean = false,
    ) = BackupCandidate(date, id, name, size, own, forwarded, sending) {
        fetched += id
        BackupFound.Text(text)
    }

    private fun pick(vararg found: BackupCandidate, stillOwner: () -> Boolean = { true }) =
        runBlocking { SavedMessagesBackup.pick(found.toList(), stillOwner) }

    @Test
    fun `the newest of three by date is taken`() {
        val got = pick(candidate(1, date = 10), candidate(2, date = 30), candidate(3, date = 20))
        assertEquals(BackupFound.Text(backup(2)), got)
        assertEquals(listOf(2L), fetched)
    }

    @Test
    fun `forwarded, foreign, unfinished, too large and wrongly named files are never fetched`() {
        val got = pick(
            candidate(1),
            candidate(2, forwarded = true),
            candidate(3, own = false),
            candidate(4, sending = true),
            candidate(5, size = SavedMessagesBackup.MAX_READ_BYTES + 1),
            candidate(6, name = "holiday.json"),
        )
        assertEquals(BackupFound.Text(backup(1)), got)
        assertEquals(listOf(1L), fetched)
    }

    @Test
    fun `garbage falls to the next older one, a newer version's file does not`() {
        assertEquals(BackupFound.Text(backup(1)), pick(candidate(1), candidate(2, text = "rubbish{")))
        val tooNew = backup(3, version = Backups.VERSION + 1)
        assertEquals(BackupFound.Text(tooNew), pick(candidate(1), candidate(3, text = tooNew)))
        assertEquals(BackupFound.None, pick(candidate(2, text = "{}")))
    }

    @Test
    fun `a fetch that failed is said, not answered with an older file`() {
        val broken = BackupCandidate(9, 9, "tmplayer-backup-2026-12-09.json", 1, true, false, false) { BackupFound.Failed("no") }
        assertEquals(BackupFound.Failed("no"), pick(candidate(1), broken))
    }

    @Test
    fun `a profile switch during the load gives nothing`() {
        var open = true
        val slow = BackupCandidate(9, 9, "tmplayer-backup-2026-12-09.json", 1, true, false, false) {
            open = false
            BackupFound.Text(backup(9))
        }
        assertEquals(BackupFound.None, pick(slow) { open })
    }

    @Test
    fun `the newer by the date inside the file wins between the folder and the message`() {
        assertEquals(backup(20), Backups.newer(backup(20), backup(10)))
        assertEquals(backup(20), Backups.newer(backup(10), backup(20)))
        assertEquals(backup(10), Backups.newer("rubbish", backup(10)))
        assertEquals(backup(10), Backups.newer(backup(10), "rubbish"))
        assertEquals("rubbish", Backups.newer("rubbish", null))
        assertEquals(null, Backups.newer(null, null))
    }
}
