package com.tmplayer.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The check behind a forgotten PIN: only the right two-step password of the right account is yes. */
class TwoStepCheckTest {

    private val owner = AccountStamp(0L, null)

    /** As TDLib: with no two-step password every text is accepted. */
    private class Calls : TwoStepCalls {
        var id = 100L
        var password: String? = "correct horse"
        var turnOffOnTry = false
        var error: TdlError? = null
        var hang = false
        var onTry: () -> Unit = {}
        val tried = ArrayList<String>()

        override suspend fun myId() = id
        override suspend fun hasPassword() = password != null

        override suspend fun tryPassword(password: String) {
            tried += password
            if (hang) awaitCancellation()
            error?.let { throw it }
            if (this.password != null && password != this.password) throw TdlError(400, "PASSWORD_HASH_INVALID")
            if (turnOffOnTry) this.password = null
            onTry()
        }
    }

    private val calls = Calls()
    private var may = true

    private fun checker(link: TwoStepLink = TwoStepLink.Open(calls)) =
        SessionTwoStepCheck(link = { link }, mayAct = { may }, timeoutMs = 300L)

    private fun check(password: String, expected: Long = 100L, link: TwoStepLink = TwoStepLink.Open(calls)) =
        runBlocking { checker(link).check(owner, expected, password) }

    @Test
    fun `an account with no two-step password accepts any text and opens nothing`() {
        calls.password = null
        for (text in listOf("x", "anything at all", "correct horse")) assertEquals(TwoStepAnswer.NotOn, check(text))
        assertTrue("not even asked", calls.tried.isEmpty())
    }

    @Test
    fun `turned off between the two reads is no`() {
        calls.turnOffOnTry = true
        assertEquals(TwoStepAnswer.NotOn, check("correct horse"))
    }

    @Test
    fun `only the right password is yes, spaces and all`() {
        assertEquals(TwoStepAnswer.Right, check("correct horse"))
        assertEquals(TwoStepAnswer.Wrong, check("correct horse "))
        assertEquals("correct horse ", calls.tried.last())
    }

    @Test
    fun `another account, no expected id and another profile open are no`() {
        assertEquals(TwoStepAnswer.Failed, check("correct horse", expected = 101L))
        calls.id = 0L
        assertEquals(TwoStepAnswer.Failed, check("correct horse", expected = 0L))
        assertTrue(calls.tried.isEmpty())
        calls.id = 100L
        calls.onTry = { may = false }
        assertEquals(TwoStepAnswer.Failed, check("correct horse"))
        may = true
        calls.onTry = { calls.id = 7L }
        assertEquals(TwoStepAnswer.Failed, check("correct horse"))
    }

    @Test
    fun `errors, a flood wait, silence, no session and an ended one are all no`() {
        calls.error = TdlError(500, "Internal")
        assertEquals(TwoStepAnswer.Failed, check("correct horse"))
        calls.error = TdlError(429, "Too Many Requests: retry after 30")
        assertTrue(check("correct horse") is TwoStepAnswer.Wait)
        calls.error = null
        calls.hang = true
        assertEquals(TwoStepAnswer.Offline, check("correct horse"))
        assertEquals(TwoStepAnswer.Offline, check("correct horse", link = TwoStepLink.Away))
        assertEquals(TwoStepAnswer.Ended, check("correct horse", link = TwoStepLink.Ended))
        runBlocking {
            assertEquals(TwoStepState.Offline, checker(TwoStepLink.Away).isOn(owner))
            assertEquals(TwoStepState.Ended, checker(TwoStepLink.Ended).isOn(owner))
        }
    }
}
