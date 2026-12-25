package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** One name cut by Telegram is two releases of one video, unless something says parts or episodes. */
class CutNameCopiesTest {

    private var nextId = 1L

    private val stem = "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.2024.720p"

    private fun file(size: Long, name: String = "$stem.mkv", id: Long = nextId++) = MediaItem(
        chatId = 7,
        messageId = id,
        fileId = id.toInt() + 500,
        title = name,
        sizeBytes = size,
        durationSec = 0,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = id.toInt(),
        fileName = name,
        senderId = 3,
    )

    /** [files] as one card, each one listed among the others' versions. */
    private fun assertCopies(files: List<MediaItem>) {
        val card = SameVideo.group(files).single()
        assertEquals(files.map { it.id }.toSet(), card.map { it.id }.toSet())
        assertEquals(files.size - 1, VideoCopies.versionsAmong(files[0], files).count { it.id != files[0].id })
        assertEquals(files.size, files.map { it.progressKey }.toSet().size)
    }

    private fun assertApart(files: List<MediaItem>) {
        assertEquals(files.size, SameVideo.group(files).size)
        assertEquals(emptyList<MediaItem>(), VideoCopies.versionsAmong(files[0], files))
    }

    @Test
    fun `one cut name with a year and ordinary sizes is one video`() {
        assertEquals(true, MediaText.looksCut("$stem.mkv"))
        assertCopies(listOf(file(1_700 * MB), file(1_200 * MB)))
        assertCopies(listOf(file(3_600_000_000L), file(1_950_000_000L)))
    }

    @Test
    fun `a name too long for Telegram to have cut is one video`() {
        val long = "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.Above.The.Bay.2024.720p.mkv"
        assertCopies(listOf(file(1_700 * MB, long), file(1_200 * MB, long)))
    }

    @Test
    fun `archives, seasons and names with no year stay apart`() {
        for (name in listOf("$stem.rar", "$stem.zip", "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.2024.S01.mkv", "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.Above.1080p.mkv")) {
            assertEquals(true, MediaText.looksCut(name))
            assertApart(listOf(file(1_300 * MB, name), file(1_100 * MB, name)))
        }
    }

    @Test
    fun `a full part and a smaller one after it stay apart`() {
        assertApart(listOf(file(2_000 * MB), file(700 * MB)))
    }

    @Test
    fun `one episode posted twice is one video`() {
        val episode = "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.S01E05.1080p.mkv"
        assertEquals(true, MediaText.looksCut(episode))
        assertCopies(listOf(file(1_300 * MB, episode), file(1_100 * MB, episode)))
    }

    @Test
    fun `an episode number the cut may have ended in keeps the two apart`() {
        val episode = "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.Bay.S01E1.mkv"
        assertEquals(true, MediaText.looksCut(episode))
        assertApart(listOf(file(1_300 * MB, episode), file(1_100 * MB, episode)))
    }

    @Test
    fun `long named volumes are never copies`() {
        val long = "Harbour.Notes.The.Keeper.Of.The.Long.Winter.Light.Above.The.Bay.2024.720p"
        for (ending in listOf("rar", "zip", "mkv.001")) {
            val one = file(1_300 * MB, "$long.$ending")
            val two = file(1_100 * MB, "$long.$ending")
            assertEquals(ending, true, SplitPieces.cutTwins(one, two))
            // A number posted twice is one piece of a set, which is the set rule's own.
            if (ending != "mkv.001") assertApart(listOf(one, two))
        }
    }

    private companion object {
        const val MB = 1024L * 1024
    }
}
