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
     * behind "three failed tries and it stops trying by itself" ([SyncStreak]). 0 for any other kind.
     */
    val failures: Int = 0,
    /**
     * When the last [Kind.Failed] run of the count ended (HX96 review): a later run that found no
     * connection or waits for the viewer keeps the count and this time, so the one-day stop is
     * counted from the failure, never from the last run of any kind. 0 for a line from before it
     * was kept, read as [at] ([lastFailureAt]).
     */
    val failedAt: Long = 0L,
) {
    /** When the count's last failure was: [failedAt], or [at] for a line that did not keep it. */
    val lastFailureAt: Long get() = if (failedAt > 0L) failedAt else at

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
        // Last, so a build that does not know it still reads the five before it.
        failures.coerceIn(0, SyncStreak.COUNT_MAX).toString(),
        // After the count, so a build that does not know it reads the six before it.
        failedAt.coerceAtLeast(0L).toString(),
    ).joinToString(SEP.toString())

    companion object {
        private const val SEP = '\u001F'
        private const val DETAIL_MAX = 200

        fun decode(text: String?): SyncStatus? {
            if (text.isNullOrEmpty()) return null
            val parts = text.split(SEP)
            if (parts.size < 4) return null
            return SyncStatus(
                kind = Kind.ofCode(parts[0]) ?: return null,
                at = parts[1].toLongOrNull() ?: return null,
                received = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                dropped = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                detail = parts.getOrNull(4).orEmpty().take(DETAIL_MAX),
                failures = parts.getOrNull(5)?.toIntOrNull()?.coerceIn(0, SyncStreak.COUNT_MAX) ?: 0,
                failedAt = parts.getOrNull(6)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            )
        }
    }
}

/** The Settings row's words for resume on other devices, shared by every platform. */
object SyncWords {

    /**
     * One line under "Sync now": how the last try went, and when the last one that went through
     * was, when the two differ.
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
                if (SyncStreak.stopped(status, now)) stopped(status) else L.settingsResumeSyncFailed(status.detail.ifBlank { "?" })
            SyncStatus.Kind.Unreadable -> L.settingsResumeSyncUnreadable
            SyncStatus.Kind.TooNew -> L.settingsResumeSyncTooNew
            SyncStatus.Kind.OtherAccount -> L.settingsResumeSyncOtherAccount
        }
        return if (status.kind == SyncStatus.Kind.Done || lastSyncedAt <= 0) line else "$line $last"
    }

    /** "Sync stopped after three failed tries." and the last reason, when there is one. */
    fun stopped(status: SyncStatus): String =
        L.settingsResumeSyncStopped + status.detail.trim().takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()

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
 * The three failures rule (WP-97, WP-100): a sync that failed [STOP_AFTER] runs in a row stops
 * being tried by itself. Only the viewer's own press (Sync now, Try again, turning it on) runs it
 * again, and a run that goes through puts the count back to nothing. So a broken sync file, a
 * channel that refuses posts or a Telegram that keeps saying no costs three tries, not a loop.
 *
 * Runs that did not try ([SyncStatus.Kind.NoConnection], waiting for an unmetered line or for a
 * file) neither add to the count nor clear it: the failures before them still stand. A try made
 * while the line to Telegram was down is one of those (HX96): [ResumeSync] files it as
 * [SyncStatus.Kind.NoConnection], never as a failure, so a phone that starts before its network
 * does cannot stop its own sync.
 *
 * A stop does not last for ever (HX96): a count whose last failure is [FORGET_AFTER_MS] old or
 * more is no count, so the sync tries by itself again the next day and the corner stops saying so.
 */
object SyncStreak {

    /** Failed runs in a row after which the background runs stop. */
    const val STOP_AFTER = 3

    /** The count is kept to this, so a stored line stays short and a bad one cannot be huge. */
    const val COUNT_MAX = 99

    /** A failure this old no longer counts: the streak starts again, and a stop ends (HX96). */
    const val FORGET_AFTER_MS = 24 * 60 * 60 * 1000L

    /** The count to store with [now], the status of the run that just ended, given the status before it. */
    fun next(previous: SyncStatus?, now: SyncStatus): Int {
        // A count whose last failure is a day old or more (or from a clock that has since gone back)
        // is no count. Measured from that failure (HX96 review): a run that found no connection since
        // does not make the stop last longer.
        val before = previous?.takeIf { now.at - it.lastFailureAt in 0 until FORGET_AFTER_MS }?.failures ?: 0
        return when (now.kind) {
            SyncStatus.Kind.Failed -> (before + 1).coerceAtMost(COUNT_MAX)
            SyncStatus.Kind.Done -> 0
            SyncStatus.Kind.NoConnection, SyncStatus.Kind.WaitingForUnmetered, SyncStatus.Kind.WaitingForFile,
            SyncStatus.Kind.Choose -> before
            // A file that needs the viewer is its own line, and its own way out.
            SyncStatus.Kind.Unreadable, SyncStatus.Kind.TooNew, SyncStatus.Kind.OtherAccount -> 0
        }
    }

    /**
     * True when the sync gave up trying by itself. Whatever the last run said (a try by the viewer
     * that found no connection keeps the count), only a run that goes through clears it, or a day
     * passing since the last failure ([FORGET_AFTER_MS]).
     */
    fun stopped(status: SyncStatus?, now: Long = System.currentTimeMillis()): Boolean =
        status != null && status.failures >= STOP_AFTER && now - status.lastFailureAt in 0 until FORGET_AFTER_MS

    /**
     * [now] as it is to be stored after [previous]: the count ([next]) and when its last failure
     * was, kept across the runs that neither add to it nor clear it.
     */
    fun carry(previous: SyncStatus?, now: SyncStatus): SyncStatus {
        val count = next(previous, now)
        val failedAt = when {
            count == 0 -> 0L
            now.kind == SyncStatus.Kind.Failed -> now.at
            else -> previous?.lastFailureAt ?: 0L
        }
        return now.copy(failures = count, failedAt = failedAt)
    }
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
