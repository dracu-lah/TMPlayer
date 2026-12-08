package com.tmplayer.ui.about

import androidx.compose.runtime.Immutable
import com.tmplayer.data.SponsorDecline
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Messages
import com.tmplayer.platform.dayMonthIn
import com.tmplayer.platform.systemZone

/**
 * One stop of the sponsor slider: its rupee notch ([amount], one of [SponsorPrompt.NOTCHES], 0 for
 * nothing), the words under it and in the amount tag ([label]: "₹99", or Google Play's own price),
 * what a screen reader says for it ([spoken]), the Play product it buys ([productId], null for UPI
 * and for 0) and whether it can be picked at all ([offered]: false for a Play step the store does
 * not offer, drawn dimmed and stepped over).
 */
@Immutable
data class SponsorNotch(
    val amount: Int,
    val label: String,
    val spoken: String,
    val productId: String? = null,
    val offered: Boolean = true,
)

/**
 * How this build and this place can be paid, which decides what the sponsor sheet draws.
 *
 * - [Upi]: the GitHub and F-Droid builds in India. Rupee notches; Sponsor opens a UPI app with the
 *   amount filled in (a code on a TV and a computer); Buy Me a Coffee is the second button.
 * - [Coffee]: the same builds outside India. Dollar notches for the full screen ask only (its pages,
 *   Buy Me a Coffee and GitHub Sponsors, take any amount in the viewer's own currency, so the amount
 *   is not carried over); the sheet itself draws no slider here.
 * - [Play]: the Google Play build. The notches are the store's sponsor steps at its own prices;
 *   Sponsor starts Play Billing. No UPI, no Buy Me a Coffee and no link out of the app.
 */
sealed interface SponsorWay {
    /** The slider's stops: rupees ([Upi]), dollars ([Coffee]) or the store's prices ([Play]). */
    val notches: List<SponsorNotch>

    /** The ways the second step lists, in order: only what this build and region allow (never a link on Play). */
    val choices: List<SponsorChoice>

    @Immutable
    data class Upi(override val notches: List<SponsorNotch>) : SponsorWay {
        override val choices: List<SponsorChoice> get() = listOf(SponsorChoice.Upi, SponsorChoice.Coffee, SponsorChoice.Github)
    }

    @Immutable
    data class Coffee(override val notches: List<SponsorNotch> = emptyList()) : SponsorWay {
        override val choices: List<SponsorChoice> get() = listOf(SponsorChoice.Coffee, SponsorChoice.Github)
    }

    @Immutable
    data class Play(override val notches: List<SponsorNotch>) : SponsorWay {
        override val choices: List<SponsorChoice> get() = listOf(SponsorChoice.Play)
    }
}

/**
 * One row of the sponsor sheet's second step, "How do you want to sponsor?". [Upi] and [Play] open
 * a step of their own (the amount); [Coffee] and [Github] open their page (a code on a television).
 */
enum class SponsorChoice { Upi, Coffee, Github, Play }

/**
 * The step of the sponsor sheet: the [Intro] ("Keep TMPlayer going", Sponsor, Maybe later), the
 * [Ways] list, then one way's own step ([Upi]: rupee notches; [Play]: the store's prices). Back walks
 * one step towards the intro; Esc closes the whole sheet.
 *
 * The full screen ask (the first run and the reminder ladder, [SponsorAsk.page]) starts at [Amount]
 * instead: one slider and one button (Continue at 0, Sponsor at an amount), then the [Ways] list
 * with the amount already chosen, and each way's own pay action with no second amount to pick.
 */
enum class SponsorStep {
    Amount,
    Intro,
    Ways,
    Upi,
    Play,
    ;

    /**
     * The step Back goes to, or null at the first step (Back there is the sheet's own close, or
     * Continue on the full screen ask). [page] is that ask, whose list goes back to [Amount].
     */
    fun back(page: Boolean = false): SponsorStep? = when (this) {
        Amount, Intro -> null
        Ways -> if (page) Amount else Intro
        Upi, Play -> Ways
    }

    companion object {
        /** The step a [choice] opens, or null for a way that opens a page instead. */
        fun of(choice: SponsorChoice): SponsorStep? = when (choice) {
            SponsorChoice.Upi -> Upi
            SponsorChoice.Play -> Play
            SponsorChoice.Coffee, SponsorChoice.Github -> null
        }
    }
}

/** Builds the [SponsorWay] and its notches from the build's gates, the region and the store. */
object SponsorWays {

    /**
     * The way for a build whose outside links are [links] (`SupportReminder.links`: off on Play), in
     * India or not ([india], `SupportRegion.isIndia`), with the store's [steps] (empty outside Play).
     * Null where nothing can be offered: the Play build before the store has a price for any step,
     * or with no store at all. A null way means the host shows no ask.
     */
    fun of(links: Boolean, india: Boolean, steps: List<SupporterStep>, s: Messages): SponsorWay? = when {
        links && india -> SponsorWay.Upi(rupees(s))
        links -> SponsorWay.Coffee(dollars(s))
        else -> play(steps, s).takeIf { notches -> notches.any { it.amount > 0 && it.offered } }?.let { SponsorWay.Play(it) }
    }

    /** The rupee notches 0, 49, 99, 199, 499, with "₹" labels and the suggested one said so. */
    fun rupees(s: Messages): List<SponsorNotch> = SponsorPrompt.NOTCHES.map { amount ->
        SponsorNotch(
            amount = amount,
            label = s.supportSliderRupees(amount),
            spoken = when (amount) {
                0 -> s.supportSliderZeroSpoken
                SponsorPrompt.DEFAULT_NOTCH -> s.supportSliderValueSuggested(amount)
                else -> s.supportSliderValue(amount)
            },
        )
    }

