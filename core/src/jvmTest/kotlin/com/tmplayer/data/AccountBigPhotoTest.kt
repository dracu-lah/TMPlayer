package com.tmplayer.data

import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.ProfilePhoto
import dev.g000sha256.tdl.dto.RemoteFile
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * UR-13: the Settings header draws TDLib's big profile photo, so [Account] keeps its file id apart
 * from the small one, and 0 when the user has no photo.
 */
class AccountBigPhotoTest {

    private fun file(id: Int) =
        File(id, 1_000, 1_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$id", "u$id", false, true, 1_000))

    @Test
    fun `the big photo id is filled apart from the small one`() {
        val photo = ProfilePhoto(1L, small = file(11), big = file(22), minithumbnail = null, hasAnimation = false, isPersonal = false)
        val account = Account.of("Asha", "Rao", "asha", "447700900123", photo)
        assertEquals(11, account.photoFileId)
        assertEquals(22, account.bigPhotoFileId)
        assertEquals("Asha Rao", account.name)
        assertEquals("447700900123", account.phoneNumber)
    }

    @Test
    fun `no photo gives 0 for both ids`() {
        val account = Account.of("Asha", "", "", "", null)
        assertEquals(0, account.photoFileId)
        assertEquals(0, account.bigPhotoFileId)
        assertEquals("", account.phoneNumber)
    }

    @Test
    fun `a blank name falls back and a changed big photo is another account`() {
        val one = Account.of("", " ", "", "", null)
        assertEquals("Telegram", one.name)
        assert(one != one.copy(bigPhotoFileId = 5))
    }
}
