package com.tmplayer.ui.components

import com.tmplayer.ui.components.tvFieldActions
import com.tmplayer.ui.components.tvField
import com.tmplayer.ui.components.rememberTvFieldState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.Feedback
import com.tmplayer.data.FeedbackDraft
import com.tmplayer.data.FeedbackReport
import com.tmplayer.data.FeedbackReports
import com.tmplayer.data.FeedbackSender
import com.tmplayer.data.FeedbackSender.State
import com.tmplayer.data.FeedbackShots
import com.tmplayer.data.FeedbackUpload
import com.tmplayer.data.MediaText
import com.tmplayer.data.Shot
import com.tmplayer.i18n.Strings
import com.tmplayer.platform.Background
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone

/**
 * "Report a problem" and "Request a feature" written in the app (HX64), on every platform: the
 * form, the confirm step that shows word for word what is sent, and what happened after. The phone
 * and the desktop draw [FeedbackDialog]; the television draws [FeedbackBody] in its own panel
 * beside a QR code for the phone route, so the words and the order are the same everywhere.
 */
class FeedbackActions(
    val onEdit: ((FeedbackDraft) -> FeedbackDraft) -> Unit,
    val onNext: () -> Unit,
    val onBack: () -> Unit,
    val onSend: () -> Unit,
    val onClose: () -> Unit,
    /** The GitHub route, kept beside the inbox; null where the platform shows it its own way (the TV's QR code). */
    val onGithub: (() -> Unit)? = null,
    val onEmail: (() -> Unit)? = null,
    /** The pictures the viewer picked (a null is a file that could not be read), for the form's list. */
    val onAddShots: (List<Shot?>) -> Unit = {},
    /** Takes the picture at this place of the form's list away. */
    val onRemoveShot: (Int) -> Unit = {},
    /** Whether this build can send screenshots at all (an inbox that takes them). On a platform with no [shotKit] the form says where to send them from. */
    val shotsOffered: Boolean = false,
    /** The platform's picker and preview; null on a TV, which has no file picker. */
    val shotKit: ShotKit? = null,
)

/**
 * What a platform brings to screenshots on a report (T3): its file picker, and a small preview of a
 * picture it has re-encoded. The phone and the desktop supply one; the television does not (no file
 * picker), and says to send from the phone or the web instead.
 */
interface ShotKit {
    /**
     * Opens the picker for up to [max] pictures. [onPicked] gets each choice already re-encoded on this
     * device through the platform's own decoder (so EXIF and location are gone) and shrunk to fit
     * [FeedbackShots.MAX_BYTES], or null for a file that could not be read; an empty list when the
     * viewer cancelled. Called once, on the main thread.
     */
    fun pick(max: Int, onPicked: (List<Shot?>) -> Unit)

    /** A small picture of [shot] for the form, or null when it cannot be drawn. Called off the main thread. */
    fun preview(shot: Shot): ImageBitmap?
}

/** Test tags, for the focus and screenshot tests. */
object FeedbackTags {
    const val MESSAGE = "feedback-message"
    const val CONTACT = "feedback-contact"
    const val LOGS = "feedback-logs"
    const val SHOTS = "feedback-shots"
    const val SHOTS_ADD = "feedback-shots-add"
    const val SHOTS_TV = "feedback-shots-tv"
    fun shot(number: Int) = "feedback-shot-$number"
    fun shotRemove(number: Int) = "feedback-shot-remove-$number"
    const val CODE = "feedback-code"
    const val LOGS_CODE = "feedback-logs-code"
    fun kind(kind: FeedbackReport.Kind) = "feedback-kind-${kind.wire}"
}

/**
 * The one place the app draws the feedback window: it opens the process's sender ([FeedbackReports])
 * for [kind] with this device's [facts] and follows it. [onDone] runs once it is closed. [tvPanel]
 * draws it for a remote; left out, the dialog is used. Nothing is drawn without an inbox: the
 * caller shows the GitHub and e-mail routes instead ([FeedbackReports.available]).
 */
