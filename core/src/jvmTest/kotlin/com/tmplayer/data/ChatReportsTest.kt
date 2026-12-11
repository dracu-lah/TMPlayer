package com.tmplayer.data

import dev.g000sha256.tdl.dto.ReportChatResultMessagesRequired
import dev.g000sha256.tdl.dto.ReportChatResultOk
import dev.g000sha256.tdl.dto.ReportChatResultOptionRequired
import dev.g000sha256.tdl.dto.ReportChatResultTextRequired
import dev.g000sha256.tdl.dto.ReportOption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
}
