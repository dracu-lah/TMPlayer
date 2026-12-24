package com.tmplayer.data

import com.tmplayer.platform.Background
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Where the one [FeedbackDraft] lives: the settings on a device, a variable in a test. */
interface FeedbackDraftStore {
    suspend fun read(): FeedbackDraft?
    suspend fun write(draft: FeedbackDraft?)
}

/** A [FeedbackDraftStore] in memory, for tests. */
class MemoryFeedbackDraft(var draft: FeedbackDraft? = null) : FeedbackDraftStore {
    override suspend fun read(): FeedbackDraft? = draft
    override suspend fun write(draft: FeedbackDraft?) {
        this.draft = draft
    }
}

/** The log report a viewer may add to their feedback, built on the device and shown by its size before anything goes. */
class LogsPreview(val text: String) {
    val bytes: Int = text.encodeToByteArray().size
}

/**
 * The steps behind "Report a problem" and "Request a feature" (HX64), apart from the screen so a
 * test can walk them. Nothing goes until the viewer has seen the confirm step and pressed Send.
 *
 *  - [State.Editing]: the form. What is typed is kept on this device a moment after each change
 *    (one short wait, nothing left running when idle) and again on leaving, so a closed window
 *    or a killed app loses nothing.
 *  - [State.Review]: exactly what would be sent ([State.Review.report]) and, when "Add my logs" is
 *    ticked, the log report's size. Back returns to the form; Send sends.
 *  - [State.Sending], then [State.Sent] with the code, [State.Queued] when there is no connection,
 *    the inbox's limit or the inbox failing (kept, with Try again, and tried once a minute after the
 *    next start), or [State.Refused] when the inbox will never take it (the draft stays to edit).
 *
 * Send is taken once: a second press while sending does nothing, and every try of one draft
 * carries its id, so the inbox files it once. Editing a draft after a try draws a new id, so the
 * changed words are never taken for the old ones.
 */