@Composable
fun FeedbackHost(
    kind: FeedbackReport.Kind,
    facts: Feedback.Facts,
    onDone: () -> Unit,
    onGithub: (() -> Unit)? = null,
    onEmail: (() -> Unit)? = null,
    tvPanel: (@Composable (State, Boolean, FeedbackActions) -> Unit)? = null,
    shotKit: ShotKit? = null,
) {
    val sender = FeedbackReports.sender ?: return
    val state by sender.state.collectAsState()
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(sender) {
        sender.open(Background.scope, kind, facts)
        opened = true
    }
    // The screen under it went away (a page closed, the window shut): what is typed is kept.
    DisposableEffect(sender) { onDispose { if (sender.state.value !is State.Idle) sender.close(Background.scope) } }
    // Closed (Close, Back, a tap beside it): the caller's flag goes too.
    LaunchedEffect(opened, state) { if (opened && state is State.Idle) onDone() }
    val actions = remember(sender, onGithub, onEmail, shotKit) {
        FeedbackActions(
            onEdit = sender::edit,
            onNext = { sender.review(Background.scope) },
            onBack = sender::back,
            onSend = { sender.send(Background.scope) },
            onClose = { sender.close(Background.scope) },
            onGithub = onGithub,
            onEmail = onEmail,
            onAddShots = sender::addShots,
            onRemoveShot = sender::removeShot,
            shotsOffered = sender.shotsAvailable,
            shotKit = shotKit.takeIf { sender.shotsAvailable },
        )
    }
    if (state is State.Idle || state is State.Opening) return
    if (tvPanel != null && !isTouch()) {
        tvPanel(state, sender.logsAvailable, actions)
    } else {
        FeedbackDialog(state, sender.logsAvailable, actions)
    }
}

/** The phone's and the desktop's window: [FeedbackBody] in the app's dialog, with each step's buttons. */
@Composable
fun FeedbackDialog(state: State, logsAvailable: Boolean, actions: FeedbackActions) {
    val s = LocalStrings.current
    val safe = remember { FocusRequester() }
    TmAlertDialog(
        // A tap beside it, or Back, closes: what is typed stays on this device.
        onDismissRequest = actions.onClose,
        title = { Text(feedbackHeading(s, state), maxLines = 2) },
        text = {
            Column(
                Modifier.heightIn(max = dialogBodyMax(BODY_MAX)).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FeedbackBody(state, logsAvailable, actions)
                if (state is State.Editing || state is State.Refused) OtherWays(actions)
            }
        },
        confirmButton = {
            when (state) {
                is State.Editing -> TextButton(onClick = actions.onNext) { Text(s.feedbackNext) }
                is State.Review -> TextButton(onClick = actions.onSend) { Text(s.feedbackSend) }
                is State.Queued -> TextButton(onClick = actions.onSend) { Text(s.commonTryAgain) }
                is State.Refused -> TextButton(onClick = actions.onBack) { Text(s.feedbackEdit) }
                is State.Sent -> TextButton(onClick = actions.onClose, modifier = Modifier.focusRequester(safe)) { Text(s.commonClose) }
                else -> Unit
            }
        },
        dismissButton = {
            when (state) {
                is State.Editing, is State.Refused -> TextButton(onClick = actions.onClose) { Text(s.commonClose) }
                is State.Review, is State.PreparingLogs ->
                    TextButton(onClick = actions.onBack, modifier = Modifier.focusRequester(safe)) { Text(s.commonBack) }
                is State.Sending -> TextButton(onClick = actions.onClose, modifier = Modifier.focusRequester(safe)) { Text(s.commonCancel) }
                is State.Queued -> Row {
                    TextButton(onClick = actions.onClose, modifier = Modifier.focusRequester(safe)) { Text(s.commonClose) }
                    TextButton(onClick = actions.onBack) { Text(s.feedbackEdit) }
                }
                else -> Unit
            }
        },
    )
    // The press that changes nothing is under the keyboard on every step but the form, where the
    // message field takes it: a stray Enter never sends.
    LaunchedEffect(state::class) {
        if (state is State.Editing) return@LaunchedEffect
        // A frame first: the step's buttons are placed in it, after the form's field has let go.
        withFrameNanos { }
        val _ = runCatching { safe.requestFocus() }
    }
}

