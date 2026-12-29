package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsLockGapsTest {

    @After
    fun tearDown() = ChatGate.set(null)

    private val saved = ChatSummary(5L, "Saved Messages", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Saved)

    @Test
    fun `Saved Messages is opened at once only when the lock allows it`() = runBlocking {
        ChatGate.set(null)
        assertEquals(saved, shownNow(saved))
        ChatGate.set(setOf(5L))
        assertEquals(saved, shownNow(saved))
        ChatGate.set(setOf(6L))
        assertNull(shownNow(saved))
        ChatGate.set(emptySet())
        assertNull(shownNow(saved))
    }

    @Test
    fun `with several profiles only the end of the owner's session drops the forgotten lock`() {
        assertTrue(AccountRules.signInDropsAppLock(profiles = 2, listUnread = false, ended = true, ownerOpen = true))
        assertFalse(AccountRules.signInDropsAppLock(profiles = 2, listUnread = false, ended = true, ownerOpen = false))
        assertFalse(AccountRules.signInDropsAppLock(profiles = 2, listUnread = false, ended = false, ownerOpen = true))
        assertTrue(AccountRules.signInDropsAppLock(profiles = 1, listUnread = false, ended = false, ownerOpen = false))
        assertFalse(AccountRules.signInDropsAppLock(profiles = 1, listUnread = true, ended = false, ownerOpen = true))
    }

    private fun list(activeId: String) = AccountList(
        listOf(
            Profile(id = "main", folder = null, telegramId = 11L),
            Profile(id = "p2", folder = "p2", telegramId = 22L),
        ),
        activeId,
    )

    @Test
    fun `the lock goes with the account that set the PIN, not the first login`() {
        assertFalse(AccountRules.ownsAppLock(list("main"), pinAccount = 22L, fallbackId = "main") { true })
        assertTrue(AccountRules.ownsAppLock(list("p2"), pinAccount = 22L, fallbackId = "main") { true })
    }

    @Test
    fun `without a usable record the first login still lets an adult back in`() {
        assertTrue(AccountRules.ownsAppLock(list("main"), pinAccount = 0L, fallbackId = "main") { true })
        assertTrue(AccountRules.ownsAppLock(list("main"), pinAccount = 33L, fallbackId = "main") { true })
        assertTrue(AccountRules.ownsAppLock(list("main"), pinAccount = 22L, fallbackId = "main") { false })
    }
}
