package com.tmplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A sign out can never hang (GitHub #25): the logout's answer is waited for a bounded time, the
 * viewer can skip the wait, and what follows is a sign out on this device only for the profile
 * that was asked, never another.
 */
class SignOutTimeoutTest {

    private fun skip() = CompletableDeferred<Unit>()

    @Test
    fun `a client that never answers ends in a time out, not a hang`() = runBlocking {
        val end = withTimeout(5_000) { LogOutWait.run(100, skip()) { awaitCancellation() } }
        assertEquals(LogOutEnd.TimedOut, end)
    }

    @Test
    fun `with no connection the wait is short and the skip is offered at once (D23)`() {
        assertEquals(3_000L, LogOutWait.answerMs(offline = true))
        assertEquals(LogOutWait.ANSWER_MS, LogOutWait.answerMs(offline = false))
        assertEquals(0L, LogOutWait.offerSkipAfterMs(offline = true))
        assertEquals(LogOutWait.OFFER_SKIP_MS, LogOutWait.offerSkipAfterMs(offline = false))
        assertTrue(LogOutWait.OFFLINE_ANSWER_MS < LogOutWait.ANSWER_MS)
    }

    @Test
    fun `an answer in time is Done, a refusal is Failed`() = runBlocking {
        assertEquals(LogOutEnd.Done, LogOutWait.run(1_000, skip()) { true })
        assertEquals(LogOutEnd.Failed, LogOutWait.run(1_000, skip()) { false })
    }

    @Test
    fun `a request that throws is Failed, garbage never escapes`() = runBlocking {
        assertEquals(LogOutEnd.Failed, LogOutWait.run(1_000, skip()) { error("garbage") })
        assertEquals(LogOutEnd.Failed, LogOutWait.run(1_000, skip()) { throw IllegalStateException(null as String?) })
    }

    @Test
    fun `an answer that comes late changes nothing and breaks nothing`() = runBlocking {
        var answered = false
        val end = LogOutWait.run(50, skip()) {
            delay(300)
            answered = true
            true
        }
        assertEquals(LogOutEnd.TimedOut, end)
        delay(400)
        assertFalse("the late request was dropped with the wait", answered)
    }

    @Test
    fun `Sign out here anyway ends the wait at once, once`() = runBlocking {
        val gate = skip()
        val waiting = async { LogOutWait.run(60_000, gate) { awaitCancellation() } }
        delay(50)
        gate.complete(Unit)
        gate.complete(Unit)
        assertEquals(LogOutEnd.Skipped, withTimeout(2_000) { waiting.await() })
    }

    @Test
    fun `the request is sent before the wait, whatever the caller does`() = runBlocking {
        var sent = false
        val job = launch {
            LogOutWait.run(60_000, skip()) {
                sent = true
                awaitCancellation()
            }
        }
        delay(50)
        job.cancel()
        job.join()
        assertTrue(sent)
    }

    @Test
    fun `the caller's own cancellation still propagates`() = runBlocking {
        val job = async { LogOutWait.run(60_000, skip()) { awaitCancellation() } }
        delay(50)
        job.cancel()
        val thrown = runCatching { job.await() }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
    }

    // The switcher over a client whose log out is never confirmed.

    private val dir: File = Files.createTempDirectory("signout-timeout").toFile()
    private val base = TempPaths()
    private val host = FakeHost()
    private val book = testBook(dir)
    private val switcher = AccountSwitcher(book, host, base = { base }, closeTimeoutMs = 200L)

    @Test
    fun `an unconfirmed log out of one profile removes only that profile here and says Telegram did not confirm`() = runBlocking {
        val a = (switcher.add() as AddResult.Added).profile
        switcher.noteSignedIn(host.me(book, 11L, "A"))
        switcher.switchTo(AccountRules.ADOPTED_ID)
        switcher.noteSignedIn(host.me(book, 10L, "Main"))
        val mainDb = AccountDirs.pathsFor(base, book.list.value.byId(AccountRules.ADOPTED_ID)).databaseDir
        File(mainDb, "keep.txt").apply { parentFile.mkdirs() }.writeText("main's session")
        host.logOutConfirms = false

        val out = withTimeout(5_000) { switcher.signOutProfile(a.id) { _, _ -> } }

        out as SignOutResult.SignedOut
        assertFalse("Telegram did not confirm", out.remoteEnded)
        assertEquals(AccountRules.ADOPTED_ID, out.next?.id)
        assertNull("the signed out profile is gone here", book.list.value.byId(a.id))
        assertFalse(AccountDirs.pathsFor(base, a).databaseDir.exists())
        assertTrue("the other profile's session is untouched", File(mainDb, "keep.txt").exists())
        assertEquals(10L, book.list.value.byId(AccountRules.ADOPTED_ID)?.telegramId)
    }

    @Test
    fun `an unconfirmed log out of the last profile leaves an empty database on the normal sign in`() = runBlocking {
        switcher.noteSignedIn(host.me(book, 10L, "Main"))
        val db = AccountDirs.pathsFor(base, book.list.value.byId(AccountRules.ADOPTED_ID)).databaseDir
        File(db, "session.bin").apply { parentFile.mkdirs() }.writeText("a saved session")
        host.logOutConfirms = false
        val before = host.opened.size

        val out = withTimeout(5_000) { switcher.signOutProfile(AccountRules.ADOPTED_ID) { _, last -> assertTrue(last) } }

        out as SignOutResult.SignedOut
        assertFalse(out.remoteEnded)
        assertNull(out.next)
        assertFalse("the saved session is gone, so the next start does not sign in again", File(db, "session.bin").exists())
        assertTrue("a client was opened over the fresh folder", host.opened.size > before)
        assertEquals("the record stays, empty", 0L, book.list.value.active?.telegramId)
        assertEquals(1, book.list.value.profiles.size)
    }

    @Test
    fun `an unconfirmed log out when no other profile can be opened still clears this profile's session files`() = runBlocking {
        switcher.noteSignedIn(host.me(book, 10L, "Main"))
        val a = (switcher.add() as AddResult.Added).profile
        switcher.noteSignedIn(host.me(book, 11L, "A"))
        val b = (switcher.add() as AddResult.Added).profile
        switcher.noteSignedIn(host.me(book, 12L, "B"))
        // B is the open one; the other two have lost their folders, so neither can be opened.
        val db = AccountDirs.pathsFor(base, b).databaseDir
        File(db, "session.bin").writeText("a saved session")
        AccountDirs.pathsFor(base, a).databaseDir.deleteRecursively()
        AccountDirs.pathsFor(base, book.list.value.byId(AccountRules.ADOPTED_ID)).databaseDir.deleteRecursively()
        host.logOutConfirms = false

        val out = withTimeout(5_000) { switcher.signOutProfile(b.id) { _, _ -> } }

        out as SignOutResult.SignedOut
        assertFalse(out.remoteEnded)
        assertNull(out.next)
        assertFalse("the saved session is gone from the open profile", File(db, "session.bin").exists())
        assertEquals("the record is empty", 0L, book.list.value.byId(b.id)?.telegramId)
    }

    @Test
    fun `a wipe that did not happen is reported as a failure, never as signed out`() = runBlocking {
        switcher.noteSignedIn(host.me(book, 10L, "Main"))
        val db = AccountDirs.pathsFor(base, book.list.value.byId(AccountRules.ADOPTED_ID)).databaseDir
        val locked = File(db, "locked").apply { mkdirs() }
        File(locked, "session.bin").writeText("a saved session")
        // A folder that cannot be emptied (a read only parent stands for a file Windows keeps open).
        locked.setWritable(false)
        org.junit.Assume.assumeFalse("running as a user who can delete anyway", runCatching { File(locked, "probe").createNewFile() }.getOrDefault(false))
        host.logOutConfirms = false
        try {
            val out = withTimeout(5_000) { switcher.signOutProfile(AccountRules.ADOPTED_ID) { _, _ -> } }
            assertEquals(SignOutResult.Failed, out)
            assertEquals("kept as it was, still signed in here", 10L, book.list.value.active?.telegramId)
        } finally {
            locked.setWritable(true)
        }
    }

    @Test
    fun `a confirmed log out still says so and keeps the session files rule`() = runBlocking {
        switcher.noteSignedIn(host.me(book, 10L, "Main"))
        val out = switcher.signOutProfile(AccountRules.ADOPTED_ID) { _, _ -> }
        assertEquals(SignOutResult.SignedOut(null), out)
        assertTrue((out as SignOutResult.SignedOut).remoteEnded)
    }

    @Test
    fun `a second sign out of the same profile logs nothing out again`() = runBlocking {
        val a = (switcher.add() as AddResult.Added).profile
        switcher.noteSignedIn(host.me(book, 11L, "A"))
        host.logOutConfirms = false
        val first = async { switcher.signOutProfile(a.id) { _, _ -> } }
        val second = async { switcher.signOutProfile(a.id) { _, _ -> } }
        val results = listOf(first.await(), second.await())
        assertEquals("one session ended", 1, host.logOuts)
        assertEquals(1, results.count { it is SignOutResult.SignedOut })
        assertEquals(1, results.count { it === SignOutResult.Unknown })
        assertNotNull(book.list.value.byId(AccountRules.ADOPTED_ID))
    }

    @Test
    fun `remove all accounts says when any of them was not confirmed`() = runBlocking {
        (switcher.add() as AddResult.Added).also { switcher.noteSignedIn(host.me(book, 1L, "One")) }
        host.logOutConfirms = false
        val out = withTimeout(10_000) { switcher.removeAll { _, _ -> } }
        assertFalse((out as SignOutResult.SignedOut).remoteEnded)
        assertEquals(listOf(AccountRules.ADOPTED_ID), book.list.value.profiles.map { it.id })
    }
}
