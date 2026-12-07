package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * What the last sync of resume on other devices came to ([ResumeSync]), kept in the settings for
 * the Settings row: a kind, when, how many entries came in, how many a cap left out, and the
 * failure's own words. Stored as one line; a line this build cannot read is no status at all.
 */
data class SyncStatus(
    val kind: Kind,
    val at: Long,
    val received: Int = 0,
    val dropped: Int = 0,
    val detail: String = "",
    /**
     * How many runs in a row ended [Kind.Failed], this one included (WP-97, WP-100): the count
     * behind the wait before the next try ([SyncRetry]) and the corner's line ([SyncStreak]). 0
     * after a run that went through.
     */
    val failures: Int = 0,
    /**
     * When this device tries again by itself (T11): after a failure the back off ([SyncRetry]),
     * after no connection or a file not confirmed yet a few minutes. 0 for no timed try.
     */
    val retryAt: Long = 0,
    /** Until when Telegram asked to wait (a flood wait the run met): nothing runs by itself before. 0 for none. */
    val floodUntil: Long = 0,
    /**
     * What failed, for the logs only and never shown: the step and the error code, scrubbed of
     * names, paths and ids ([SyncRetry.scrub]). Kept so a report sent days later still says why.
     */
    val cause: String = "",
) {
    enum class Kind(val code: String) {
        Done("done"),
        NoConnection("offline"),
        WaitingForUnmetered("metered"),

        /** A new file was sent and Telegram has not confirmed it yet: not sent again until it does. */
        WaitingForFile("pending"),
        Failed("failed"),

        /** The file in Saved Messages could not be read: this device's lists kept, nothing written. */
        Unreadable("unreadable"),
        TooNew("newer"),
        OtherAccount("account"),

        /**
         * This device's lists and the file differ on the main things (HX96): nothing was taken in or
         * written, and the viewer is asked which to keep ([SyncConflict]).
         */
        Choose("choose"),
        ;

        companion object {
            fun ofCode(code: String?): Kind? = entries.firstOrNull { it.code == code }
        }
    }

    fun encode(): String = listOf(
        kind.code,
        at.toString(),
        received.toString(),
        dropped.toString(),
        detail.replace(SEP, ' ').replace('\n', ' ').take(DETAIL_MAX),
        // Last, so a build that does not know them still reads the ones before.
        failures.coerceIn(0, SyncStreak.COUNT_MAX).toString(),
        retryAt.coerceAtLeast(0L).toString(),
        floodUntil.coerceAtLeast(0L).toString(),
        SyncRetry.scrub(cause.replace(SEP, ' ')),
    ).joinToString(SEP.toString())

    companion object {
        private const val SEP = '\u001F'
        private const val DETAIL_MAX = 200

        fun decode(text: String?): SyncStatus? {
            if (text.isNullOrEmpty()) return null
            val parts = text.split(SEP)
            if (parts.size < 4) return null
            val at = parts[1].toLongOrNull() ?: return null
            // A stored time is held to what a run at [at] could have set: a garbage line never holds the sync for long.
            fun until(part: String?, most: Long): Long {
                val value = part?.toLongOrNull() ?: return 0L
                if (value <= 0L || at <= 0L) return 0L
                return value.coerceAtMost(at + most)
            }
            return SyncStatus(
                kind = Kind.ofCode(parts[0]) ?: return null,
                at = at,
                received = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                dropped = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                detail = parts.getOrNull(4).orEmpty().take(DETAIL_MAX),
                failures = parts.getOrNull(5)?.toIntOrNull()?.coerceIn(0, SyncStreak.COUNT_MAX) ?: 0,
                retryAt = until(parts.getOrNull(6), SyncRetry.CAP_MS + SyncRetry.MAX_FLOOD_MS),
                floodUntil = until(parts.getOrNull(7), SyncRetry.MAX_FLOOD_MS),
                cause = SyncRetry.scrub(parts.getOrNull(8)),
            )
        }
    }
}

/** The Settings row's words for resume on other devices, shared by every platform. */
object SyncWords {

