package com.tmplayer.data

import dev.g000sha256.tdl.dto.ReportChatResult
import dev.g000sha256.tdl.dto.ReportChatResultMessagesRequired
import dev.g000sha256.tdl.dto.ReportChatResultOk
import dev.g000sha256.tdl.dto.ReportChatResultOptionRequired
import dev.g000sha256.tdl.dto.ReportChatResultTextRequired
import dev.g000sha256.tdl.dto.ReportOption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Telegram's answers to `reportChat` as the report dialogue's next step (CP35 DM14). */
class ChatReportsTest {

    private fun option(id: Int, text: String) = ReportOption(byteArrayOf(id.toByte()), text)

    @Test
    fun `Telegram's reasons come through in its order, with their ids and title`() {
        val outcome = mapChatReportResult(
            ReportChatResultOptionRequired(
                " Report ",
                arrayOf(option(1, "Spam"), option(2, "Violence"), option(3, "Child abuse"), option(4, "Copyright"), option(5, "Other")),
            ),
        )
        outcome as ChatReportOutcome.Options
        assertEquals("Report", outcome.title)
        assertEquals(listOf("Spam", "Violence", "Child abuse", "Copyright", "Other"), outcome.options.map { it.text })
        assertArrayEquals(byteArrayOf(4), outcome.options[3].id)
    }

    @Test
    fun `the option ids are copies, so a reused answer cannot change a pick`() {
        val raw = option(7, "Spam")
        val outcome = mapChatReportResult(ReportChatResultOptionRequired("", arrayOf(raw))) as ChatReportOutcome.Options
        raw.id[0] = 9
        assertArrayEquals(byteArrayOf(7), outcome.options.single().id)
    }

    @Test
    fun `reasons with no text are dropped, and none left means it cannot be reported`() {
        val some = mapChatReportResult(ReportChatResultOptionRequired("", arrayOf(option(1, " "), option(2, "Other"))))
        assertEquals(listOf("Other"), (some as ChatReportOutcome.Options).options.map { it.text })
        assertSame(ChatReportOutcome.NotReportable, mapChatReportResult(ReportChatResultOptionRequired("Report", arrayOf(option(1, "")))))
        assertSame(ChatReportOutcome.NotReportable, mapChatReportResult(ReportChatResultOptionRequired("Report", emptyArray())))
    }

    @Test
    fun `a comment step keeps its option and whether it may be empty`() {
        val outcome = mapChatReportResult(ReportChatResultTextRequired(byteArrayOf(3, 4), true)) as ChatReportOutcome.TextRequired
        assertArrayEquals(byteArrayOf(3, 4), outcome.optionId)
        assertTrue(outcome.optional)
    }

    @Test
    fun `messages required and ok map to their own steps`() {
        assertSame(ChatReportOutcome.MessagesRequired, mapChatReportResult(ReportChatResultMessagesRequired()))
        assertSame(ChatReportOutcome.Reported, mapChatReportResult(ReportChatResultOk()))
    }

    /** One recorded `reportChat` call. */
    private class Filed(val chatId: Long, val optionId: ByteArray, val messageIds: LongArray, val text: String)

    private fun fake(canBeReported: Boolean, answer: ReportChatResult, filed: MutableList<Filed>) = ChatReports(
        canBeReported = { canBeReported },
        reportChat = { chatId, optionId, messageIds, text ->
            filed += Filed(chatId, optionId, messageIds, text)
            answer
        },
    )

    @Test
    fun `start asks with an empty option and an empty text, so nothing is filed`() = runTest {
        val filed = mutableListOf<Filed>()
        val answer = ReportChatResultOptionRequired("Report", arrayOf(option(1, "Spam")))
        val outcome = fake(true, answer, filed).start(42L, longArrayOf(7L))
        assertTrue(outcome is ChatReportOutcome.Options)
        val call = filed.single()
        assertEquals(42L, call.chatId)
        assertEquals(0, call.optionId.size)
        assertEquals("", call.text)
        assertArrayEquals(longArrayOf(7L), call.messageIds)
    }

    @Test
    fun `a chat Telegram takes no report for is not asked about at all`() = runTest {
        val filed = mutableListOf<Filed>()
        val outcome = fake(false, ReportChatResultOk(), filed).start(42L, LongArray(0))
        assertSame(ChatReportOutcome.NotReportable, outcome)
        assertTrue(filed.isEmpty())
    }
}
