package com.tmplayer.ui.about

import com.tmplayer.data.SponsorPrompt
import com.tmplayer.i18n.Messages

/** A store step with the price its store printed, or null where the store has none (test data). */
data class SupporterStep(val id: String, val price: String? = null)

/**
 * Notches with a product id and some of them not offered: the shape the slider and the sheet must
 * still handle (stepping over a notch that is not offered), though no build sells anything and
 * [SponsorWays] never makes them. Test data only.
 */
object PlayLike {
    val STEPS = listOf("supporter_49", "supporter_99", "supporter_199", "supporter_499")

    fun notches(steps: List<SupporterStep>, s: Messages): List<SponsorNotch> {
        val prices = steps.associate { it.id to it.price?.takeIf(String::isNotBlank) }
        val paid = STEPS.mapIndexedNotNull { index, id ->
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
        return listOf(SponsorNotch(0, "0", s.supportSliderZeroSpoken)) + paid
    }
}