    /**
     * One line under "Sync now": how the last try went, what happens next after a failure (T11),
     * and when the last one that went through was, when the two differ.
     */
    fun status(status: SyncStatus?, lastSyncedAt: Long, syncing: Boolean, now: Long = System.currentTimeMillis()): String {
        if (syncing) return L.settingsResumeSyncSyncing
        val f = L.messages.formatter
        val last = if (lastSyncedAt > 0) L.settingsResumeSyncLast(f.dateTime(lastSyncedAt)) else L.settingsResumeSyncNever
        if (status == null) return last
        val line = when (status.kind) {
            SyncStatus.Kind.Done -> {
                val done = L.settingsResumeSyncDone(f.dateTime(status.at), status.received)
                if (status.dropped > 0) done + " " + L.settingsResumeSyncDropped(status.dropped) else done
            }
            SyncStatus.Kind.NoConnection -> L.settingsResumeSyncOffline
            SyncStatus.Kind.Choose -> L.syncplaceConflictPending
            SyncStatus.Kind.WaitingForUnmetered -> L.settingsResumeSyncMetered
            SyncStatus.Kind.WaitingForFile -> L.settingsResumeSyncPending
            SyncStatus.Kind.Failed ->
                if (SyncStreak.failing(status)) failing(status, now)
                else L.settingsResumeSyncFailed(status.detail.ifBlank { "?" }) + " " + next(status, now)
            SyncStatus.Kind.Unreadable -> L.settingsResumeSyncUnreadable
            SyncStatus.Kind.TooNew -> L.settingsResumeSyncTooNew
            SyncStatus.Kind.OtherAccount -> L.settingsResumeSyncOtherAccount
        }
        return if (status.kind == SyncStatus.Kind.Done || lastSyncedAt <= 0) line else "$line $last"
    }

    /** "Sync keeps failing: <reason>" and when it tries again by itself: the corner's line once [SyncStreak.failing]. */
    fun failing(status: SyncStatus, now: Long = System.currentTimeMillis()): String =
        L.settingsResumeSyncFailing(status.detail.trim().ifEmpty { "?" }) + " " + next(status, now)

    /** What happens next after a failure: the time of the next try by itself, or "soon" once that time has passed. */
    fun next(status: SyncStatus, now: Long = System.currentTimeMillis()): String {
        val at = maxOf(status.retryAt, status.floodUntil)
        return if (at > now) L.settingsResumeSyncRetryAt(L.messages.formatter.dateTime(at)) else L.settingsResumeSyncRetrySoon
    }

    /**
     * "Sync now", "Replace the sync file" when the file there could not be read, or "Choose which
     * lists to keep" while a question waits (HX96 review): the row is the way back to a question put
     * off, and pressing it asks at once.
     */
    fun action(status: SyncStatus?): String = when (status?.kind) {
        SyncStatus.Kind.Unreadable -> L.settingsResumeSyncReplace
        SyncStatus.Kind.Choose -> L.syncplaceConflictChoose
        else -> L.settingsResumeSyncNow
    }
}

/**
 * Failed runs in a row (WP-97, WP-100, T11). Nothing stops on a count any more: every failure is
 * tried again by itself after a growing wait ([SyncRetry]). The count sets that wait, and from
 * [SHOW_AFTER] failures on the corner says the sync keeps failing, with Try again and Send logs.
 * A run that goes through puts the count back to nothing.
 *
 * Runs that did not try ([SyncStatus.Kind.NoConnection], waiting for an unmetered line or for a
 * file) neither add to the count nor clear it: the failures before them still stand. A try made
 * while the line to Telegram was down is one of those (HX96): [ResumeSync] files it as
 * [SyncStatus.Kind.NoConnection], never as a failure, so a phone that starts before its network
 * does cannot run up its own count. A run waiting for the viewer's answer ([SyncStatus.Kind.Choose])
 * keeps the count too.
 */
object SyncStreak {

    /** Failed runs in a row from which the corner shows its line. */
    const val SHOW_AFTER = 3

    /** The count is kept to this, so a stored line stays short and a bad one cannot be huge. */
    const val COUNT_MAX = 99

    /** The count to store with [now], the status of the run that just ended, given the status before it. */
    fun next(previous: SyncStatus?, now: SyncStatus): Int = when (now.kind) {
        SyncStatus.Kind.Failed -> ((previous?.failures ?: 0) + 1).coerceAtMost(COUNT_MAX)
        SyncStatus.Kind.Done -> 0
        SyncStatus.Kind.NoConnection, SyncStatus.Kind.WaitingForUnmetered, SyncStatus.Kind.WaitingForFile,
        SyncStatus.Kind.Choose -> previous?.failures ?: 0
        // A file that needs the viewer is its own line, and its own way out.
        SyncStatus.Kind.Unreadable, SyncStatus.Kind.TooNew, SyncStatus.Kind.OtherAccount -> 0
    }

    /**
     * True when the last [SHOW_AFTER] or more tries failed in a row. Whatever the last run said (a
     * try that found no connection keeps the count), only a run that goes through clears it.
     */
    fun failing(status: SyncStatus?): Boolean = status != null && status.failures >= SHOW_AFTER
}