class FeedbackSender(
    private val store: FeedbackDraftStore,
    private val upload: suspend (String) -> TitleUpload.Outcome,
    /** Sends a log report, or null where this build cannot (then "Add my logs" is not offered). */
    private val uploadLogs: (suspend (String) -> LogUpload.Outcome)? = null,
    /** Sends screenshot number `n` (1 to 3) of the draft with this id, or null where this build cannot (then none are offered). */
    private val uploadShot: (suspend (id: String, n: Int, shot: Shot) -> TitleUpload.Outcome)? = null,
    /** Keeps the screenshots of the draft on the device, null where there is no folder to write to (then none are offered). */
    private val shotStore: FeedbackShotStore? = null,
) {

    /** Why the last pick did not add everything, said under the pictures. */
    enum class ShotNote { Unreadable, TooLarge, TooMany }

    sealed interface State {
        data object Idle : State

        /** The stored draft is being read. */
        data object Opening : State

        data class Editing(
            val draft: FeedbackDraft,
            val facts: Feedback.Facts,
            val problem: FeedbackReport.Problem? = null,
            /** The screenshots attached so far (at most [FeedbackShots.MAX_COUNT]), as they will be sent. */
            val shots: List<Shot> = emptyList(),
            val shotNote: ShotNote? = null,
        ) : State

        /** The log report is being put together, before the review. */
        data class PreparingLogs(val draft: FeedbackDraft, val facts: Feedback.Facts) : State

        data class Review(
            val draft: FeedbackDraft,
            val facts: Feedback.Facts,
            val report: FeedbackReport,
            val logs: LogsPreview?,
            /** The screenshots that go after the report, shown with it. */
            val shots: List<Shot> = emptyList(),
        ) : State

        data class Sending(val draft: FeedbackDraft, val facts: Feedback.Facts) : State

        /**
         * Filed: say [code]. [logsCode] is the log report's, when one went; [logsMissed] when it was wanted
         * and could not go. [shotsSent] screenshots were taken, [shotsMissed] were refused (an inbox that
         * does not know them yet, a picture it would not take): the words went either way.
         */
        data class Sent(
            val code: String,
            val logsCode: String?,
            val logsMissed: Boolean = false,
            val shotsSent: Int = 0,
            val shotsMissed: Int = 0,
        ) : State

        /** Kept on this device for later; [waitSeconds] above 0 when it was the inbox's limit. */
        data class Queued(val draft: FeedbackDraft, val facts: Feedback.Facts, val logs: LogsPreview?, val waitSeconds: Int = 0) : State

        /** The inbox refused it ([status]); the draft is kept so it can be changed. */
        data class Refused(val draft: FeedbackDraft, val facts: Feedback.Facts, val status: Int) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** Whether "Add my logs" can be offered at all. */
    val logsAvailable: Boolean get() = uploadLogs != null && buildLogs != null

    /** Whether screenshots can be attached at all: an inbox that takes them and a folder to keep them in. */
    val shotsAvailable: Boolean get() = uploadShot != null && shotStore != null

    /** The screenshots of the draft being written, the same list the steps show. */
    private var shots: List<Shot> = emptyList()

    private var job: Job? = null

    /** The one short wait before typing is kept; replaced by each change, done once it has written. */
    private var saveJob: Job? = null

    /** The scope the window was opened in, for keeping what is typed. */
    private var saveScope: CoroutineScope? = null

    /**
     * Opens the form for [kind], over the stored draft when there is one (its kind is changed to
     * [kind] only while nothing is typed in it). A draft waiting to go opens on its queued step.
     */
    fun open(scope: CoroutineScope, kind: FeedbackReport.Kind, facts: Feedback.Facts) {
        if (_state.value !is State.Idle) return
        _state.value = State.Opening
        saveScope = scope
        job = scope.launch {
            flushedCode?.let { done ->
                flushedCode = null
                if (_state.value is State.Opening) _state.value = State.Sent(done.code, done.logsCode)
                return@launch
            }
            val stored = runCatchingCancellable { store.read() }.getOrNull()
            val draft = when {
                stored == null -> FeedbackDraft(kind = kind)
                stored.message.isBlank() && stored.pending == null -> stored.copy(kind = kind)
                else -> stored
            }.let { if (!logsAvailable) it.copy(includeLogs = false) else it }
            shots = if (shotsAvailable) runCatchingCancellable { shotStore?.read(draft.id) }.getOrNull().orEmpty().take(FeedbackShots.MAX_COUNT) else emptyList()
            if (_state.value !is State.Opening) return@launch
            _state.value = if (draft.pending != null || draft.filed != null) State.Queued(draft, facts, logs = null) else State.Editing(draft, facts, shots = shots)
        }
    }

    /**
     * The form changed. A changed draft that was tried before is a new one, with a new id. Logs
     * unticked take their code with them, so nothing of them goes. Kept on this device after
     * [SAVE_DELAY_MS] of quiet.
     */
    fun edit(change: (FeedbackDraft) -> FeedbackDraft) {
        val now = _state.value as? State.Editing ?: return
        val next = change(now.draft)
            .let { if (!logsAvailable) it.copy(includeLogs = false) else it }
            .let { if (!it.includeLogs) it.copy(logsCode = null) else it }
        val changed = next.kind != now.draft.kind || next.message != now.draft.message ||
            next.contact != now.draft.contact || next.includeLogs != now.draft.includeLogs
        val fresh = if (changed && (now.draft.pending != null || now.draft.filed != null)) next.fresh() else next
        _state.value = now.copy(draft = fresh, problem = now.problem?.let { FeedbackReport.problem(fresh.message, fresh.contact) }, shotNote = null)
        if (fresh != now.draft) saveSoon()
    }

    private fun saveSoon() {
        val scope = saveScope ?: return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SAVE_DELAY_MS)
            val editing = _state.value as? State.Editing ?: return@launch
            keep(editing.draft)
        }
    }

    /** A draft changed after a try is a new one: a new id, and nothing of the old try (its report, its pictures sent) carries over. */
    private fun FeedbackDraft.fresh(): FeedbackDraft =
        copy(id = FeedbackReport.newId(), pending = null, filed = null, shotsDone = 0, shotsMissed = 0)

    /** Writes the draft and its screenshots; a blank draft leaves nothing of either. */
    private suspend fun keep(draft: FeedbackDraft) {
        val _ = runCatchingCancellable { store.write(if (draft.isBlank) null else draft) }.logFailure("FeedbackSender", "store.write")
        val pictures = shotStore ?: return
        val _ = runCatchingCancellable { if (draft.isBlank || shots.isEmpty()) pictures.clear() else pictures.write(draft.id, shots) }
    }

    /** What the viewer picked, in order: a null is a file that could not be read. Over three, or not a safe picture, is said under them. */
    fun addShots(picked: List<Shot?>) {
        val now = _state.value as? State.Editing ?: return
        if (!shotsAvailable) return
        var list = shots
        var note: ShotNote? = null
        for (item in picked) {
            when {
                item == null -> note = ShotNote.Unreadable
                FeedbackShots.check(item.bytes) == FeedbackShots.Refusal.TooLarge -> note = ShotNote.TooLarge
                FeedbackShots.check(item.bytes) != null -> note = ShotNote.Unreadable
                list.any { it == item } -> Unit
                list.size >= FeedbackShots.MAX_COUNT -> note = ShotNote.TooMany
                else -> list = list + item
            }
        }
        changeShots(now, list, note)
    }

    /** The picture at [index] of the form's list is taken away. */
    fun removeShot(index: Int) {
        val now = _state.value as? State.Editing ?: return
        if (index !in shots.indices) return
        changeShots(now, shots.filterIndexed { i, _ -> i != index }, null)
    }

    private fun changeShots(now: State.Editing, list: List<Shot>, note: ShotNote?) {
        if (list == shots && note == now.shotNote) return
        val changed = list != shots
        // Pictures changed after a try: a new draft, like changed words.
        val draft = if (changed && (now.draft.pending != null || now.draft.filed != null)) now.draft.fresh() else now.draft
        shots = list
        _state.value = now.copy(draft = draft, shots = list, shotNote = note)
        if (changed) saveSoon()
    }

    private fun stopSaving() {
        saveJob?.cancel()
        saveJob = null
    }

    /** From the form to the confirm step; the form says what is wrong when it cannot go. */
    fun review(scope: CoroutineScope) {
        val now = _state.value as? State.Editing ?: return
        val problem = FeedbackReport.problem(now.draft.message, now.draft.contact)
        if (problem != null) {
            _state.value = now.copy(problem = problem)
            return
        }
        stopSaving()
        persist(scope, now.draft)
        val logs = if (uploadLogs != null) buildLogs else null
        if (!now.draft.includeLogs || now.draft.logsCode != null || logs == null) {
            toReview(now.draft, now.facts, null)
            return
        }
        _state.value = State.PreparingLogs(now.draft, now.facts)
        job = scope.launch {
            val text = try {
                withTimeoutOrNull(WORK_TIMEOUT_MS) { logs() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Logger.w(TAG, "Logs not built", e)
                null
            }
            val still = _state.value as? State.PreparingLogs ?: return@launch
            // No log could be built: the review says so, and the report goes without one.
            toReview(still.draft, still.facts, text?.let { LogsPreview(it) })
        }
    }

    /** Puts the log report together on this platform, set by [FeedbackReports.install]; null offers no logs. */
    var buildLogs: (suspend () -> String?)? = null

    private fun toReview(draft: FeedbackDraft, facts: Feedback.Facts, logs: LogsPreview?) {
        val report = FeedbackReport.of(draft.id, draft.kind, draft.message, draft.contact, draft.logsToSend, facts, shots.size)
        _state.value = if (report == null) {
            State.Editing(draft, facts, FeedbackReport.problem(draft.message, draft.contact) ?: FeedbackReport.Problem.Empty, shots)
        } else {
            State.Review(draft, facts, report, logs, shots)
        }
    }

    /** From the confirm step (or a queued or refused one) back to the form. */
    fun back() {
        _state.value = when (val now = _state.value) {
            is State.Review -> State.Editing(now.draft, now.facts, shots = shots)
            is State.Queued -> State.Editing(now.draft, now.facts, shots = shots)
            is State.Refused -> State.Editing(now.draft, now.facts, shots = shots)
            is State.PreparingLogs -> {
                job?.cancel()
                State.Editing(now.draft, now.facts, shots = shots)
            }
            else -> return
        }
    }

    /** Sends what the confirm step showed. Taken once: a second press while it sends does nothing. */
    fun send(scope: CoroutineScope) {
        val (draft, facts, logs) = when (val now = _state.value) {
            is State.Review -> Triple(now.draft, now.facts, now.logs)
            is State.Queued -> Triple(now.draft, now.facts, now.logs)
            else -> return
        }
        // A queued draft from an earlier run that wanted logs has none built yet: back to the review, which builds and shows them.
        if (draft.includeLogs && draft.logsCode == null && logs == null && draft.pending != null && buildLogs != null && uploadLogs != null) {
            _state.value = State.Editing(draft, facts, shots = shots)
            review(scope)
            return
        }
        _state.value = State.Sending(draft, facts)
        job = scope.launch { run(draft, facts, logs) }
    }

    private suspend fun run(start: FeedbackDraft, facts: Feedback.Facts, logs: LogsPreview?) {
        var draft = start
        var logsMissed = false
        val sendLogs = uploadLogs
        if (draft.filed != null) {
            // The report is in the inbox already: only its screenshots are left, and the logs are not sent again.
            logsMissed = draft.includeLogs && draft.logsCode == null
        } else if (draft.includeLogs && draft.logsCode == null && logs != null && sendLogs != null) {
            when (val got = guardedLogs { sendLogs(logs.text) }) {
                is LogUpload.Outcome.Sent -> {
                    // Kept the moment it exists: a cancel or a kill from here never sends the logs twice.
                    draft = draft.copy(logsCode = got.code)
                    val _ = runCatchingCancellable { store.write(draft) }.logFailure("FeedbackSender", "store.write")
                    if (_state.value is State.Sending) _state.value = State.Sending(draft, facts)
                }
                is LogUpload.Outcome.SlowDown -> return queue(draft, facts, logs, got.retryAfterSeconds)
                LogUpload.Outcome.NoConnection -> return queue(draft, facts, logs, 0)
                // The inbox will not take this log: the words still go, and the result says the logs did not.
                is LogUpload.Outcome.Failed -> if (got.status in 500..599 || got.status == 0) return queue(draft, facts, logs, 0) else logsMissed = true
            }
        } else if (draft.includeLogs && draft.logsCode == null) {
            logsMissed = true
        }
        var code = draft.filed
        if (code == null) {
            val report = FeedbackReport.of(draft.id, draft.kind, draft.message, draft.contact, draft.logsToSend, facts, shots.size)
            if (report == null) {
                _state.value = State.Editing(draft, facts, FeedbackReport.problem(draft.message, draft.contact) ?: FeedbackReport.Problem.Empty, shots)
                return
            }
            // Kept before it goes: the app killed while sending sends it at the next start, under the same id.
            draft = draft.copy(pending = report.toJson())
            keep(draft)
            // The window's step holds it too, so a Cancel now keeps it queued rather than writing it back without.
            if (_state.value is State.Sending) _state.value = State.Sending(draft, facts)
            val outcome = guardedUpload { upload(report.toJson()) }
            when {
                outcome is TitleUpload.Outcome.Sent -> code = outcome.code
                // No status at all (a redirect not followed, a captive portal): the line, not the report.
                TitleUpload.worthRetrying(outcome) || (outcome as? TitleUpload.Outcome.Failed)?.status == 0 -> return queue(draft, facts, logs, (outcome as? TitleUpload.Outcome.SlowDown)?.retryAfterSeconds ?: 0)
                else -> {
                    val status = (outcome as? TitleUpload.Outcome.Failed)?.status ?: 0
                    val kept = draft.copy(pending = null)
                    val _ = runCatchingCancellable { store.write(kept) }.logFailure("FeedbackSender", "store.write")
                    _state.value = State.Refused(kept, facts, status)
                    return
                }
            }
            // Filed: what is left is only its screenshots, which never send the words again.
            draft = draft.copy(pending = null, filed = code)
            if (shots.isNotEmpty()) {
                val _ = runCatchingCancellable { store.write(draft) }.logFailure("FeedbackSender", "store.write")
                if (_state.value is State.Sending) _state.value = State.Sending(draft, facts)
            }
        }
        val list = shots
        when (val got = sendShots(draft, list) { next -> progress(next, facts) }) {
            is ShotsRun.Wait -> return queue(got.draft, facts, logs, got.seconds)
            is ShotsRun.Done -> {
                finish()
                _state.value = State.Sent(code, draft.logsToSend, logsMissed, shotsSent = list.size - got.draft.shotsMissed, shotsMissed = got.draft.shotsMissed)
            }
        }
    }

    /** Keeps what the screenshots have come to, in the store and in the step, so a cancel or a kill from here sends only the rest. */
    private suspend fun progress(draft: FeedbackDraft, facts: Feedback.Facts) {
        val _ = runCatchingCancellable { store.write(draft) }.logFailure("FeedbackSender", "store.write")
        if (_state.value is State.Sending) _state.value = State.Sending(draft, facts)
    }

    private sealed interface ShotsRun {
        data class Done(val draft: FeedbackDraft) : ShotsRun
        data class Wait(val draft: FeedbackDraft, val seconds: Int) : ShotsRun
    }

    /**
     * Sends the screenshots of a filed [start] from the first the inbox has not taken, one request each,
     * in order. A line that is down or a limit stops and waits (the report stays filed, the rest goes
     * on the next try); a picture the inbox will never take (an inbox that does not know the route, a
     * refusal) is counted as missed and the rest go on.
     */
    private suspend fun sendShots(start: FeedbackDraft, list: List<Shot>, onProgress: suspend (FeedbackDraft) -> Unit): ShotsRun {
        var draft = start
        val send = uploadShot
        var index = draft.shotsDone
        while (index < list.size) {
            val shot = list[index]
            val outcome = if (send == null) TitleUpload.Outcome.Failed(404) else send(draft.id, index + 1, shot)
            when {
                outcome is TitleUpload.Outcome.Sent -> Unit
                TitleUpload.worthRetrying(outcome) || (outcome as? TitleUpload.Outcome.Failed)?.status == 0 ->
                    return ShotsRun.Wait(draft, (outcome as? TitleUpload.Outcome.SlowDown)?.retryAfterSeconds ?: 0)
                else -> draft = draft.copy(shotsMissed = draft.shotsMissed + 1)
            }
            index++
            draft = draft.copy(shotsDone = index)
            onProgress(draft)
        }
        return ShotsRun.Done(draft)
    }

    /** Everything of a sent report leaves the device: the draft, its pictures and the list in memory. */
    private suspend fun finish() {
        shots = emptyList()
        val _ = runCatchingCancellable { store.write(null) }.logFailure("FeedbackSender", "store.write")
        val _ = runCatching { shotStore?.clear() }
    }

    private suspend fun queue(draft: FeedbackDraft, facts: Feedback.Facts, logs: LogsPreview?, wait: Int) {
        // A filed report is never queued again: only its pictures wait.
        val kept = if (draft.pending == null && draft.filed == null) {
            draft.copy(pending = FeedbackReport.of(draft.id, draft.kind, draft.message, draft.contact, draft.logsToSend, facts, shots.size)?.toJson())
        } else {
            draft
        }
        keep(kept)
        _state.value = State.Queued(kept, facts, logs, wait)
    }

    /**
     * Closes the window. What is typed stays on this device. A send in flight is cancelled: once
     * its report was put together it stays queued (it opens on Kept for later, and goes at the
     * next start), and a log report already sent keeps its code. A sent report leaves nothing.
     */
    fun close(scope: CoroutineScope) {
        val now = _state.value
        job?.cancel()
        job = null
        stopSaving()
        _state.value = State.Idle
        val keep = when (now) {
            is State.Editing -> now.draft
            is State.Review -> now.draft
            is State.PreparingLogs -> now.draft
            is State.Sending -> now.draft
            is State.Queued -> now.draft
            is State.Refused -> now.draft
            else -> return
        }
        persist(scope, keep)
    }

    /** Throws the draft away: the form starts empty next time. */
    fun discard(scope: CoroutineScope) {
        job?.cancel()
        job = null
        stopSaving()
        _state.value = State.Idle
        scope.launch { finish() }
    }

    private fun persist(scope: CoroutineScope, draft: FeedbackDraft) {
        scope.launch { keep(draft) }
    }

    /**
     * Sends a report that was confirmed and is waiting ([FeedbackDraft.pending]), once, with no
     * window: the line was down when the viewer pressed Send. One with logs still to send waits
     * for the viewer, who sees them again first. Never while the window is open.
     */
    suspend fun flush() {
        if (_state.value !is State.Idle) return
        val draft = runCatchingCancellable { store.read() }.getOrNull() ?: return
        if (draft.includeLogs && draft.logsCode == null && draft.filed == null) return
        var current = draft
        if (current.filed == null) {
            val pending = current.pending ?: return
            val outcome = guardedUpload { upload(pending) }
            if (outcome !is TitleUpload.Outcome.Sent) return
            current = current.copy(pending = null, filed = outcome.code)
        }
        // The pictures that were announced, from the folder: whatever of them is still there goes, the rest is counted missed by the inbox's file only.
        val list = if (shotsAvailable) runCatchingCancellable { shotStore?.read(current.id) }.getOrNull().orEmpty() else emptyList()
        if (list.isNotEmpty()) {
            if (_state.value !is State.Idle) return
            val _ = runCatchingCancellable { store.write(current) }.logFailure("FeedbackSender", "store.write")
            val got = sendShots(current, list) { next -> if (_state.value is State.Idle) { val _ = runCatchingCancellable { store.write(next) }.logFailure("FeedbackSender", "store.write") } }
            if (got is ShotsRun.Wait) return
        }
        if (_state.value is State.Idle) {
            // Shown the next time the window opens, so a report filed with no window is never lost to the viewer.
            flushedCode = current.filed?.let { FlushedCode(it, current.logsToSend) }
            finish()
        }
    }

    private class FlushedCode(val code: String, val logsCode: String?)

    /** The code of a queued report that [flush] filed, until the window shows it once. */
    private var flushedCode: FlushedCode? = null

    private suspend fun guardedUpload(block: suspend () -> TitleUpload.Outcome): TitleUpload.Outcome = try {
        withTimeoutOrNull(WORK_TIMEOUT_MS) { block() } ?: TitleUpload.Outcome.NoConnection
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Logger.w(TAG, "Upload failed", e)
        TitleUpload.Outcome.NoConnection
    }

    private suspend fun guardedLogs(block: suspend () -> LogUpload.Outcome): LogUpload.Outcome = try {
        withTimeoutOrNull(WORK_TIMEOUT_MS) { block() } ?: LogUpload.Outcome.NoConnection
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Logger.w(TAG, "Log upload failed", e)
        LogUpload.Outcome.NoConnection
    }

    companion object {
        private const val TAG = "FeedbackSender"

        /** How long typing rests before it is kept on the device. */
        const val SAVE_DELAY_MS = 1_500L

        /** The longest the logs or one upload may take before the report is kept for later. */
        const val WORK_TIMEOUT_MS = 20_000L
    }
}