/** GitHub and e-mail, kept as the ways round (a viewer who wants a public issue, or the inbox refusing). */
@Composable
private fun OtherWays(actions: FeedbackActions) {
    val s = LocalStrings.current
    if (actions.onGithub == null && actions.onEmail == null) return
    Text(s.feedbackOtherWays, style = MaterialTheme.typography.labelMedium, color = Tone.muted, modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        actions.onGithub?.let { TextButton(onClick = it) { Text(s.feedbackOpenGithub) } }
        actions.onEmail?.let { TextButton(onClick = it) { Text(s.feedbackEmail) } }
    }
}

/** The heading of each step. */
fun feedbackHeading(s: Strings, state: State): String = when (state) {
    is State.Editing -> if (state.draft.kind == FeedbackReport.Kind.Feature) s.feedbackFeatureTitle else s.feedbackTitle
    is State.PreparingLogs, is State.Review, is State.Sending -> s.feedbackReviewTitle
    is State.Sent -> s.feedbackSentTitle
    is State.Queued -> s.feedbackQueuedTitle
    is State.Refused -> s.feedbackRefusedTitle
    State.Idle, State.Opening -> s.feedbackTitle
}

/**
 * The words and the fields of each step, the same on every platform. The form's message field
 * takes the keyboard (or the remote) as it opens; on a television the arrows leave each field.
 */