/**
 * When a sync that did not go through is tried again by itself (T11), pure so it is tested with a
 * fake clock and a fixed random.
 *
 * - A failure waits [BASE_MS] doubled for each failure in a row, at most [CAP_MS], and a random half
 *   of it is taken off (jitter), so devices that failed together do not all come back at once.
 * - A flood wait Telegram asked for is honoured: the next try is never before it ends, up to
 *   [MAX_FLOOD_MS].
 * - No connection, or a new file Telegram has not confirmed yet: looked at again after [IDLE_MS]
 *   (and at once when Telegram connects again, which the apps ask for anyway).
 * - Waiting for Wi-Fi, a file that needs the viewer, or a run that went through: no timed try.
 */
object SyncRetry {

    const val BASE_MS = 60_000L
    const val CAP_MS = 60 * 60_000L
    const val IDLE_MS = 5 * 60_000L

    /** The longest flood wait kept: Telegram's own waits can be days; past this the next start asks again. */
    const val MAX_FLOOD_MS = 24 * 60 * 60_000L

    /** The wait after [failures] failed runs in a row, [random] in 0..1 picking the jitter; at least [floodWaitS]. */
    fun delayMs(failures: Int, floodWaitS: Int = 0, random: Double): Long {
        val flood = floodMs(floodWaitS)
        if (failures <= 0) return flood
        val step = minOf(CAP_MS, BASE_MS shl (failures - 1).coerceAtMost(20))
        val half = step / 2
        val jittered = half + (half * random.coerceIn(0.0, 1.0)).toLong()
        return maxOf(jittered, flood)
    }

    private fun floodMs(seconds: Int): Long =
        if (seconds <= 0) 0L else minOf(seconds.toLong() * 1000L + FLOOD_MARGIN_MS, MAX_FLOOD_MS)

    /**
     * [now], the status of the run that just ended, with the failure count ([SyncStreak.next]) and
     * the time of the next try by itself, given the status stored before it. [floodWaitS] is the
     * flood wait the run met, 0 for none.
     */
    fun after(previous: SyncStatus?, now: SyncStatus, floodWaitS: Int = 0, random: Double): SyncStatus {
        val failures = SyncStreak.next(previous, now)
        val flood = floodMs(floodWaitS)
        val floodUntil = if (flood > 0) now.at + flood else 0L
        val retryAt = when (now.kind) {
            SyncStatus.Kind.Failed -> now.at + delayMs(failures, floodWaitS, random)
            SyncStatus.Kind.NoConnection, SyncStatus.Kind.WaitingForFile -> now.at + maxOf(IDLE_MS, flood)
            else -> 0L
        }
        return now.copy(failures = failures, retryAt = retryAt, floodUntil = floodUntil)
    }

    /**
     * Until when a run nobody pressed for waits after [status] (0 for no wait). A start or a
     * connection back ([forStart]) tries again at once, apart from a flood wait still running;
     * every other run keeps to the back off.
     */
    fun holdUntil(status: SyncStatus?, forStart: Boolean): Long {
        if (status == null) return 0L
        return if (forStart) status.floodUntil else maxOf(status.retryAt, status.floodUntil)
    }

    /**
     * A failure's raw words (a TDLib code, an exception's message) made safe for a log line: paths,
     * links and long numbers (ids) taken out, only plain characters kept, at most [CAUSE_MAX] long.
     */
    fun scrub(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw
            .replace(LINK, "<link>")
            .replace(PATH, "<path>")
            .replace(NUMBER, "#")
            .filter { it.isLetterOrDigit() && it.code < 128 || it in " _:.,'()<>#-=" }
            .replace(SPACES, " ")
            .trim()
            .take(CAUSE_MAX)
    }

    const val CAUSE_MAX = 120
    private const val FLOOD_MARGIN_MS = 1_000L
    private val PATH = Regex("""(?<![\w])(?:[A-Za-z]:)?[\\/][^\s:]+""")
    private val LINK = Regex("""\b\w+://\S+""")
    private val NUMBER = Regex("""-?\d{4,}""")
    private val SPACES = Regex("""\s+""")
}

/**
 * What the status corner and the television's top bar may say about the sync (HX96): the stored
 * status is the last run's, possibly from days ago or from before sync was turned off, so it is
 * shown only once a run of this app's life has ended ([triedHere]) and only while sync is on. The
 * one exception is "another account": that run turned sync off itself and says so.
 */
object SyncBanner {
    fun shown(status: SyncStatus?, on: Boolean, triedHere: Boolean): SyncStatus? {
        status ?: return null
        if (!on) return status.takeIf { it.kind == SyncStatus.Kind.OtherAccount }
        return status.takeIf { triedHere }
    }
}
