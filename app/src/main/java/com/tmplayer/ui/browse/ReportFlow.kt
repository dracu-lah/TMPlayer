package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import com.tmplayer.data.Accounts
import com.tmplayer.data.ChatReportOutcome
import com.tmplayer.data.ChatReports
import com.tmplayer.data.DataSandbox
import com.tmplayer.data.Failures
import com.tmplayer.data.SponsoredReportOption
import com.tmplayer.data.Td
import com.tmplayer.i18n.L
import com.tmplayer.ui.auth.PaneField
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.LocalConfirmField
import com.tmplayer.ui.components.ToastKind
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.confirmFieldActions
import com.tmplayer.ui.components.confirmFieldKeys
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.showMessage
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What a report is about: a chat, or the [messageIds] (its videos) in it. Equal by what it names, so
 * a caller that builds it again while the sheet is open neither restarts the report nor says it twice.
 */
class ReportTarget(val chatId: Long, val messageIds: LongArray = LongArray(0)) {
    override fun equals(other: Any?): Boolean =
        other is ReportTarget && other.chatId == chatId && other.messageIds.contentEquals(messageIds)

    override fun hashCode(): Int = 31 * chatId.hashCode() + messageIds.contentHashCode()
}

/** The step of a report the sheet shows. */
sealed interface ReportStep {
    /** Telegram's reasons are on their way. */
    data object Loading : ReportStep

    data class Reasons(val title: String, val options: List<SponsoredReportOption>) : ReportStep

    /** Telegram asked for a few words with the reason [optionId]. */
    class Comment(val optionId: ByteArray, val optional: Boolean) : ReportStep

    /** A pick got no answer in time: TDLib may have filed it, so the sheet offers no retry, only Close. */
    data object Unknown : ReportStep
}

/** How one step of the dialogue ended. */
internal sealed interface StepEnd {
    class Answer(val outcome: ChatReportOutcome) : StepEnd

    /** Telegram did not answer in time. [maybeFiled] is true after a pick: the report may be in. */
    class NoAnswer(val maybeFiled: Boolean) : StepEnd

    class Error(val error: Exception) : StepEnd
}

/**
 * Runs one step with [call], waiting at most [timeoutMs]. The first ask (empty [optionId]) files
 * nothing, so its timeout is safe to retry; a pick or a comment may have been filed already.
 */
internal suspend fun runReportStep(
    optionId: ByteArray,
    timeoutMs: Long = STEP_TIMEOUT_MS,
    call: suspend () -> ChatReportOutcome,
): StepEnd = try {
    withTimeoutOrNull(timeoutMs) { call() }
        ?.let { StepEnd.Answer(it) }
        ?: StepEnd.NoAnswer(maybeFiled = optionId.isNotEmpty())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    StepEnd.Error(error)
}

/** Cancel waits while a pick is in flight: leaving would drop the answer, not the TDLib request. */
internal fun cancelAllowed(busy: Boolean, optionId: ByteArray?): Boolean = !(busy && optionId != null && optionId.isNotEmpty())

/** How long one step may wait for Telegram before the sheet says it did not answer. */
private const val STEP_TIMEOUT_MS = 30_000L

/** More than anybody types on a remote; a paste beyond it is cut. */
private const val COMMENT_MAX = 1_000

/**
 * Reports a chat or a video to Telegram's moderators (CP35 DM14, Google Play's rule for apps that
 * show other people's content), on the phone, the tablet and the television.
 *
 * Telegram leads: its own reasons, in the account's language, then perhaps finer ones or a comment,
 * until it says the report is in. Nothing is filed until a reason is picked. The result is said in
 * a message after the sheet goes; a failure stays in the sheet with Try again. The demo has no
 * Telegram account, so there it only says so.
 */
