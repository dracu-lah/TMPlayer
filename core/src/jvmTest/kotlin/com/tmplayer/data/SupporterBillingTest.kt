package com.tmplayer.data

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A store that answers what a test tells it to, and records what it was asked. Stands in for
 * Google Play's BillingClient, so every state of the Supporter purchases is held without Play
 * (no emulator can buy without a signed in Play Store).
 */
class FakeBilling : BillingPort {
    val connects = ArrayDeque<BillingCode>()
    var connectDefault = BillingCode.Ok
    var products = ProductsAnswer(BillingCode.Ok, PRICES)
    var owned = PurchasesAnswer(BillingCode.Ok, emptyList())
    val acks = ArrayDeque<BillingCode>()
    val consumes = ArrayDeque<BillingCode>()
    val launches = ArrayDeque<BillingCode>()
    var launchAnswer = BillingCode.Ok
    var throwOnEverything = false

    val calls = mutableListOf<String>()
    private var listener: ((BillingCode, List<StorePurchase>) -> Unit)? = null

    override suspend fun connect(): BillingCode {
        calls += "connect"
        if (throwOnEverything) throw IllegalStateException("no store")
        return connects.removeFirstOrNull() ?: connectDefault
    }

    override suspend fun products(ids: List<String>): ProductsAnswer {
        calls += "products:${ids.joinToString(",")}"
        if (throwOnEverything) throw IllegalStateException("no store")
        return products
    }

    override suspend fun purchases(): PurchasesAnswer {
        calls += "purchases"
        if (throwOnEverything) throw IllegalStateException("no store")
        return owned
    }

    override suspend fun acknowledge(token: String): BillingCode {
        calls += "ack:$token"
        if (throwOnEverything) throw IllegalStateException("no store")
        return acks.removeFirstOrNull() ?: BillingCode.Ok
    }

    override suspend fun consume(token: String): BillingCode {
        calls += "consume:$token"
        if (throwOnEverything) throw IllegalStateException("no store")
        val code = consumes.removeFirstOrNull() ?: BillingCode.Ok
        // Like Play: a consumed purchase is no longer listed.
        if (code == BillingCode.Ok) owned = owned.copy(purchases = owned.purchases.filterNot { it.token == token })
        return code
    }

    override fun launch(id: String): BillingCode {
        calls += "launch:$id"
        if (throwOnEverything) throw IllegalStateException("no store")
        return launches.removeFirstOrNull() ?: launchAnswer
    }

    override fun setListener(listener: (BillingCode, List<StorePurchase>) -> Unit) {
        this.listener = listener
    }

    /** What Play reports by itself: the sheet's result, a pending payment that went through. */
    fun report(code: BillingCode, purchases: List<StorePurchase>) {
        listener?.invoke(code, purchases)
    }

    companion object {
        /** Fixture prices only: the app never has a price of its own, it shows these words as given. */
        val PRICES = mapOf(
            "supporter_49" to "₹49.00",
            "supporter_99" to "₹89.00",
            "supporter_199" to "₹199.00",
            "supporter_499" to "₹499.00",
        )

        fun purchase(kind: PurchaseKind, acknowledged: Boolean = false, product: String = SupporterBilling.LEGACY_ID, token: String = "token-1") =
            StorePurchase(listOf(product), kind, token, acknowledged)

        fun step(kind: PurchaseKind = PurchaseKind.Purchased, product: String = SupporterBilling.DEFAULT_STEP, token: String = "step-1", acknowledged: Boolean = false) =
            StorePurchase(listOf(product), kind, token, acknowledged)
    }
}

class MemoryRecords(var record: SupporterRecord? = null) : SupporterRecordStore {
    var writes = 0
    override fun read(): SupporterRecord? = record
    override fun write(record: SupporterRecord) {
        writes++
        this.record = record
    }
}

/**
 * The Supporter purchases over [FakeBilling]: the consumable sponsor steps (bought any number of
 * times, consumed only after the thank-you, a local honour badge with a since date) and the
 * grandfathered non-consumable `supporter` (restored, removed by a refund), every purchase state
 * Play has, acknowledgement, the store offline or missing, garbage answers, and the failures said
 * in plain words. Nothing here can lock a feature: the state only draws a badge.
 */
