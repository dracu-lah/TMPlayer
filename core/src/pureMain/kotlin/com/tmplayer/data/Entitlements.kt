package com.tmplayer.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the one-time Supporter thank-you (T10b) stands on this device. It locks nothing: every
 * feature is free in every build. A Supporter gets a thank-you and a small badge, nothing more.
 * Telegram's sponsored messages stay shown for everyone (Telegram's API terms 3.3).
 */
enum class SupporterStatus {
    /** Not bought, or refunded, or the store cannot be asked: no badge. */
    None,

    /** Bought with a payment that has not gone through yet (cash, a bank transfer): shown, never granted. */
    Pending,

    /** Bought and paid: the badge shows. */
    Supporter,
}

/**
 * The Supporter state the app holds, read by every screen that shows the badge. The default is
 * [SupporterStatus.None] and stays so in every build without a store that sells it (GitHub,
 * F-Droid, preview, the desktop, the web, iOS): nothing sets it there.
 *
 * Only the Google Play build moves it, from the store's answer ([SupporterBilling]) and from the
 * device-local cache ([SupporterRecord]) while the store cannot be asked.
 */
object Entitlements {
    private val state = MutableStateFlow(SupporterStatus.None)

    /** The live state, for a screen to collect. */
    val status: StateFlow<SupporterStatus> = state.asStateFlow()

    /** Whether the badge shows right now. */
    val supporter: Boolean get() = state.value == SupporterStatus.Supporter

    /** Set by the store's billing code only. */
    fun update(status: SupporterStatus) {
        state.value = status
    }

    /** Back to the default, for the tests. */
    fun reset() {
        state.value = SupporterStatus.None
    }
}

/**
 * The cached Supporter state on disk: one tiny text file on this device. Never synced, never in a
 * backup, never sent to Telegram or anywhere else; the store's own answer always replaces it.
 *
 * [owned] is a paid purchase, [pending] one waiting for payment, [confirmedAtMs] when the store
 * last answered (wall clock). Written as `key=value` lines so an older or a newer app reads what
 * it knows and skips the rest.
 */
data class SupporterRecord(
    val owned: Boolean = false,
    val pending: Boolean = false,
    val confirmedAtMs: Long = 0L,
) {
    fun encode(): String =
        "v=$VERSION\nowned=${if (owned) 1 else 0}\npending=${if (pending) 1 else 0}\nconfirmed=$confirmedAtMs\n"

    companion object {
        const val VERSION = 1

        /** More than any record this app writes: anything longer is not one. */
        const val MAX_CHARS = 512

        /**
         * The record in [text], or null when it is not one (missing, cut short, another file,
         * garbage). Never throws. A record that says both owned and pending is read as owned.
         */
        fun decode(text: String?): SupporterRecord? {
            if (text == null || text.isEmpty() || text.length > MAX_CHARS) return null
            val fields = HashMap<String, String>()
            for (line in text.lineSequence()) {
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                fields[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
            }
            if (fields["v"]?.toIntOrNull() != VERSION) return null
            val owned = flag(fields["owned"]) ?: return null
            val pending = flag(fields["pending"]) ?: false
            val confirmed = fields["confirmed"]?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
            return SupporterRecord(owned = owned, pending = pending && !owned, confirmedAtMs = confirmed)
        }

        private fun flag(value: String?): Boolean? = when (value) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }
}

/**
 * How long the cache stands in for the store (user, 2026-12-05): a Supporter whose device cannot
 * reach Google Play keeps the badge for 7 days after the store last said so; after that the badge
 * waits for the store's next answer, which every start and every return to the app asks for.
 */
object SupporterCache {
    const val GRACE_MS: Long = 7L * 24 * 60 * 60 * 1000

    /** A clock moved back by up to this much still trusts the record (a time zone or NTP fix). */
    const val CLOCK_SLACK_MS: Long = 24L * 60 * 60 * 1000

    /** What [record] says at [nowMs] while the store cannot be asked. */
    fun status(record: SupporterRecord?, nowMs: Long): SupporterStatus {
        if (record == null) return SupporterStatus.None
        val age = nowMs - record.confirmedAtMs
        if (age > GRACE_MS || age < -CLOCK_SLACK_MS) return SupporterStatus.None
        return when {
            record.owned -> SupporterStatus.Supporter
            record.pending -> SupporterStatus.Pending
            else -> SupporterStatus.None
        }
    }
}