@Composable
fun ReportFlow(target: ReportTarget, onDone: () -> Unit) {
    val s = LocalStrings.current
    val context = LocalContext.current
    if (DataSandbox.active) {
        LaunchedEffect(target) {
            showMessage(context, s.reportDemo, byPress = true)
            onDone()
        }
        return
    }
    var step by remember(target) { mutableStateOf<ReportStep>(ReportStep.Loading) }
    var busy by remember(target) { mutableStateOf(false) }
    var failed by remember(target) { mutableStateOf<String?>(null) }
    // The step a Try again repeats: the first ask, or the last pick.
    var lastAsk by remember(target) { mutableStateOf<Pair<ByteArray, String>?>(null) }
    val scope = rememberCoroutineScope()
    // The profile this sheet opened under: a switch while it is open must not file the report as the next one.
    val owner = remember(target) { Accounts.stamp }

    fun ask(optionId: ByteArray, text: String) {
        if (busy) return
        busy = true
        failed = null
        lastAsk = optionId to text
        scope.launch {
            val end = try {
                runReportStep(optionId) {
                    val reports = ChatReports((Td.sessionFor(owner) ?: error("the profile changed or has no connection")).client)
                    if (optionId.isEmpty()) {
                        reports.start(target.chatId, target.messageIds)
                    } else {
                        reports.send(target.chatId, target.messageIds, optionId, text)
                    }
                }
            } finally {
                busy = false
            }
            val outcome = when (end) {
                is StepEnd.Answer -> end.outcome
                is StepEnd.NoAnswer -> {
                    if (end.maybeFiled) step = ReportStep.Unknown else failed = s.reportFailed(L.errorsNoAnswer)
                    null
                }
                is StepEnd.Error -> {
                    failed = s.reportFailed(Failures.humanise(end.error))
                    null
                }
            }
            when (outcome) {
                null -> Unit
                is ChatReportOutcome.Options -> step = ReportStep.Reasons(outcome.title, outcome.options)
                is ChatReportOutcome.TextRequired -> step = ReportStep.Comment(outcome.optionId, outcome.optional)
                ChatReportOutcome.Reported -> {
                    showMessage(context, s.reportSent, ToastKind.Success, byPress = true)
                    onDone()
                }
                ChatReportOutcome.MessagesRequired -> {
                    showMessage(context, s.reportNeedsVideo, byPress = true)
                    onDone()
                }
                ChatReportOutcome.NotReportable -> {
                    showMessage(context, s.reportNotReportable, byPress = true)
                    onDone()
                }
            }
        }
    }

    LaunchedEffect(target) { ask(ByteArray(0), "") }

    ReportSheet(
        step = step,
        busy = busy,
        failed = failed,
        onPick = { ask(it.id, "") },
        onSendComment = { optionId, text -> ask(optionId, text) },
        onRetry = { lastAsk?.let { (option, text) -> ask(option, text) } },
        onCancel = { if (cancelAllowed(busy, lastAsk?.first)) onDone() },
    )
}

/**
 * The report's sheet for [step], drawn alike on a phone and under a remote. A remote starts on
 * Cancel, so a stray OK never files a report; Up reaches the reasons. A comment step is a prompt
 * whose field takes the remote, as every prompt with a field does ([TvConfirm]'s focusField).
 */
@Composable
fun ReportSheet(
    step: ReportStep,
    busy: Boolean,
    failed: String?,
    onPick: (SponsoredReportOption) -> Unit,
    onSendComment: (optionId: ByteArray, text: String) -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val s = LocalStrings.current
    if (step is ReportStep.Comment) {
        var text by remember(step) { mutableStateOf("") }
        val field = remember { FocusRequester() }
        TvConfirm(
            title = s.reportCommentTitle,
            message = if (step.optional) s.reportCommentOptional else s.reportCommentMessage,
            detail = failed ?: s.reportSending.takeIf { busy },
            confirmLabel = s.reportSend,
            destructive = false,
            icon = TmIcons.Warning,
            focusField = field,
            onDismiss = onCancel,
            onConfirm = {
                val words = text.trim()
                if (step.optional || words.isNotEmpty()) onSendComment(step.optionId, words)
            },
            extra = {
                val prompt = LocalConfirmField.current
                PaneField(
                    value = text,
                    onValueChange = {
                        text = it.take(COMMENT_MAX)
                        prompt?.typed()
                    },
                    placeholder = s.reportComment,
                    modifier = Modifier.fillMaxWidth().focusRequester(field).confirmFieldKeys(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = confirmFieldActions(),
                )
            },
        )
        return
    }
    val cancel = remember { FocusRequester() }
    if (step is ReportStep.Unknown) {
        ChoiceSheet(
            title = s.reportLabel,
            note = s.reportUnknown,
            onDismiss = onCancel,
            onClose = onCancel,
            closeFocus = cancel,
            ignoreRelease = !isTouch(),
        ) { FocusOnOpen(cancel, key = step) }
        return
    }
    val reasons = step as? ReportStep.Reasons
    val note = when {
        failed != null -> failed
        busy && reasons != null -> s.reportSending
        reasons == null -> s.reportLoading
        else -> s.reportNote
    }
    ChoiceSheet(
        title = reasons?.title?.ifBlank { null } ?: s.reportLabel,
        note = note,
        onDismiss = onCancel,
        onClose = onCancel,
        closeFocus = cancel,
        closeLabel = s.commonCancel,
        // Opened from a menu by a press of OK, whose release must not pick a reason.
        ignoreRelease = !isTouch(),
    ) {
        if (reasons != null) {
            ChoiceList {
                reasons.options.forEach { option ->
                    ChoiceLine(title = option.text) { onPick(option) }
                }
            }
        }
        if (failed != null && reasons == null) {
            ChoiceList { ChoiceLine(title = s.commonTryAgain, icon = TmIcons.Refresh, onClick = onRetry) }
        }
        // Again on every new list of reasons: Telegram's finer ones start on Cancel too.
        FocusOnOpen(cancel, key = reasons)
    }
}
