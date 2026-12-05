package com.tmplayer.ui.components

/**
 * How long a desktop toast stays when nobody touches it. Material's snackbar host used to do this;
 * [ToastHost] draws the card itself, so the length is ours (2026-12-05: a toast only closed on a
 * click, and since the host state shows one at a time, the toasts behind it never came).
 *
 * A plain line is read at the mouse's distance: 4 s, up to 8 s for a long one. A line with an action
 * (Undo) keeps 10 s so the pointer or Tab has time to reach it. A pointer resting on the toast or
 * the keyboard on its action holds the clock, but never past [HardCapMs] altogether: a toast must
 * not be stuck for good.
 */
object ToastTimeout {
    const val PlainMs = 4_000L
    const val LongPlainMs = 8_000L
    const val WithActionMs = 10_000L
    const val HardCapMs = 30_000L
    private const val PerCharMs = 50L

    fun forNotice(message: String, hasAction: Boolean): Long =
        if (hasAction) WithActionMs else (PlainMs + (message.length - 40).coerceAtLeast(0) * PerCharMs).coerceAtMost(LongPlainMs)

    /** [base] as the platform's accessibility service asks for it, never below [base], never past [HardCapMs]. */
    fun recommended(base: Long, fromAccessibility: Long?): Long = maxOf(base, fromAccessibility ?: 0L).coerceAtMost(HardCapMs)
}

/**
 * The clock of one toast: [tick] is told how much time passed and whether it is held; it says
 * whether the toast is over. Held time does not count toward [total] but does toward [cap].
 */
class ToastCountdown(private val total: Long, private val cap: Long = ToastTimeout.HardCapMs) {
    private var shown = 0L
    private var elapsed = 0L

    fun tick(dt: Long, held: Boolean): Boolean {
        val step = dt.coerceAtLeast(0L)
        elapsed += step
        if (!held) shown += step
        return shown >= total || elapsed >= cap
    }
}