class SupporterBillingTest {

    private val day = 24L * 60 * 60 * 1000
    private var clock = 1_800_000_000_000L
    private val pauses = mutableListOf<Long>()
    private val fake = FakeBilling()
    private val records = MemoryRecords()

    @AfterTest
    fun tearDown() = Entitlements.reset()

    private fun TestScope.billing() = SupporterBilling(fake, records, this, now = { clock }, pause = { pauses += it }, io = StandardTestDispatcher(testScheduler))

    private fun TestScope.started(): SupporterBilling = billing().also {
        it.start()
        advanceUntilIdle()
    }

    /** Buys [product] through the sheet and lets Play report it as paid with [token]. */
    private fun TestScope.give(billing: SupporterBilling, product: String, token: String) {
        billing.buy(product)
        advanceUntilIdle()
        val bought = FakeBilling.step(product = product, token = token)
        fake.owned = fake.owned.copy(purchases = fake.owned.purchases + bought)
        fake.report(BillingCode.Ok, listOf(bought))
        advanceUntilIdle()
    }

    @Test
    fun `no Google Play on the device, nothing is offered and nothing breaks`() = runTest {
        fake.connectDefault = BillingCode.BillingUnavailable
        val billing = started()
        assertFalse(billing.state.value.offered)
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertNull(billing.state.value.problem)
        assertEquals(listOf("connect"), fake.calls, "no retries for a store that is not there")
        assertFalse(Entitlements.supporter)
    }

    @Test
    fun `a store that throws is a failed answer, never a crash`() = runTest {
        fake.throwOnEverything = true
        val billing = started()
        billing.buy()
        advanceUntilIdle()
        billing.consumeAfterThanks("anything")
        advanceUntilIdle()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertFalse(billing.state.value.busy)
    }

    @Test
    fun `connecting retries with a growing wait, then offers every step at Play's own price`() = runTest {
        fake.connects.addAll(listOf(BillingCode.ServiceUnavailable, BillingCode.ServiceDisconnected))
        val billing = started()
        assertEquals(listOf(1_000L, 2_000L), pauses)
        val ui = billing.state.value
        assertTrue(ui.offered)
        assertEquals(
            SupporterBilling.STEPS.map { SupporterStep(it, FakeBilling.PRICES[it]) },
            ui.steps,
            "Play's own words for each price, never a number of ours, in slider order",
        )
        assertEquals("₹89.00", ui.price, "the Settings row shows the default step's price")
        assertEquals(1, fake.calls.count { it.startsWith("products:") }, "all steps in one ask")
        assertTrue("products:supporter_49,supporter_99,supporter_199,supporter_499" in fake.calls, "the legacy product is not priced: it is not sold")
        assertNull(ui.problem)
        assertEquals(SupporterStatus.None, ui.status)
    }