@Composable
fun FeedbackBody(state: State, logsAvailable: Boolean, actions: FeedbackActions) {
    val s = LocalStrings.current
    when (state) {
        is State.Editing -> FeedbackFields(state, logsAvailable, actions)
        is State.PreparingLogs -> Busy(s.feedbackLogsPreparing)
        is State.Review -> {
            val report = state.report
            Text(s.feedbackReviewBody, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            TitleReportLine(s.feedbackKindLabel, if (report.kind == FeedbackReport.Kind.Feature) s.feedbackKindFeature else s.feedbackKindProblem)
            TitleReportLine(s.feedbackMessageLabel, report.message)
            TitleReportLine(s.feedbackContactLabel, report.contact ?: s.feedbackContactNone)
            TitleReportLine(s.feedbackAboutDevice, aboutLine(report.facts))
            TitleReportLine(s.feedbackLogsLabel, logsLine(s, state))
            if (state.shots.isNotEmpty()) {
                TitleReportLine(s.feedbackShotsLabel, s.feedbackShotsReview(state.shots.size))
                ShotRow(state.shots, actions.shotKit, onRemove = null)
            }
        }
        is State.Sending -> Busy(s.feedbackSending)
        is State.Sent -> {
            // Large, in a monospace face, so it can be read out from across the room; FB-7K3Q-M4XP fits a phone.
            val clipboard = LocalClipboardManager.current
            Text(
                state.code,
                // no-press: a code to copy, shown as text
                modifier = Modifier.fillMaxWidth().clickable { clipboard.setText(AnnotatedString(state.code)) }.testTag(FeedbackTags.CODE),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 34.sp, // size-ok: a code read across the room
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                ),
                color = Tone.accent,
            )
            state.logsCode?.let { logsCode ->
                Text(
                    logsCode,
                    // no-press: a code to copy, shown as text
                    modifier = Modifier.fillMaxWidth().clickable { clipboard.setText(AnnotatedString(logsCode)) }.testTag(FeedbackTags.LOGS_CODE),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        textAlign = TextAlign.Center,
                    ),
                    color = Tone.accent,
                )
            }
            Text(s.feedbackSentBody(FeedbackUpload.KEEP_DAYS), style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            if (state.logsMissed) Text(s.feedbackSentLogsMissed, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
            if (state.shotsMissed > 0) Text(s.feedbackShotsSentMissed(state.shotsMissed), style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
        }
        is State.Queued -> Text(
            when {
                // The words are in already: only the pictures wait.
                state.draft.filed != null -> s.feedbackShotsQueued
                state.waitSeconds > 0 -> s.feedbackQueuedSlow
                else -> s.feedbackQueuedBody
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        is State.Refused -> Text(s.feedbackRefusedBody(state.status), style = MaterialTheme.typography.bodyMedium)
        State.Idle, State.Opening -> Unit
    }
}

@Composable
private fun FeedbackFields(state: State.Editing, logsAvailable: Boolean, actions: FeedbackActions) {
    val s = LocalStrings.current
    val draft = state.draft
    val message = remember { FocusRequester() }
    val messageTyping = rememberTvFieldState()
    val contactTyping = rememberTvFieldState()
    Text(s.feedbackFormBody, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
    TabSwitch(
        choices = FeedbackReport.Kind.entries,
        selected = draft.kind,
        title = { if (it == FeedbackReport.Kind.Problem) s.feedbackKindProblem else s.feedbackKindFeature },
        tag = { FeedbackTags.kind(it) },
        onPick = { kind -> actions.onEdit { it.copy(kind = kind) } },
    )
    val problem = state.problem
    val count = FeedbackReport.cleanMessage(draft.message).length
    OutlinedTextField(
        value = draft.message,
        readOnly = !messageTyping.typing,
        onValueChange = { text -> actions.onEdit { it.copy(message = text.take(FeedbackReport.MAX_MESSAGE * 2)) } },
        modifier = Modifier.fillMaxWidth().focusRequester(message).tvField(messageTyping).testTag(FeedbackTags.MESSAGE),
        label = { Text(if (draft.kind == FeedbackReport.Kind.Feature) s.feedbackMessageFeature else s.feedbackMessageProblem) },
        minLines = 4,
        maxLines = 10,
        isError = problem == FeedbackReport.Problem.Empty || problem == FeedbackReport.Problem.TooLong || count > FeedbackReport.MAX_MESSAGE,
        supportingText = {
            Text(
                when {
                    problem == FeedbackReport.Problem.Empty -> s.feedbackMessageEmpty
                    count > FeedbackReport.MAX_MESSAGE -> s.feedbackMessageTooLong(count, FeedbackReport.MAX_MESSAGE)
                    else -> s.feedbackMessageCount(count, FeedbackReport.MAX_MESSAGE)
                },
            )
        },
        // On a television the field takes the remote, not the screen: the keyboard comes up on OK.
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
    val contactLong = FeedbackReport.cleanLine(draft.contact).length > FeedbackReport.MAX_CONTACT
    OutlinedTextField(
        value = draft.contact,
        readOnly = !contactTyping.typing,
        onValueChange = { text -> actions.onEdit { it.copy(contact = text.take(FeedbackReport.MAX_CONTACT * 2)) } },
        modifier = Modifier.fillMaxWidth().tvField(contactTyping).testTag(FeedbackTags.CONTACT),
        label = { Text(s.feedbackContactLabel) },
        singleLine = true,
        isError = contactLong,
        supportingText = { Text(if (contactLong) s.feedbackContactTooLong(FeedbackReport.MAX_CONTACT) else s.feedbackContactHint) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
        keyboardActions = tvFieldActions(contactTyping),
    )
    if (logsAvailable) {
        Column(Modifier.testTag(FeedbackTags.LOGS)) {
            TitleTick(s.feedbackLogsTick, draft.includeLogs) { on -> actions.onEdit { it.copy(includeLogs = on) } }
            Text(s.feedbackLogsDetail, style = MaterialTheme.typography.bodySmall, color = Tone.muted, modifier = Modifier.padding(start = 32.dp))
        }
    }
    if (actions.shotsOffered) ShotsSection(state, actions)
    // The message field takes the keyboard or the remote as the form opens.
    LaunchedEffect(Unit) { val _ = runCatching { message.requestFocus() } }
}

/**
 * "Screenshots" on the form: up to [FeedbackShots.MAX_COUNT] pictures, each shown as it will be sent
 * with a remove button, and the button that opens the platform's picker. A television has no file
 * picker, so it only says to send the report from the phone or the web.
 */
@Composable
private fun ShotsSection(state: State.Editing, actions: FeedbackActions) {
    val s = LocalStrings.current
    val kit = actions.shotKit
    var preparing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag(FeedbackTags.SHOTS), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            s.feedbackShotsLabel,
            style = MaterialTheme.typography.titleSmall,
            color = Tone.text,
            modifier = Modifier.padding(top = 4.dp).semantics { heading() },
        )
        if (kit == null) {
            Text(s.feedbackShotsTv, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.testTag(FeedbackTags.SHOTS_TV))
            return@Column
        }
        Text(
            s.feedbackShotsDetail(FeedbackShots.MAX_COUNT, MediaText.formatSize(FeedbackShots.MAX_BYTES.toLong())),
            style = MaterialTheme.typography.bodySmall,
            color = Tone.muted,
        )
        ShotRow(state.shots, kit, onRemove = actions.onRemoveShot)
        if (preparing) {
            Busy(s.feedbackShotsPreparing)
        } else {
            TextButton(
                onClick = {
                    preparing = true
                    kit.pick(FeedbackShots.MAX_COUNT - state.shots.size) { picked ->
                        preparing = false
                        if (picked.isNotEmpty()) actions.onAddShots(picked)
                    }
                },
                enabled = state.shots.size < FeedbackShots.MAX_COUNT,
                modifier = Modifier.testTag(FeedbackTags.SHOTS_ADD),
            ) { Text(s.feedbackShotsAdd) }
        }
        when (state.shotNote) {
            FeedbackSender.ShotNote.Unreadable -> Text(s.feedbackShotsUnreadable, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            FeedbackSender.ShotNote.TooLarge -> Text(s.feedbackShotsTooLarge, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            FeedbackSender.ShotNote.TooMany -> Text(s.feedbackShotsTooMany(FeedbackShots.MAX_COUNT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            null -> Unit
        }
    }
}

/** The pictures side by side, each numbered for a screen reader; with [onRemove] each has its remove button. */
@Composable
private fun ShotRow(shots: List<Shot>, kit: ShotKit?, onRemove: ((Int) -> Unit)?) {
    if (shots.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shots.forEachIndexed { index, shot ->
            ShotThumb(shot, index + 1, shots.size, kit, onRemove?.let { remove -> { remove(index) } })
        }
    }
}

@Composable
private fun ShotThumb(shot: Shot, number: Int, total: Int, kit: ShotKit?, onRemove: (() -> Unit)?) {
    val s = LocalStrings.current
    val preview by produceState<ImageBitmap?>(initialValue = null, shot, kit) {
        value = withContext(Dispatchers.Default) { runCatching { kit?.preview(shot) }.getOrNull() }
    }
    Box(Modifier.size(SHOT_SIZE)) {
        val bitmap = preview
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(Corner.Medium))
                .background(Tone.surfaceHigh)
                .semantics { contentDescription = s.feedbackShotsPreview(number, total) }
                .testTag(FeedbackTags.shot(number)),
        ) {
            if (bitmap != null) Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (onRemove != null) {
            ClearButton(
                label = s.feedbackShotsRemove(number, total),
                onClick = onRemove,
                modifier = Modifier.align(Alignment.TopEnd).testTag(FeedbackTags.shotRemove(number)),
                target = 44.dp,
                disc = 26.dp,
            )
        }
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IndeterminateSpinner(modifier = Modifier.width(24.dp), strokeWidth = 3.dp, color = Tone.accent)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** "Android TV or Google TV, Mi Box S, Android 9, version 1.40.0, app language en": the facts as sent. */
fun aboutLine(facts: Feedback.Facts): String = listOf(
    facts.platform.option,
    facts.device,
    facts.version.takeIf { it.isNotBlank() }?.let { "TMPlayer $it" }.orEmpty(),
    facts.language,
).filter { it.isNotBlank() }.joinToString(", ")

private fun logsLine(s: Strings, state: State.Review): String {
    val sent = state.draft.logsCode
    val logs = state.logs
    return when {
        !state.draft.includeLogs -> s.feedbackLogsNone
        sent != null -> sent
        logs == null -> s.feedbackLogsFailed
        else -> s.feedbackLogsSize(MediaText.formatSize(logs.bytes.toLong()))
    }
}

private val BODY_MAX = 460.dp
private val SHOT_SIZE = 84.dp