/**
 * The one [FeedbackSender] a process has. A build with no inbox address (forks, CI) has none, so
 * [available] is false and "Report a problem" keeps only its GitHub and e-mail routes.
 */
object FeedbackReports {

    @Volatile
    var sender: FeedbackSender? = null
        private set

    private const val FLUSH_DELAY_MS = 60_000L

    /**
     * Starts the process's sender over [store] and the build's [address]. [buildLogs] puts the log
     * report together on this platform (null: "Add my logs" is not offered). Safe to call again.
     */
    fun install(
        store: FeedbackDraftStore,
        address: String?,
        buildLogs: (suspend () -> String?)? = null,
        /** Where the pictures of a draft are kept; null (a platform with no picker, or no folder) offers no screenshots. */
        shotStore: FeedbackShotStore? = null,
    ) {
        val url = LogUpload.feedbackUrl(address)
        val reportUrl = address?.trim()
        sender = url?.let { target ->
            FeedbackSender(
                store = store,
                upload = { text -> LogUploader.sendFeedback(target, text) },
                uploadLogs = if (buildLogs != null && reportUrl != null) ({ text -> LogUploader.send(reportUrl, text) }) else null,
                uploadShot = if (shotStore != null) ({ id, n, shot ->
                    val to = LogUpload.feedbackShotUrl(address, id, n)
                    if (to == null) TitleUpload.Outcome.Failed(400) else LogUploader.sendFeedbackShot(to, shot)
                }) else null,
                shotStore = shotStore,
            ).also { it.buildLogs = buildLogs }
        }
    }

    val available: Boolean get() = sender != null

    /** Tries a report waiting for a connection once, a minute after start, and never on its own again. */
    fun flushSoon() {
        val current = sender ?: return
        Background.scope.launch {
            delay(FLUSH_DELAY_MS)
            val _ = runCatchingCancellable { current.flush() }
        }
    }
}
