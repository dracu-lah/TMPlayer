package com.tmplayer.data

import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.dto.ReportChatResult
import dev.g000sha256.tdl.dto.ReportChatResultMessagesRequired
import dev.g000sha256.tdl.dto.ReportChatResultOk
import dev.g000sha256.tdl.dto.ReportChatResultOptionRequired
import dev.g000sha256.tdl.dto.ReportChatResultTextRequired

/**
 * Where Telegram's report of a chat, or of its videos, stands after one step (CP35 DM14).
 *
 * TDLib's `reportChat` is a dialogue: asked with no option it answers with Telegram's own reasons
 * ([Options]), which can lead to finer ones, to a comment ([TextRequired]) or to the messages it
 * wants to see ([MessagesRequired]), until it answers [Reported]. The reasons are Telegram's, in
 * the account's language, so the app keeps no list of its own.
 */
sealed interface ChatReportOutcome {
    /** Pick one. [title] may be blank; the options are never empty (see [mapChatReportResult]). */
    data class Options(val title: String, val options: List<SponsoredReportOption>) : ChatReportOutcome

    /** Ask for a comment and send it with [optionId]; [optional] lets it go empty. */
    class TextRequired(val optionId: ByteArray, val optional: Boolean) : ChatReportOutcome

    /** Telegram wants the messages the report is about: the chat alone is not enough. */
    data object MessagesRequired : ChatReportOutcome

    data object Reported : ChatReportOutcome

    /** Telegram takes no report for this chat (the viewer's own Saved Messages), or offered no reason. */
    data object NotReportable : ChatReportOutcome
}

/**
 * The only place TMPlayer reports a chat or its messages to Telegram, and only on the viewer's press.
 * The two TDLib calls are lambdas so a test can stand in for TDLib ([TdlClient] is a class, not an interface).
 */
class ChatReports internal constructor(
    private val canBeReported: suspend (chatId: Long) -> Boolean,
    private val reportChat: suspend (chatId: Long, optionId: ByteArray, messageIds: LongArray, text: String) -> ReportChatResult,
) {
    constructor(td: TdlClient) : this(
        canBeReported = { td.getChat(it).value().canBeReported },
        reportChat = { chatId, optionId, messageIds, text -> td.reportChat(chatId, optionId, messageIds, text).value() },
    )

    /** Telegram's first list of reasons for [chatId], or [ChatReportOutcome.NotReportable]. Files nothing yet. */
    suspend fun start(chatId: Long, messageIds: LongArray): ChatReportOutcome {
        if (!canBeReported(chatId)) return ChatReportOutcome.NotReportable
        return send(chatId, messageIds, byteArrayOf(), "")
    }

    /** The next step with the reason [optionId] and, once Telegram asked for one, the comment [text]. */
    suspend fun send(chatId: Long, messageIds: LongArray, optionId: ByteArray, text: String): ChatReportOutcome =
        mapChatReportResult(reportChat(chatId, optionId, messageIds, text))
}

/** Telegram's answer as the dialogue's next step. Reasons with no text are dropped, and none left is [ChatReportOutcome.NotReportable]. */
fun mapChatReportResult(result: ReportChatResult): ChatReportOutcome = when (result) {
    is ReportChatResultOptionRequired -> {
        val options = result.options
            .filter { it.text.isNotBlank() }
            .map { SponsoredReportOption(it.id.copyOf(), it.text.trim()) }
        if (options.isEmpty()) ChatReportOutcome.NotReportable else ChatReportOutcome.Options(result.title.trim(), options)
    }
    is ReportChatResultTextRequired -> ChatReportOutcome.TextRequired(result.optionId.copyOf(), result.isOptional)
    is ReportChatResultMessagesRequired -> ChatReportOutcome.MessagesRequired
    is ReportChatResultOk -> ChatReportOutcome.Reported
}
