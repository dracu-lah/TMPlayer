package com.tmplayer.data

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The Supporter sponsor steps (T10b, S5) as a store sells them. It locks nothing: every feature is
 * free in every build, and a Supporter gets a thank-you and a badge ([Entitlements]).
 *
 * Only the Google Play build has a real one ([createStoreBilling] in `src/play`, Google Play
 * Billing behind [SupporterBilling]); every other build (GitHub, F-Droid, preview) gets
 * [NoStoreBilling]: no billing library, no Supporter row, nothing that can be bought.
 */
interface StoreBilling {
    /** Whether this build sells the Supporter purchase at all. */
    val active: Boolean

    /** What the Supporter row draws. */
    val state: StateFlow<SupporterUi>

    /** Shows the cached state and asks the store. Once per process, from `App.onCreate`. */
    fun start()

    /** The app came back to the front. */
    fun onResume()

    /**
     * "Sponsor": opens the store's own purchase sheet for the sponsor step [productId] (one of
     * [SupporterBilling.STEPS]) over [attach]'s activity.
     */
    fun buy(productId: String = SupporterBilling.DEFAULT_STEP)

    /** The row was pressed after a failure. */
    fun retry()

    /** The thank-you screen closed: the purchase it thanked is consumed. */
    fun thanked()

    /** The thank-you for the step purchase [token] ([SupporterUi.thanksToken]) was shown: it is consumed. */
    fun consumeAfterThanks(token: String)

    /** The activity the store's sheet opens over, or null when it goes away. */
    fun attach(activity: Activity?)
}

/** Every build without a store that sells it: nothing is offered and nothing runs. */
object NoStoreBilling : StoreBilling {
    override val active: Boolean = false
    override val state: StateFlow<SupporterUi> = MutableStateFlow(SupporterUi())
    override fun start() = Unit
    override fun onResume() = Unit
    override fun buy(productId: String) = Unit
    override fun retry() = Unit
    override fun thanked() = Unit
    override fun consumeAfterThanks(token: String) = Unit
    override fun attach(activity: Activity?) = Unit
}

/** A store's [SupporterBilling] with the activity its sheet needs ([attachTo]). */
class PortStoreBilling(
    private val logic: SupporterBilling,
    private val attachTo: (Activity?) -> Unit,
) : StoreBilling {
    override val active: Boolean = true
    override val state: StateFlow<SupporterUi> get() = logic.state
    override fun start() {
        logic.start()
    }

    override fun onResume() {
        logic.refresh()
    }

    override fun buy(productId: String) {
        logic.buy(productId)
    }

    override fun retry() {
        logic.retry()
    }

    override fun thanked() = logic.thanked()

    override fun consumeAfterThanks(token: String) {
        logic.consumeAfterThanks(token)
    }

    override fun attach(activity: Activity?) = attachTo(activity)
}
