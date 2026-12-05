package com.tmplayer.player.browse

import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the subtitle file browser starts, and what each Android version lets it see. */
class StorageRootsTest {

    @Test
    fun `internal storage first, then each drive, then TMPlayer's own folder, with no duplicates`() {
        val roots = StorageRoots.build(
            internal = StorageRoots.Candidate("Internal storage", "/storage/emulated/0", removable = false),
            removable = listOf(
                StorageRoots.Candidate("USB drive", "/storage/ABCD-1234/", removable = true),
                StorageRoots.Candidate("USB drive again", "/storage/ABCD-1234", removable = true),
                StorageRoots.Candidate("SD card", "/storage/1111-2222", removable = true),
            ),
            appFolder = "/storage/emulated/0/Android/data/org.tmplayer/files",
        )
        assertEquals(listOf("Internal storage", "USB drive", "SD card", L.tracksBrowseRootApp), roots.map { it.label })
        assertEquals(BrowseRoot.Kind.Removable, roots[1].kind)
        assertEquals("/storage/ABCD-1234", roots[1].path)
        assertEquals(BrowseRoot.Kind.App, roots.last().kind)
    }

    @Test
    fun `a device that reports nothing still gets the app folder`() {
        val roots = StorageRoots.build(null, emptyList(), "/data/files")
        assertEquals(listOf("/data/files"), roots.map { it.path })
        assertTrue(StorageRoots.build(null, emptyList(), null).isEmpty())
    }

    @Test
    fun `the top of a volume is found from its app folder`() {
        assertEquals("/storage/ABCD-1234", StorageRoots.volumeTop("/storage/ABCD-1234/Android/data/org.tmplayer/files"))
        assertEquals("/storage/emulated/0", StorageRoots.volumeTop("/storage/emulated/0/Android/data/x/files"))
        assertNull(StorageRoots.volumeTop("/data/user/0/org.tmplayer/files"))
        assertNull(StorageRoots.volumeTop("/Android/data/x"))
        assertNull(StorageRoots.volumeTop(""))
    }

    @Test
    fun `Android 6 to 10 ask for the read permission, 11 and 12 for media and warn, 13 and later cannot ask`() {
        val ten = StorageRoots.accessFor(29, held = false)
        assertTrue(ten.askable)
        assertFalse(ten.granted)
        assertFalse(ten.limited)
        assertTrue(StorageRoots.accessFor(29, held = true).granted)
        assertFalse(StorageRoots.accessFor(29, held = true).askable)

        val six = StorageRoots.accessFor(23, held = false)
        assertTrue(six.askable)

        val eleven = StorageRoots.accessFor(30, held = false)
        assertTrue(eleven.askable)
        assertTrue(eleven.limited)
        val twelve = StorageRoots.accessFor(32, held = true)
        assertTrue(twelve.granted)
        assertTrue(twelve.limited)

        // Nothing to ask for from Android 13: the permission does nothing, and the browser says what it may not see.
        for (sdk in listOf(33, 34, 35, 36)) {
            val access = StorageRoots.accessFor(sdk, held = false)
            assertFalse("sdk $sdk", access.askable)
            assertTrue("sdk $sdk", access.limited)
            assertTrue("sdk $sdk", access.granted)
        }
    }
}
