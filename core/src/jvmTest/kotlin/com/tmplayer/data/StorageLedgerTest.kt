package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/**
 * Free up space's numbers against a fake TDLib folder (Q2, "the numbers aren't real", 1.29.2).
 * Each test builds what is on the disk, works out what 1.29.2 showed for it, and checks that the
 * figure now is what the disk holds and what a clear gives back.
 */
class StorageLedgerTest {

    private lateinit var database: File
    private lateinit var files: File
    private val allocatedBefore = StorageLedger.allocated

    @Before
    fun open() {
        val root = Files.createTempDirectory("tm-ledger").toFile()
        database = File(root, "tdlib").apply { mkdirs() }
        files = File(root, "tdlib-files").apply { mkdirs() }
    }

    @After
    fun close() {
        StorageLedger.allocated = allocatedBefore
        database.parentFile.deleteRecursively()
    }

    /** A file of [bytes], sparse: its length only, so a gigabyte costs the test nothing. */
    private fun make(root: File, path: String, bytes: Long): File {
        val file = File(root, path)
        file.parentFile.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(bytes) }
        return file
    }

    @Test
    fun `pictures are what the picture folders hold, not what is left of TDLib's estimate`() {
        // TDLib's own layout: thumbnails and profile photos beside the database, the rest in files.
        make(database, "thumbnails/a.jpg", 3 * MB)
        make(database, "profile_photos/me.jpg", 1 * MB)
        make(database, "temp/half-thumb.jpg", 1 * MB)
        make(files, "photos/p.jpg", 2 * MB)
        make(files, "stickers/s.webp", 1 * MB)
        // A video nobody's record names, and an old download still in TDLib's cache.
        make(files, "videos/stray.mp4", 700 * MB)
        make(files, "videos/old-download.mp4", 1_200 * MB)
        val recentlyPlayed = make(files, "videos/recent.mp4", 400 * MB).length()

        // 1.29.2 on the desktop: TDLib's quick total less the recently played videos. The stray and
        // the old download (counted nowhere else there) came out as pictures.
        val tdTotal = 3 * MB + 1 * MB + 1 * MB + 2 * MB + 1 * MB + 700 * MB + 1_200 * MB + recentlyPlayed
        val shown = tdTotal - recentlyPlayed
        assertEquals(1_908 * MB, shown)

        // What clearing pictures can delete: the picture folders, and nothing else.
        assertEquals(7 * MB, StorageLedger.pictureBytes(listOf(database, files)))
    }

    @Test
    fun `pictures do not depend on the estimate being up to date`() {
        make(database, "thumbnails/a.jpg", 5 * MB)
        // TDLib's quick total lags behind a delete: a 900 MB video already gone is still in it.
        val staleTotal = 5 * MB + 900 * MB
        // 1.29.2: the total less the videos the records name, of which there are none left.
        val shown = staleTotal
        assertNotEquals(5 * MB, shown)
        assertEquals(5 * MB, StorageLedger.pictureBytes(listOf(database, files)))
    }

    @Test
    fun `a partly streamed file counts what it holds, not its length`() {
        // A stream that skipped to the end: as long as the whole video, 64 MB of it fetched.
        val file = make(files, "temp/streamed.mp4", 1_500 * MB)
        StorageLedger.allocated = { if (it == file) 64 * MB else null }

        val stray = WatchCacheRules.straysIn(files, emptySet()).single()
        assertEquals(64 * MB, stray.bytes)
        // The length is still what a Telegram size is matched against.
        assertEquals(1_500 * MB, stray.length)
    }

    @Test
    fun `a small file is not rounded up to a whole block`() {
        val file = make(database, "thumbnails/tiny.jpg", 100)
        StorageLedger.allocated = { 4096 }
        assertEquals(100L, StorageLedger.sizeOf(file))
    }

    @Test
    fun `a file kept inside its entry, with no block of its own, counts its length`() {
        val file = make(database, "thumbnails/inline.jpg", 900)
        StorageLedger.allocated = { 0 }
        assertEquals(900L, StorageLedger.sizeOf(file))
    }

    @Test
    fun `a file system that cannot say counts the length`() {
        val file = make(database, "thumbnails/a.jpg", 2 * MB)
        StorageLedger.allocated = { error("no stat here") }
        assertEquals(2 * MB, StorageLedger.sizeOf(file))
        assertEquals(0L, StorageLedger.sizeOf(File(database, "gone.jpg")))
    }

    @Test
    fun `video notes are unmatched files, not pictures, so they are counted once`() {
        make(files, "video_notes/n.mp4", 3 * MB)
        assertEquals(0L, StorageLedger.pictureBytes(listOf(database, files)))
        assertEquals(3 * MB, WatchCacheRules.straysIn(files, emptySet()).sumOf { it.bytes })
    }

    @Test
    fun `the freed line counts the video notes the picture clear deletes too`() = runBlocking {
        make(database, "thumbnails/a.jpg", 2 * MB)
        make(files, "video_notes/n.mp4", 5 * MB)
        val roots = listOf(database, files)
        val promised = StorageLedger.pictureBytes(roots)

        // TDLib's clear of the picture kinds takes the video notes with it.
        val freed = StorageLedger.freedBy({ StorageLedger.bytesIn(roots, StorageLedger.CLEARED_DIRECTORIES) }) {
            File(database, "thumbnails").deleteRecursively()
            File(files, "video_notes").deleteRecursively()
        }

        assertEquals(2 * MB, promised)
        assertEquals(7 * MB, freed)
    }

    @Test
    fun `links are neither counted nor followed`() {
        make(database, "thumbnails/a.jpg", 1 * MB)
        val outside = Files.createTempDirectory("tm-ledger-outside").toFile()
        try {
            val big = make(outside, "big.bin", 900 * MB)
            Files.createSymbolicLink(File(database, "thumbnails/link.jpg").toPath(), big.toPath())
            Files.createSymbolicLink(File(database, "thumbnails/away").toPath(), outside.toPath())
            // A link back up to the folder it is in, which a walk that followed it would loop in.
            Files.createSymbolicLink(File(database, "thumbnails/loop").toPath(), File(database, "thumbnails").toPath())
            // A whole picture folder that is a link out.
            Files.createSymbolicLink(File(files, "photos").toPath(), outside.toPath())

            assertEquals(1 * MB, StorageLedger.pictureBytes(listOf(database, files)))
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun `a file removed while it is walked counts nothing and does not stop the walk`() {
        make(database, "thumbnails/a.jpg", 3 * MB)
        make(database, "thumbnails/b.jpg", 4 * MB)
        make(files, "photos/c.jpg", 5 * MB)
        // TDLib's own clean up deleting the thumbnails just as each is measured.
        StorageLedger.allocated = { file -> if (file.parentFile.name == "thumbnails") file.delete(); null }

        assertEquals(5 * MB, StorageLedger.pictureBytes(listOf(database, files)))
    }

    @Test
    fun `one folder reached through both roots is counted once`() {
        make(database, "thumbnails/a.jpg", 4 * MB)
        assertEquals(4 * MB, StorageLedger.pictureBytes(listOf(database, database)))
    }

    @Test
    fun `missing and odd folders count nothing`() {
        File(database, "thumbnails").writeText("not a folder")
        assertEquals(0L, StorageLedger.pictureBytes(listOf(database, File(database, "nowhere"))))
        assertEquals(0L, StorageLedger.pictureBytes(emptyList()))
    }

    @Test
    fun `one file named by two records is counted once`() {
        // The same video in two chats: two records, one file id, one file on the disk.
        data class Row(val key: String, val fileId: Int, val bytes: Long)
        val rows = listOf(Row("a", 7, 800 * MB), Row("b", 7, 800 * MB), Row("c", 9, 0), Row("d", 11, 50 * MB))

        val shown = rows.filter { it.bytes > 0 }.sumOf { it.bytes }
        assertEquals(1_650 * MB, shown)

        val once = StorageLedger.oncePerFile(rows, { it.fileId }, { it.bytes })
        assertEquals(listOf("a", "d"), once.map { it.key })
        assertEquals(850 * MB, once.sumOf { it.bytes })
    }

    @Test
    fun `the freed line says what a clear gave back, not what the row promised`() = runBlocking {
        make(database, "thumbnails/a.jpg", 6 * MB)
        // A profile photo TDLib keeps (in use) through the clear.
        make(database, "profile_photos/me.jpg", 2 * MB)
        val roots = listOf(database, files)
        val promised = StorageLedger.pictureBytes(roots)

        val freed = StorageLedger.freedBy({ StorageLedger.pictureBytes(roots) }) {
            File(database, "thumbnails").deleteRecursively()
        }

        assertEquals(8 * MB, promised)
        assertEquals(6 * MB, freed)
    }

    @Test
    fun `a clear that freed nothing while the folders grew says nothing was freed`() = runBlocking {
        make(database, "thumbnails/a.jpg", 1 * MB)
        val roots = listOf(database, files)
        val freed = StorageLedger.freedBy({ StorageLedger.pictureBytes(roots) }) {
            make(database, "thumbnails/b.jpg", 1 * MB)
        }
        assertEquals(0L, freed)
    }

    private companion object {
        const val MB = 1024L * 1024
    }
}
