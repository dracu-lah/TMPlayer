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
 * Google Play's BillingClient, so every state of the Supporter purchase is held without Play
 * (no emulator can buy without a signed in Play Store).
 */
class FakeBilling : BillingPort {
    val connects = ArrayDeque<BillingCode>()
    var connectDefault = BillingCode.Ok
    var product = ProductAnswer(BillingCode.Ok, "₹89.00")
    var owned = PurchasesAnswer(BillingCode.Ok, emptyList())
    val acks = ArrayDeque<BillingCode>()
    var launchAnswer = BillingCode.Ok
    var throwOnEverything = false

    val calls = mutableListOf<String>()
    private var listener: ((BillingCode, List<StorePurchase>) -> Unit)? = null

    override suspend fun connect(): BillingCode {
        calls += "connect"
        if (throwOnEverything) throw IllegalStateException("no store")
        return connects.removeFirstOrNull() ?: connectDefault
    }

    override suspend fun product(id: String): ProductAnswer {
        calls += "product:$id"
        if (throwOnEverything) throw IllegalStateException("no store")
        return product
    }

    override suspend fun purchases(): PurchasesAnswer {
        calls += "purchases"
        if (throwOnEverything) throw IllegalStateException("no store")
        return owned
    }

    override suspend fun acknowledge(token: String): BillingCode {
        calls += "ack:$token"
        return acks.removeFirstOrNull() ?: BillingCode.Ok
    }

    override fun launch(id: String): BillingCode {
        calls += "launch:$id"
        if (throwOnEverything) throw IllegalStateException("no store")
        return launchAnswer
    }

    override fun setListener(listener: (BillingCode, List<StorePurchase>) -> Unit) {
        this.listener = listener
    }

    /** What Play reports by itself: the sheet's result, a pending payment that went through. */
    fun report(code: BillingCode, purchases: List<StorePurchase>) {
        listener?.invoke(code, purchases)
    }

    companion object {
        fun purchase(kind: PurchaseKind, acknowledged: Boolean = false, product: String = SupporterBilling.PRODUCT_ID, token: String = "token-1") =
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
 * The one-time Supporter purchase over [FakeBilling] (T10b): every purchase state Play has, its
 * acknowledgement, restore, refund, the store offline or missing, and the failures said in plain
 * words. Nothing here can lock a feature: the state only draws a badge.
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
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertFalse(billing.state.value.busy)
    }

    @Test
    fun `connecting retries with a growing wait, then offers the price from Play`() = runTest {
        fake.connects.addAll(listOf(BillingCode.ServiceUnavailable, BillingCode.ServiceDisconnected))
        val billing = started()
        assertEquals(listOf(1_000L, 2_000L), pauses)
        val ui = billing.state.value
        assertTrue(ui.offered)
        assertEquals("₹89.00", ui.price, "Play's own words for the price, never a number of ours")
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
    fun `a product Play does not offer says so, and buying does not open a sheet`() = runTest {
        fake.product = ProductAnswer(BillingCode.Ok, null)
        val billing = started()
        assertEquals(BillingProblem.Product, billing.state.value.problem)
        billing.buy()
        advanceUntilIdle()
        assertTrue(fake.calls.none { it.startsWith("launch") })
        assertEquals(BillingProblem.Product, billing.state.value.problem)
    }

    @Test
    fun `restored on start, an acknowledged purchase is granted and not acknowledged again`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, acknowledged = true)))
        val billing = started()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(Entitlements.supporter)
        assertTrue(fake.calls.none { it.startsWith("ack") })
        assertEquals(SupporterRecord(owned = true, confirmedAtMs = clock), records.record)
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
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Pending)))
        val billing = started()
        assertEquals(SupporterStatus.Pending, billing.state.value.status)
        assertFalse(Entitlements.supporter)
        assertTrue(fake.calls.none { it.startsWith("ack") }, "a pending purchase is not acknowledged")
        assertEquals(SupporterRecord(owned = false, pending = true, confirmedAtMs = clock), records.record)
    }

    @Test
    fun `an unspecified purchase grants nothing`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Unspecified)))
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertFalse(Entitlements.supporter)
    }

    @Test
    fun `another product's purchase grants nothing`() = runTest {
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, product = "something_else")))
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
    }

    @Test
    fun `buying, the sheet opens, the purchase is granted, acknowledged and thanked once`() = runTest {
        val billing = started()
        billing.buy()
        advanceUntilIdle()
        assertTrue("launch:supporter" in fake.calls)
        assertTrue(billing.state.value.busy, "busy while Play's sheet is open")
        fake.report(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, token = "new")))
        advanceUntilIdle()
        val ui = billing.state.value
        assertEquals(SupporterStatus.Supporter, ui.status)
        assertTrue(ui.thanks)
        assertFalse(ui.busy)
        assertTrue("ack:new" in fake.calls)
        billing.thanked()
        assertFalse(billing.state.value.thanks)
        // A Supporter has nothing to buy.
        fake.calls.clear()
        billing.buy()
        advanceUntilIdle()
        assertTrue(fake.calls.isEmpty())
    }

    @Test
    fun `buying with a cash payment, waiting for payment, then thanked when Play says it went through`() = runTest {
        val billing = started()
        billing.buy()
        advanceUntilIdle()
        fake.report(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Pending)))
        advanceUntilIdle()
        assertEquals(SupporterStatus.Pending, billing.state.value.status)
        assertFalse(billing.state.value.thanks)
        fake.report(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased)))
        advanceUntilIdle()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertTrue(billing.state.value.thanks)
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
    }

    @Test
    fun `already owned (bought on another device) restores instead of failing`() = runTest {
        val billing = started()
        fake.launchAnswer = BillingCode.ItemAlreadyOwned
        fake.owned = PurchasesAnswer(BillingCode.Ok, listOf(FakeBilling.purchase(PurchaseKind.Purchased, acknowledged = true)))
        billing.buy()
        advanceUntilIdle()
        assertEquals(SupporterStatus.Supporter, billing.state.value.status)
        assertNull(billing.state.value.problem)
    }

    @Test
    fun `a refund or a revoke removes it on the next check`() = runTest {
        records.record = SupporterRecord(owned = true, confirmedAtMs = clock - day)
        fake.owned = PurchasesAnswer(BillingCode.Ok, emptyList())
        val billing = started()
        assertEquals(SupporterStatus.None, billing.state.value.status)
        assertFalse(Entitlements.supporter)
        assertEquals(SupporterRecord(owned = false, confirmedAtMs = clock), records.record)
    }

    @Test
    fun `offline, the cached Supporter keeps the badge for 7 days, then waits for Play`() = runTest {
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