    @Test
    fun `a store that never answers is offered with the service message, and a press tries again`() = runTest {
        fake.connectDefault = BillingCode.ServiceUnavailable
        val billing = started()
        assertEquals(SupporterBilling.CONNECT_TRIES, fake.calls.count { it == "connect" })
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), pauses)
        assertTrue(billing.state.value.offered)
        assertEquals(BillingProblem.Service, billing.state.value.problem)

        fake.connectDefault = BillingCode.Ok
        billing.retry()
        advanceUntilIdle()
        assertNull(billing.state.value.problem)
        assertEquals("₹89.00", billing.state.value.price)
    }

    @Test
    fun `a developer error says so in plain words and is not retried`() = runTest {
        fake.connectDefault = BillingCode.DeveloperError
        val billing = started()
        assertEquals(BillingProblem.Developer, billing.state.value.problem)
        assertEquals(1, fake.calls.count { it == "connect" })
    }

    @Test
    fun `a developer error after a timed out attempt is Play still connecting, so it is retried and never reads as the store refused this app`() = runTest {
        fake.connects += BillingCode.ServiceTimeout
        fake.connects += BillingCode.DeveloperError
        fake.connects += BillingCode.Ok
        val billing = started()
        assertEquals(3, fake.calls.count { it == "connect" })
        assertNull(billing.state.value.problem)
        assertEquals("₹89.00", billing.state.value.price)

        // Still answering that way on the last try: a slow service, not a refused app.
        val slow = FakeBilling().also { it.connectDefault = BillingCode.ServiceTimeout }
        slow.connects += BillingCode.ServiceTimeout
        repeat(SupporterBilling.CONNECT_TRIES - 1) { slow.connects += BillingCode.DeveloperError }
        val again = SupporterBilling(slow, MemoryRecords(), this, now = { 0L }, pause = { }, io = StandardTestDispatcher(testScheduler))
        again.start()
        advanceUntilIdle()
        assertEquals(BillingProblem.Service, again.state.value.problem)
    }

    @Test
    fun `no step offered says so, and buying does not open a sheet`() = runTest {
        fake.products = ProductsAnswer(BillingCode.Ok, emptyMap())
        val billing = started()
        assertEquals(BillingProblem.Product, billing.state.value.problem)
        assertFalse(billing.state.value.offered, "no product in Play: the row is hidden")
        assertTrue(billing.state.value.steps.all { it.price == null })
        billing.buy()
        advanceUntilIdle()
        assertTrue(fake.calls.none { it.startsWith("launch") })
        assertEquals(BillingProblem.Product, billing.state.value.problem)
    }

    @Test
    fun `the row comes back when a later ask finds a price, and a Supporter keeps it with none`() = runTest {
        fake.products = ProductsAnswer(BillingCode.Ok, emptyMap())
        val billing = started()
        assertFalse(billing.state.value.offered)
        fake.products = ProductsAnswer(BillingCode.Ok, FakeBilling.PRICES)
        billing.retry()
        advanceUntilIdle()
        assertTrue(billing.state.value.offered)
        assertNull(billing.state.value.problem)

        fake.products = ProductsAnswer(BillingCode.Ok, emptyMap())
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, acknowledged = true)))
        val supporter = started()
        assertEquals(SupporterStatus.Supporter, supporter.state.value.status)
        assertTrue(supporter.state.value.offered)
    }

    @Test
    fun `a failed price answer keeps the row so Retry shows`() = runTest {
        fake.products = ProductsAnswer(BillingCode.NetworkError, FakeBilling.PRICES)
        val billing = started()
        assertTrue(billing.state.value.offered)
    }

    @Test
    fun `a step the store does not offer (a price below the country's floor) is not offered, the rest are`() = runTest {
        fake.products = ProductsAnswer(BillingCode.Ok, FakeBilling.PRICES - "supporter_49")
        val billing = started()
        val ui = billing.state.value
        assertNull(ui.problem)
        assertNull(ui.steps.first { it.id == "supporter_49" }.price)
        assertEquals("₹199.00", ui.steps.first { it.id == "supporter_199" }.price)
        billing.buy("supporter_49")
        advanceUntilIdle()
        assertTrue(fake.calls.none { it.startsWith("launch") })
        assertEquals(BillingProblem.Product, billing.state.value.problem)
        assertFalse(billing.state.value.busy)
    }

    @Test
    fun `garbage prices from the store are cut short, blank ones not offered, unknown ids ignored`() = runTest {
        fake.products = ProductsAnswer(
            BillingCode.Ok,
            mapOf(
                "supporter_49" to "   ",
                "supporter_99" to "₹".repeat(500),
                "supporter_199" to null,
                "supporter_499" to "  US\$4.99 ",
                "something_else" to "€1",
                "" to "x",
            ),
        )
        val billing = started()
        val steps = billing.state.value.steps
        assertEquals(SupporterBilling.STEPS, steps.map { it.id }, "no extra step from an unknown id")
        assertNull(steps[0].price)
        assertEquals(SupporterBilling.MAX_PRICE_CHARS, steps[1].price?.length)
        assertNull(steps[2].price)
        assertEquals("US\$4.99", steps[3].price)
    }

    @Test
    fun `a failed price answer is said in plain words and asked again on retry`() = runTest {
        fake.products = ProductsAnswer(BillingCode.NetworkError, FakeBilling.PRICES)
        val billing = started()
        assertEquals(BillingProblem.Network, billing.state.value.problem)
        assertTrue(billing.state.value.steps.all { it.price == null }, "prices from a failed answer are not trusted")
        fake.products = ProductsAnswer(BillingCode.Ok, FakeBilling.PRICES)
        billing.retry()
        advanceUntilIdle()
        assertNull(billing.state.value.problem)
        assertEquals("₹89.00", billing.state.value.price)
    }

    @Test
    fun `restored on start, the legacy purchase is granted and not acknowledged again, never consumed`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, acknowledged = true)))
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(Entitlements.supporter)
        assertTrue(fake.calls.none { it.startsWith("ack") || it.startsWith("consume") })
        assertEquals(SupporterRecord(owned = true, confirmedAtMs = clock, sinceMs = clock), records.record)
        assertEquals(clock, billing.state.value.sinceMs)
        assertFalse(billing.state.value.thanks, "a restore is not a new purchase: no thank-you popup at start")
    }

    @Test
    fun `an unacknowledged purchase is acknowledged on start, with retries when Play fails`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, token = "t9")))
        fake.acks.addAll(listOf(BillingCode.ServiceUnavailable, BillingCode.Ok))
        val billing = started()
        assertEquals(listOf("ack:t9", "ack:t9"), fake.calls.filter { it.startsWith("ack") })
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
    }

    @Test
    fun `an acknowledgement that keeps failing is asked again on the next start`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased)))
        fake.acks.addAll(List(SupporterBilling.ACK_TRIES) { BillingCode.Error })
        started()
        assertEquals(SupporterBilling.ACK_TRIES, fake.calls.count { it.startsWith("ack") })
        fake.calls.clear()
        started()
        assertEquals(listOf("ack:token-1"), fake.calls.filter { it.startsWith("ack") })
    }

    @Test
    fun `a pending payment waits and is never granted`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.step(PurchaseKind.Pending)))
        val billing = started()
        assertEquals(SupporterStatus.Pending, billing.state.value.status)
        assertTrue(billing.state.value.waiting)
        assertFalse(Entitlements.supporter)
        assertTrue(fake.calls.none { it.startsWith("ack") || it.startsWith("consume") }, "a pending purchase is neither acknowledged nor consumed")
        assertEquals(SupporterRecord(owned = false, pending = true, confirmedAtMs = clock), records.record)
    }

    @Test
    fun `an unspecified purchase grants nothing`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.step(PurchaseKind.Unspecified)))
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertFalse(Entitlements.supporter)
        assertTrue(fake.calls.none { it.startsWith("consume") })
    }

    @Test
    fun `an unknown product id grants nothing and is never acknowledged or consumed`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.step(product = "something_else", token = "x")))
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertTrue(fake.calls.none { it.startsWith("ack") || it.startsWith("consume") })
        billing.buy("something_else")
        billing.buy(SupporterBilling.LEGACY_ID)
        advanceUntilIdle()
        assertTrue(fake.calls.none { it.startsWith("launch") }, "only a sponsor step is sold")
        billing.consumeAfterThanks("x")
        advanceUntilIdle()
        assertTrue(fake.calls.none { it.startsWith("consume") }, "a token that is not a step purchase is never consumed")
    }

    @Test
    fun `garbage purchases from the store grant nothing and break nothing`() = runTest {
        fake.owned = PurchasesAnswer(
            BillingCode.Ok,
            listOf(
                StorePurchase(emptyList(), PurchaseKind.Purchased, "a", false),
                StorePurchase(listOf(""), PurchaseKind.Purchased, "b", false),
                StorePurchase(listOf(SupporterBilling.DEFAULT_STEP), PurchaseKind.Purchased, "", false),
            ),
        )
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertTrue(fake.calls.none { it.startsWith("ack") || it.startsWith("consume") })
        assertFalse(billing.state.value.busy)
    }

    @Test
    fun `buying a step, the sheet opens, the purchase is granted, acknowledged, thanked, and consumed only after the thanks`() = runTest {
        val billing = started()
        billing.buy()
        advanceUntilIdle()
        assertTrue("launch:supporter_99" in fake.calls, "the default step")
        assertTrue(billing.state.value.busy, "busy while Play's sheet is open")
        val bought = FakeBilling.step(token = "new")
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(bought))
        fake.report(BillingCode.Ok, listOf(bought))
        advanceUntilIdle()
        val ui = billing.state.value
        assertEquals(SupporterStatus.Supporter, ui.status)
        assertTrue(ui.thanks)
        assertEquals("new", ui.thanksToken)
        assertFalse(ui.busy)
        assertTrue("ack:new" in fake.calls, "acknowledged at once: the thank-you may stay open for days")
        assertTrue(fake.calls.none { it.startsWith("consume") }, "not consumed while the thank-you is open")
        assertEquals(SupporterRecord(gave = true, confirmedAtMs = clock, sinceMs = clock), records.record)

        // A return to the app while the thank-you is open does not consume it either.
        clock += SupporterBilling.RECHECK_MS + 1
        billing.refresh()
        advanceUntilIdle()
        assertTrue(fake.calls.none { it.startsWith("consume") })

        billing.thanked()
        assertFalse(billing.state.value.thanks)
        assertNull(billing.state.value.thanksToken)
        advanceUntilIdle()
        assertEquals(listOf("consume:new"), fake.calls.filter { it.startsWith("consume") })
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
    }

    @Test
    fun `consumeAfterThanks with the token consumes it once, and a repeat is ignored`() = runTest {
        val billing = started()
        give(billing, "supporter_199", "t199")
        assertEquals("t199", billing.state.value.thanksToken)
        billing.consumeAfterThanks("t199")
        advanceUntilIdle()
        assertFalse(billing.state.value.thanks)
        billing.consumeAfterThanks("t199")
        advanceUntilIdle()
        assertEquals(listOf("consume:t199"), fake.calls.filter { it.startsWith("consume") })
    }

    @Test
    fun `each step can be bought twice, every gift is thanked and consumed, and the first date stays`() = runTest {
        val billing = started()
        val since = clock
        var n = 0
        for (step in SupporterBilling.STEPS) {
            repeat(2) {
                n++
                clock += day
                give(billing, step, "t$n")
                assertTrue(billing.state.value.thanks, "$step, gift ${it + 1}")
                assertEquals("t$n", billing.state.value.thanksToken)
                billing.thanked()
                advanceUntilIdle()
            }
        }
        assertEquals(SupporterBilling.STEPS.flatMap { listOf(it, it) }.map { "launch:$it" }, fake.calls.filter { it.startsWith("launch") })
        assertEquals((1..n).map { "consume:t$it" }, fake.calls.filter { it.startsWith("consume") })
        assertTrue(fake.owned.purchases.isEmpty())
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertEquals(since + day, billing.state.value.sinceMs, "Supporter since the first gift")
    }

    @Test
    fun `a step left unconsumed (the app closed on the thank-you) is consumed on the next start, without a second thank-you`() = runTest {
        val first = started()
        give(first, SupporterBilling.DEFAULT_STEP, "left")
        assertTrue(first.state.value.thanks)
        // The process ends here, before the thank-you closed.
        fake.calls.clear()
        val next = started()
        assertEquals(listOf("consume:left"), fake.calls.filter { it.startsWith("consume") })
        assertFalse(next.state.value.thanks)
        assertEquals(SupporterStatus.Supporter, next.state.value.status)
    }

    @Test
    fun `a consume that keeps failing is retried, then asked again on the next start`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.step(token = "stuck", acknowledged = true)))
        fake.consumes.addAll(List(SupporterBilling.ACK_TRIES) { BillingCode.ServiceUnavailable })
        val billing = started()
        assertEquals(SupporterBilling.ACK_TRIES, fake.calls.count { it == "consume:stuck" })
        assertEquals(SupporterStatus.Supporter, billing.state.value.status, "the badge never waits for the consume")
        fake.calls.clear()
        started()
        assertEquals(listOf("consume:stuck"), fake.calls.filter { it.startsWith("consume") })
    }

    @Test
    fun `a step still unconsumed blocks the sheet once, so it is consumed and the sheet opens`() = runTest {
        val billing = started()
        // Bought on another device a moment ago and not consumed there yet.
        fake.launches += BillingCode.ItemAlreadyOwned
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.step(token = "other", acknowledged = true)))
        billing.buy()
        advanceUntilIdle()
        assertEquals(listOf("launch:supporter_99", "launch:supporter_99"), fake.calls.filter { it.startsWith("launch") })
        assertTrue("consume:other" in fake.calls)
        assertNull(billing.state.value.problem)
        assertFalse(billing.state.value.thanks, "an old purchase is not thanked as this one")
        assertTrue(billing.state.value.busy, "the second sheet is open")
    }

    @Test
    fun `buying with a cash payment, waiting for payment, then thanked when Play says it went through`() = runTest {
        val billing = started()
        billing.buy("supporter_499")
        advanceUntilIdle()
        fake.report(BillingCode.Ok, listOf(FakeBilling.step(PurchaseKind.Pending, product = "supporter_499")))
        advanceUntilIdle()
        assertEquals(SupporterStatus.Pending, billing.state.value.status)
        assertTrue(billing.state.value.waiting)
        assertFalse(billing.state.value.thanks)
        assertFalse(Entitlements.supporter, "pending is never owned")
        fake.report(BillingCode.Ok, listOf(FakeBilling.step(product = "supporter_499")))
        advanceUntilIdle()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertFalse(billing.state.value.waiting)
        assertTrue(billing.state.value.thanks)
    }

    @Test
    fun `a Supporter who gives again with cash keeps the badge and waits for the payment`() = runTest {
        records.record = SupporterRecord(gave = true, confirmedAtMs = clock - 30 * day, sinceMs = clock - 30 * day)
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.step(PurchaseKind.Pending)))
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(billing.state.value.waiting)
        assertEquals(clock - 30 * day, billing.state.value.sinceMs)
    }

    @Test
    fun `cancelling the sheet changes nothing and says nothing`() = runTest {
        val billing = started()
        billing.buy()
        advanceUntilIdle()
        fake.report(BillingCode.UserCanceled, emptyList())
        advanceUntilIdle()
        val ui = billing.state.value
        assertEquals(SupporterStatus.None, ui.status)
        assertFalse(ui.busy)
        assertNull(ui.problem)
        assertFalse(ui.thanks)
    }

    @Test
    fun `the sheet's failures are said in plain words`() = runTest {
        val billing = started()
        for ((code, problem) in listOf(
            BillingCode.NetworkError to BillingProblem.Network,
            BillingCode.ServiceUnavailable to BillingProblem.Service,
            BillingCode.DeveloperError to BillingProblem.Developer,
            BillingCode.ItemUnavailable to BillingProblem.Product,
            BillingCode.Error to BillingProblem.Failed,
        )) {
            fake.launchAnswer = code
            billing.buy()
            advanceUntilIdle()
            assertEquals(problem, billing.state.value.problem, "$code")
            assertFalse(billing.state.value.busy)
        }
        // Every answer the store has, by the listener too: never stuck busy, never a crash.
        for (code in BillingCode.entries) {
            fake.launchAnswer = BillingCode.Ok
            billing.buy()
            advanceUntilIdle()
            fake.report(code, emptyList())
            advanceUntilIdle()
            assertFalse(billing.state.value.busy, "$code")
            assertEquals(SupporterStatus.None, billing.state.value.status, "$code")
        }
    }

    @Test
    fun `a refund or a revoke of the legacy purchase removes it on the next check`() = runTest {
        records.record = SupporterRecord(owned = true, confirmedAtMs = clock - day, sinceMs = clock - 90 * day)
        fake.owned = PurchasesAnswer(BillingCode.Ok, emptyList())
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertFalse(Entitlements.supporter)
        assertEquals(0L, billing.state.value.sinceMs)
        assertEquals(SupporterRecord(owned = false, confirmedAtMs = clock), records.record)
    }

    @Test
    fun `a consumed step is gone from the store's list, and the badge stays (a refund of it cannot be seen)`() = runTest {
        records.record = SupporterRecord(gave = true, confirmedAtMs = clock - 400 * day, sinceMs = clock - 400 * day)
        fake.owned = PurchasesAnswer(BillingCode.Ok, emptyList())
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(Entitlements.supporter)
        assertEquals(clock - 400 * day, billing.state.value.sinceMs)
        assertEquals(SupporterRecord(gave = true, confirmedAtMs = clock, sinceMs = clock - 400 * day), records.record)
    }

    @Test
    fun `a legacy Supporter who also gave keeps the badge after the legacy refund`() = runTest {
        records.record = SupporterRecord(owned = true, gave = true, confirmedAtMs = clock - day, sinceMs = clock - 9 * day)
        fake.owned = PurchasesAnswer(BillingCode.Ok, emptyList())
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertEquals(clock - 9 * day, billing.state.value.sinceMs)
        assertFalse(records.record!!.owned)
    }

    @Test
    fun `after a reinstall only the legacy purchase comes back, a consumed step cannot`() = runTest {
        // A new install: no cache file, and Play lists only what is not consumed.
        fake.owned = PurchasesAnswer(BillingCode.Ok, emptyList())
        assertEquals(SupporterStatus.None, started().state.value.status)

        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, acknowledged = true)))
        records.record = null
        assertEquals(SupporterStatus.Supporter, started().state.value.status)
    }

    @Test
    fun `offline, the cached legacy Supporter keeps the badge for 7 days, then waits for Play`() = runTest {
        records.record = SupporterRecord(owned = true, confirmedAtMs = clock - 6 * day)
        fake.owned = PurchasesAnswer(BillingCode.NetworkError, emptyList())
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(billing.state.value.offered)
        assertEquals(SupporterRecord(owned = true, confirmedAtMs = clock - 6 * day), records.record, "the cache is not rewritten by a failed check")

        // Two days later, still offline: past the 7 days.
        clock += 2 * day
        billing.refresh()
        advanceUntilIdle()
        assertEquals(SupporterStatus.None, billing.state.value.status)

        // Online again: Play's answer brings it back.
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, acknowledged = true)))
        billing.refresh()
        advanceUntilIdle()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
    }

    @Test
    fun `offline, a step's honour badge has no time limit`() = runTest {
        records.record = SupporterRecord(gave = true, confirmedAtMs = clock - 300 * day, sinceMs = clock - 300 * day)
        fake.connectDefault = BillingCode.NetworkError
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
    }

    @Test
    fun `the cache shows before Play answers, so the badge does not pop in`() = runTest {
        records.record = SupporterRecord(owned = true, confirmedAtMs = clock - day)
        fake.connectDefault = BillingCode.BillingUnavailable
        val billing = started()
        // No Play now (a factory reset Play Store, a TV): the cached Supporter still sees the row and badge.
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(billing.state.value.offered)
        assertNull(billing.state.value.problem)
    }

    @Test
    fun `a return to the app asks again only when it is due`() = runTest {
        val billing = started()
        fake.calls.clear()
        assertNull(billing.refresh(), "a good answer a moment ago is trusted")
        clock += SupporterBilling.RECHECK_MS + 1
        billing.refresh()
        advanceUntilIdle()
        assertEquals(listOf("purchases"), fake.calls)
    }

    @Test
    fun `start runs once per process`() = runTest {
        val billing = started()
        assertNull(billing.start())
        assertEquals(1, fake.calls.count { it == "purchases" })
    }
}