    /** The dollar notches of the full screen ask outside India: 0, 1, 3, 5, 10. The pages it opens take any amount in the viewer's own currency. */
    fun dollars(s: Messages): List<SponsorNotch> = DOLLARS.map { amount ->
        SponsorNotch(
            amount = amount,
            label = s.supportSliderDollars(amount),
            spoken = if (amount == 0) s.supportSliderZeroSpoken else s.supportSliderValueDollars(amount),
        )
    }

    /**
     * Play's notches: 0, then one per [SupporterBilling.STEPS] in slider order at the store's own
     * price. A step the store did not price (not created, not in this country) is not offered; an
     * id the store sends that is not a step is ignored. The price is the store's text, never ours.
     */
    fun play(steps: List<SupporterStep>, s: Messages): List<SponsorNotch> {
        val prices = steps.associate { it.id to it.price?.takeIf(String::isNotBlank) }
        val paid = SupporterBilling.STEPS.mapIndexedNotNull { index, id ->
            val amount = SponsorPrompt.NOTCHES.getOrNull(index + 1) ?: return@mapIndexedNotNull null
            val price = prices[id]
            SponsorNotch(
                amount = amount,
                label = price ?: "",
                spoken = when {
                    price == null -> ""
                    amount == SponsorPrompt.DEFAULT_NOTCH -> "$price, ${s.supportSliderSuggested}"
                    else -> price
                },
                productId = id,
                offered = price != null,
            )
        }
        return listOf(SponsorNotch(0, PLAY_ZERO, s.supportSliderZeroSpoken)) + paid
    }

    private const val PLAY_ZERO = "0"

    /** The dollar notches, 0 first. */
    val DOLLARS: List<Int> = listOf(0, 1, 3, 5, 10)
}

/** Moving along the slider's notches, stepping over the ones not offered. Pure, for the tests. */
object SponsorSlider {

    /** Where the slider starts: the suggested notch, or the first offered paid one, or 0. */
    fun defaultIndex(notches: List<SponsorNotch>, amount: Int = SponsorPrompt.DEFAULT_NOTCH): Int {
        val wanted = notches.indexOfFirst { it.amount == amount && it.offered }
        if (wanted >= 0) return wanted
        val paid = notches.indexOfFirst { it.amount > 0 && it.offered }
        return if (paid >= 0) paid else 0
    }

    /**
     * Where the full screen ask starts (owner, 2026-12-08): the second notch, a gentle nudge, never 0.
     * The first offered paid notch, or 0 where none is offered.
     */
    fun gentleIndex(notches: List<SponsorNotch>): Int {
        val paid = notches.indexOfFirst { it.amount > 0 && it.offered }
        return if (paid >= 0) paid else 0
    }

    /** One notch on from [from] in [direction] (-1 or 1), past any not offered; [from] at an end. */
    fun step(notches: List<SponsorNotch>, from: Int, direction: Int): Int {
        if (direction == 0) return from
        var i = from + direction.coerceIn(-1, 1)
        while (i in notches.indices) {
            if (notches[i].offered) return i
            i += direction.coerceIn(-1, 1)
        }
        return from.coerceIn(0, (notches.size - 1).coerceAtLeast(0))
    }

    /**
     * Where a drag or a tap that aimed at [target] lands: [target] when it is offered, else the
     * nearest offered notch; at the same distance, the one beyond it in the direction of travel.
     */
    fun snap(notches: List<SponsorNotch>, target: Int, from: Int): Int {
        if (notches.isEmpty()) return 0
        val t = target.coerceIn(notches.indices)
        if (notches[t].offered) return t
        val direction = if (t >= from) 1 else -1
        for (d in 1..notches.size) {
            val ahead = t + d * direction
            if (ahead in notches.indices && notches[ahead].offered) return ahead
            val behind = t - d * direction
            if (behind in notches.indices && notches[behind].offered) return behind
        }
        return from.coerceIn(notches.indices)
    }
}

/** The sponsor flow's words that depend on state, in one place so every host says the same. */
object SponsorCopy {

    /** The main button: "Sponsor ₹99" (or the store's price), "Continue" at nothing. */
    fun sponsor(s: Messages, notch: SponsorNotch?): String =
        if (notch == null || notch.amount == 0) s.supportSheetContinue else s.supportSponsorAmount(notch.label)

    /**
     * The warm line shown with Undo after a decline: Don't ask again, Remind me with its days, or
     * the plain one when the ladder has no step left.
     */
    fun decline(s: Messages, decline: SponsorDecline): String {
        val days = decline.days
        return when {
            decline.state.never && !decline.undo.never -> s.supportDeclineNever
            days != null -> s.supportDeclineLaterDays(days)
            else -> s.supportDeclineLater
        }
    }

    /** "Supporter since 7 Dec 2026", or null without a date (an old badge from before dates were kept). */
    fun since(s: Messages, sinceMs: Long): String? =
        if (sinceMs <= 0L) null else s.supportMedalSince(dayMonthIn(s.locale, sinceMs, systemZone(), withYear = true))

    /** How long the Undo after a decline stays: the action toast's own 10 s. */
    const val UNDO_MS: Long = SponsorPrompt.UNDO_MS
}
