package com.tmplayer.data

import com.tmplayer.platform.Logger
import com.tmplayer.platform.ioDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * A store's answer codes, in our own names, so the rules below are tested without the store's
 * library (FakeBilling in the tests; Google Play's BillingClient in the Play build's adapter).
 */
enum class BillingCode {
    Ok,
    UserCanceled,
    ServiceUnavailable,
    ServiceDisconnected,
    ServiceTimeout,
    NetworkError,
    BillingUnavailable,
    FeatureNotSupported,
    ItemUnavailable,
    ItemAlreadyOwned,
    ItemNotOwned,
    DeveloperError,
    Error,
}

/** A purchase's state as the store reports it. */
enum class PurchaseKind { Purchased, Pending, Unspecified }

/** One purchase the store reports: the products it covers, its state, its token, whether it was acknowledged. */
data class StorePurchase(
    val products: List<String>,
    val kind: PurchaseKind,
    val token: String,
    val acknowledged: Boolean,
)

/**
 * The store's answer about the products asked for: each one it offers with its price in the
 * buyer's own currency, as the store words it. An id the store does not offer is missing (or null).
 */
data class ProductsAnswer(val code: BillingCode, val prices: Map<String, String?>)

/** The store's answer about what this account owns. */
data class PurchasesAnswer(val code: BillingCode, val purchases: List<StorePurchase>)

/**
 * What the Supporter logic needs from a store. Google Play's adapter lives in the Play build only
 * (`app/src/playlib`); every other build has no store, so nothing here ever runs there.
 */
interface BillingPort {
    /** Connects to the store, or answers at once when it is connected. */
    suspend fun connect(): BillingCode

    /** The products [ids] with their prices, in one ask; one the store does not offer is left out. */
    suspend fun products(ids: List<String>): ProductsAnswer

    /** Every one-time purchase this account holds in the store (a consumed one is no longer listed). */
    suspend fun purchases(): PurchasesAnswer

    /** Tells the store the purchase was granted, which it needs within 3 days or it refunds it. */
    suspend fun acknowledge(token: String): BillingCode

    /** Uses up a consumable purchase (which acknowledges it too), so the same product can be bought again. */
    suspend fun consume(token: String): BillingCode

    /** Opens the store's own purchase sheet for [id] over the app; the result comes to [setListener]'s listener. */
    fun launch(id: String): BillingCode

    /** Purchases the store reports by itself: the sheet's result, a pending payment that went through. */
    fun setListener(listener: (BillingCode, List<StorePurchase>) -> Unit)
}

/** Where the [SupporterRecord] is kept. */
interface SupporterRecordStore {
    fun read(): SupporterRecord?
    fun write(record: SupporterRecord)
}

/**
 * The record in one small file in a folder no backup reads (Android's `noBackupFilesDir`). A file
 * that is missing, too large or not a record reads as none; a failed write is logged and the app
 * goes on with what it knows in memory.
 */
class SupporterRecordFile(private val file: File) : SupporterRecordStore {
    override fun read(): SupporterRecord? = runCatching {
        if (!file.isFile || file.length() > SupporterRecord.MAX_CHARS) null else SupporterRecord.decode(file.readText())
    }.getOrNull()

    override fun write(record: SupporterRecord) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(record.encode())
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) error("rename failed")
            }
        }.onFailure { Logger.w(TAG, "Could not keep the Supporter state", it) }
    }

    private companion object {
        const val TAG = "Supporter"
    }
}

/** A failure the Supporter row says in plain words. */
enum class BillingProblem {
    /** No connection to the store. */
    Network,

    /** The store's service is not answering or timed out. */
    Service,

    /** The store refuses this copy of the app (a build not from the store, a wrong product setup). */
    Developer,

    /** The store does not offer the product (not active yet, not in this country). */
    Product,

    /** Anything else the store said no with. */
    Failed,
}

/**
 * One product the Supporter logic knows. A [consumable] one is a sponsor step that is sold and can
 * be bought again any number of times; a non-consumable one is only restored (the grandfathered
 * `supporter` purchase, no longer sold).
 */
data class SupporterProduct(val id: String, val consumable: Boolean)

/**
 * One step of the sponsor slider on Play: the product and the store's own words for its price in
 * the buyer's currency, or null while the store does not offer it (not created, not active, not in
 * this country, below the country's lowest price). A step without a price is drawn as not offered.
 */
data class SupporterStep(val id: String, val price: String? = null)

/**
 * What the Supporter row, the sponsor sheet and the thank-you screen draw.
 *
 * [offered]: the row is shown at all. False until the store answers, and for good on a device
 * without Google Play (a TV without Play: the row is never drawn). [steps] are the sponsor steps in
 * slider order with the store's own prices, never a number of ours; [price] is the price of
 * [SupporterBilling.DEFAULT_STEP], the one the Settings row buys. [busy] while the store is asked
 * or its sheet is open. [waiting] while a purchase waits for payment (a Supporter who gives again
 * with cash keeps the badge and waits too). [thanks] once a purchase made in this session went
 * through: the calm thank-you screen, shown once; [thanksToken] is that purchase, consumed when
 * the screen closes ([SupporterBilling.consumeAfterThanks]). [sinceMs] is when this device first
 * saw the badge, 0 without one.
 */
data class SupporterUi(
    val offered: Boolean = false,
    val status: SupporterStatus = SupporterStatus.None,
    val price: String? = null,
    val busy: Boolean = false,
    val problem: BillingProblem? = null,
    val thanks: Boolean = false,
    val steps: List<SupporterStep> = emptyList(),
    val waiting: Boolean = false,
    val thanksToken: String? = null,
    val sinceMs: Long = 0L,
)

/**
 * The Supporter purchases over any [BillingPort]. They unlock nothing; the state only draws a
 * thank-you and a badge.
 *
 * Products ([PRODUCTS]): the sponsor steps [STEPS] are consumable, so a Supporter can give again any
 * number of times; the grandfathered `supporter` ([LEGACY_ID]) is a non-consumable that is only
 * restored, never sold again. An id the store reports that is not in [products] is ignored.
 *
 * - **Start:** the cached record is shown at once (no badge popping in later), then the store is
 *   connected with retries ([CONNECT_TRIES], doubling from [FIRST_RETRY_MS]), the step prices are
 *   asked for in one call and the purchases are restored.
 * - **Purchased:** granted and cached. Every paid purchase is acknowledged (on every start too,
 *   while one is not: the store refunds an unacknowledged purchase after 3 days). A step is then
 *   consumed: one bought here only after its thank-you screen closed ([consumeAfterThanks]), any
 *   other at once, so one still unconsumed from an earlier run (the app closed on the thank-you)
 *   is consumed on the next start.
 * - **Pending:** shown as waiting for payment, never granted.
 * - **Unspecified:** ignored.
 * - **Gone from the store's list:** only the legacy `supporter` purchase loses its badge (refunded,
 *   revoked). A consumed step is never listed again, so its badge is a local honour record with a
 *   "since" date ([SupporterRecord.gave]): a refund of it cannot be seen, which is fine because
 *   nothing is locked.
 * - **Reinstall or another device:** the legacy `supporter` restores from the store; a consumed
 *   step cannot (the store keeps no record of it for the app to read), so its badge is gone.
 * - **The store cannot be asked:** the cache stands in, the legacy purchase for 7 days
 *   ([SupporterCache]); each return to the app asks again.
 * - **No store on the device** ([BillingCode.BillingUnavailable] on connect): nothing is offered.
 *
 * Nothing here talks to Telegram, and nothing changes what Telegram shows (its sponsored messages
 * stay on for everyone, API terms 3.3).
 */
class SupporterBilling(
    private val port: BillingPort,
    private val cache: SupporterRecordStore,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** Where the cache file is read and written; the tests give it their own scheduler. */
    private val io: CoroutineDispatcher = ioDispatcher,
    products: List<SupporterProduct> = PRODUCTS,
) {
    private val stepIds: List<String> = products.filter { it.consumable && it.id.isNotBlank() }.map { it.id }.distinct()
    private val keptIds: Set<String> = products.filter { !it.consumable && it.id.isNotBlank() }.map { it.id }.toSet() - stepIds.toSet()

    private val ui = MutableStateFlow(SupporterUi(steps = stepIds.map { SupporterStep(it) }))
    val state: StateFlow<SupporterUi> = ui.asStateFlow()

    private val lock = Mutex()
    private var connected = false
    private var started = false
    private var lastCheckMs = 0L
    private var lastCheckOk = false

    /** The last record read or written; it stands in when a write to disk failed. */
    private var record: SupporterRecord? = null

    /** The viewer opened the store's sheet in this process: a purchase that goes through is thanked. */
    private var launched = false

    /** Step purchases the store listed in this process and not consumed yet: the only tokens [consumeAfterThanks] consumes. */
    private val stepTokens = HashSet<String>()

    init {
        port.setListener { code, purchases -> scope.launch { onStoreUpdate(code, purchases) } }
    }

    /** Shows the cache, then asks the store. Once per process. */
    fun start(): Job? {
        if (started) return null
        started = true
        return scope.launch {
            record = readCache()
            show(record)
            if (ui.value.status == SupporterStatus.Supporter) ui.update { it.copy(offered = true) }
            lock.withLock { sync() }
        }
    }

    /** The app came back to the front: asks again when the last answer failed, is old, or a payment waits. */
    fun refresh(): Job? {
        if (!started) return null
        val current = ui.value
        val due = !lastCheckOk || current.waiting || current.busy ||
            now() - lastCheckMs !in 0..RECHECK_MS
        if (!due) return null
        return scope.launch { lock.withLock { sync() } }
    }

    /** The row was pressed after a failure: everything is asked again, the connection included. */
    fun retry(): Job = scope.launch {
        lock.withLock {
            ui.update { it.copy(problem = null, busy = true) }
            sync()
            ui.update { it.copy(busy = false) }
        }
    }

    /**
     * "Sponsor": opens the store's sheet for the step [productId]. A Supporter can give again. Does
     * nothing for an id that is not a step (the legacy `supporter` included) or while a purchase is
     * under way.
     */
    fun buy(productId: String = DEFAULT_STEP): Job = scope.launch {
        lock.withLock {
            if (productId !in stepIds) {
                Logger.w(TAG, "Not a sponsor step, nothing to buy: $productId")
                return@withLock
            }
            if (ui.value.busy) return@withLock
            ui.update { it.copy(busy = true, problem = null) }
            if (!ensureConnected()) {
                ui.update { it.copy(busy = false, problem = it.problem ?: BillingProblem.Service) }
                return@withLock
            }
            if (priceOf(productId) == null) loadProducts()
            if (priceOf(productId) == null) {
                ui.update { it.copy(busy = false, problem = BillingProblem.Product) }
                return@withLock
            }
            // An earlier gift of the same step that is still unconsumed blocks the sheet: the
            // restore consumes it, then the sheet is opened once more.
            for (attempt in 1..2) {
                when (val code = guard(BillingCode.Error) { port.launch(productId) }) {
                    // The sheet is open; its result comes to onStoreUpdate.
                    BillingCode.Ok -> {
                        launched = true
                        return@withLock
                    }
                    BillingCode.UserCanceled -> break
                    BillingCode.ItemAlreadyOwned -> {
                        restore()
                        if (attempt == 2) ui.update { it.copy(problem = BillingProblem.Failed) }
                    }
                    else -> {
                        if (code == BillingCode.ServiceDisconnected) connected = false
                        ui.update { it.copy(problem = problemOf(code)) }
                        break
                    }
                }
            }
            ui.update { it.copy(busy = false) }
        }
    }

    /** The thank-you screen was closed: it is not shown again, and the purchase it thanked is consumed. */
    fun thanked() {
        val token = ui.value.thanksToken
        ui.update { it.copy(thanks = false, thanksToken = null) }
        if (token != null) consumeAfterThanks(token)
    }

    /**
     * The thank-you for the step purchase [token] was shown: the purchase is consumed, so the same
     * step can be bought again. A token that is not a step purchase the store listed in this run
     * (the legacy `supporter`, anything else) is never consumed. A failed consume is asked again
     * on the next start.
     */
    fun consumeAfterThanks(token: String): Job = scope.launch {
        lock.withLock {
            if (ui.value.thanksToken == token) ui.update { it.copy(thanks = false, thanksToken = null) }
            if (token !in stepTokens) {
                Logger.w(TAG, "Not a sponsor step purchase of this run: not consumed")
                return@withLock
            }
            consume(token)
        }
    }

    private suspend fun onStoreUpdate(code: BillingCode, purchases: List<StorePurchase>) {
        lock.withLock {
            when (code) {
                BillingCode.Ok -> apply(purchases, complete = false)
                BillingCode.UserCanceled -> launched = false
                BillingCode.ItemAlreadyOwned -> restore()
                else -> {
                    launched = false
                    if (code == BillingCode.ServiceDisconnected) connected = false
                    ui.update { it.copy(problem = problemOf(code)) }
                }
            }
            ui.update { it.copy(busy = false) }
        }
    }

    /** Connect, prices, purchases. Called under [lock]. */
    private suspend fun sync() {
        if (!ensureConnected()) {
            // The cache stands in while the store cannot be asked.
            show(record)
            lastCheckOk = false
            lastCheckMs = now()
            return
        }
        if (ui.value.steps.all { it.price == null }) loadProducts()
        restore()
        ui.update { it.copy(busy = if (launched) it.busy else false) }
    }

    private suspend fun ensureConnected(): Boolean {
        if (connected) return true
        var wait = FIRST_RETRY_MS
        for (attempt in 1..CONNECT_TRIES) {
            when (val code = guard(BillingCode.Error) { port.connect() }) {
                BillingCode.Ok -> {
                    connected = true
                    ui.update { it.copy(offered = true, problem = if (it.problem == BillingProblem.Service || it.problem == BillingProblem.Network) null else it.problem) }
                    return true
                }
                // No store on this device (a TV without Google Play), or one too old: nothing to
                // offer, and asking again will not change it. A cached Supporter keeps the row.
                BillingCode.BillingUnavailable, BillingCode.FeatureNotSupported -> {
                    Logger.i(TAG, "No billing on this device ($code)")
                    ui.update { it.copy(offered = it.status == SupporterStatus.Supporter, problem = null) }
                    return false
                }
                // The store refusing the app on the FIRST answer is real. After an attempt that timed
                // out it is Play saying "already connecting" (a slow TV, the first start): that is a
                // store that is slow, so it is tried again and ends as a service problem, never as
                // "the store refused this app".
                BillingCode.DeveloperError -> if (attempt == 1) {
                    Logger.w(TAG, "The store refused this app ($code)")
                    ui.update { it.copy(offered = true, problem = BillingProblem.Developer) }
                    return false
                } else {
                    Logger.i(TAG, "Store still connecting ($code), try $attempt of $CONNECT_TRIES")
                    if (attempt == CONNECT_TRIES) {
                        ui.update { it.copy(offered = true, problem = BillingProblem.Service) }
                    } else {
                        pause(wait)
                        wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
                    }
                }
                else -> {
                    Logger.i(TAG, "Store not reachable ($code), try $attempt of $CONNECT_TRIES")
                    if (attempt == CONNECT_TRIES) {
                        ui.update { it.copy(offered = true, problem = problemOf(code)) }
                    } else {
                        pause(wait)
                        wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
                    }
                }
            }
        }
        return false
    }

    private fun priceOf(id: String): String? = ui.value.steps.firstOrNull { it.id == id }?.price

    /** Every step's price in one ask. The store's words are kept short and blank ones read as not offered. */
    private suspend fun loadProducts() {
        if (stepIds.isEmpty()) return
        val answer = guard(ProductsAnswer(BillingCode.Error, emptyMap())) { port.products(stepIds) }
        if (answer.code != BillingCode.Ok) {
            if (answer.code == BillingCode.ServiceDisconnected) connected = false
            ui.update { it.copy(problem = if (it.status == SupporterStatus.Supporter) null else problemOf(answer.code)) }
            return
        }
        val steps = stepIds.map { id ->
            val words = answer.prices[id]?.trim()?.takeIf { it.isNotEmpty() }
            SupporterStep(id, words?.take(MAX_PRICE_CHARS))
        }
        val missing = steps.filter { it.price == null }.map { it.id }
        if (missing.isNotEmpty()) Logger.w(TAG, "The store does not offer $missing")
        val none = missing.size == steps.size
        ui.update {
            it.copy(
                steps = steps,
                price = steps.firstOrNull { step -> step.id == DEFAULT_STEP }?.price,
                offered = !none || it.status == SupporterStatus.Supporter,
                problem = when {
                    none && it.status != SupporterStatus.Supporter -> BillingProblem.Product
                    it.problem == BillingProblem.Product -> null
                    else -> it.problem
                },
            )
        }
    }

    /** Asks the store what this account owns and takes its word for it. Called under [lock]. */
    private suspend fun restore() {
        val answer = guard(PurchasesAnswer(BillingCode.Error, emptyList())) { port.purchases() }
        lastCheckMs = now()
        if (answer.code != BillingCode.Ok) {
            if (answer.code == BillingCode.ServiceDisconnected) connected = false
            lastCheckOk = false
            show(record)
            return
        }
        lastCheckOk = true
        apply(answer.purchases, complete = true)
    }

    /**
     * The store's purchases. [complete] is a full list (a restore), where a missing legacy purchase
     * means it was refunded, revoked or never made; an update from the sheet lists only what
     * changed. A missing step means nothing: a consumed one is never listed again.
     */
    private suspend fun apply(purchases: List<StorePurchase>, complete: Boolean) {
        val mine = purchases.filter { p -> p.products.any { it in stepIds || it in keptIds } }
        val paid = mine.filter { it.kind == PurchaseKind.Purchased }
        // A purchase that names the legacy product is never consumed, whatever else it names.
        val keptPaid = paid.filter { p -> p.products.any { it in keptIds } }
        val stepPaid = paid.filter { p -> p.products.none { it in keptIds } && p.token.isNotBlank() }
        val waiting = mine.any { it.kind == PurchaseKind.Pending }
        if (!complete && paid.isEmpty() && !waiting) {
            // An update with only an unspecified purchase, or about another product: nothing changes.
            mine.forEach { Logger.i(TAG, "Purchase in state ${it.kind}: nothing granted") }
            return
        }

        val before = record ?: SupporterRecord()
        val hadBadge = SupporterCache.status(before, now()) == SupporterStatus.Supporter
        val owned = keptPaid.isNotEmpty() || (!complete && before.owned && SupporterCache.fresh(before, now()))
        val gave = before.gave || stepPaid.isNotEmpty()
        val since = when {
            !owned && !gave -> 0L
            hadBadge && before.sinceMs > 0 -> before.sinceMs
            else -> now()
        }
        writeCache(SupporterRecord(owned = owned, pending = waiting, confirmedAtMs = now(), gave = gave, sinceMs = since))
        show(record)

        val fresh = stepPaid.filter { it.token !in stepTokens }
        stepPaid.forEach { stepTokens += it.token }
        // Only a step is sold, so only a step bought from the sheet in this run is thanked.
        if (launched && fresh.isNotEmpty()) {
            launched = false
            ui.update { it.copy(thanks = true, thanksToken = fresh.first().token) }
        }

        for (purchase in keptPaid + stepPaid) {
            if (!purchase.acknowledged && purchase.token.isNotBlank()) acknowledge(purchase.token)
        }
        val holding = ui.value.thanksToken
        for (purchase in stepPaid) {
            if (purchase.token != holding) consume(purchase.token)
        }
    }

    /** The next start asks again when this fails: the store lists the purchase as not acknowledged until it is. */
    private suspend fun acknowledge(token: String) {
        retrying("Acknowledge") { port.acknowledge(token) }
    }

    private suspend fun consume(token: String) {
        // A consumed purchase is gone from the store; the next start asks again for one that is not.
        if (retrying("Consume") { port.consume(token) }) stepTokens -= token
    }

    /**
     * Runs [call] up to [ACK_TRIES] times with a doubling wait. True once the store took it, or when
     * it is already done or not the store's to do ([BillingCode.ItemNotOwned], a developer error).
     */
    private suspend fun retrying(what: String, call: suspend () -> BillingCode): Boolean {
        var wait = FIRST_RETRY_MS
        for (attempt in 1..ACK_TRIES) {
            val code = guard(BillingCode.Error) { call() }
            if (code == BillingCode.Ok) return true
            Logger.w(TAG, "$what failed ($code), try $attempt of $ACK_TRIES")
            if (code == BillingCode.ServiceDisconnected) connected = false
            // Already done elsewhere, or a purchase the store no longer has: nothing to retry.
            if (code == BillingCode.ItemNotOwned || code == BillingCode.DeveloperError) return true
            if (attempt < ACK_TRIES) {
                pause(wait)
                wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
            }
        }
        return false
    }

    /** The cache file is read and written off the main thread (the billing scope runs on it, StrictMode disk rules). */
    private suspend fun readCache(): SupporterRecord? = withContext(io) { cache.read() }

    private suspend fun writeCache(next: SupporterRecord) {
        record = next
        withContext(io) { cache.write(next) }
    }

    /** Draws what [record] says now: the badge, a payment that waits, the "since" date. */
    private fun show(record: SupporterRecord?) {
        val status = SupporterCache.status(record, now())
        val waiting = record != null && record.pending && SupporterCache.fresh(record, now())
        val since = if (status == SupporterStatus.Supporter) record?.sinceMs ?: 0L else 0L
        ui.update {
            it.copy(status = status, waiting = waiting, sinceMs = since, offered = it.offered || status == SupporterStatus.Supporter)
        }
        Entitlements.update(status)
    }

    /** A store call that throws is a failed answer, never a crash; a cancelled job stays cancelled. */
    private inline fun <T> guard(failed: T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Logger.w(TAG, "Store call failed", e)
        failed
    }

    companion object {
        /**
         * The grandfathered one-time, non-consumable product, sold before the sponsor steps: still
         * restored on every start and after a reinstall, never sold again.
         */
        const val LEGACY_ID = "supporter"

        /**
         * The sponsor steps in slider order, consumable one-time products created in the Play
         * Console (docs/distribution/play-console-setup.md). The ids are permanent.
         */
        val STEPS: List<String> = listOf("supporter_49", "supporter_99", "supporter_199", "supporter_499")

        /** The step the slider starts on and the Settings row buys. */
        const val DEFAULT_STEP = "supporter_99"

        val PRODUCTS: List<SupporterProduct> =
            STEPS.map { SupporterProduct(it, consumable = true) } + SupporterProduct(LEGACY_ID, consumable = false)

        const val CONNECT_TRIES = 5
        const val ACK_TRIES = 3
        const val FIRST_RETRY_MS = 1_000L
        const val MAX_RETRY_MS = 30_000L

        /** A good answer is trusted this long before a return to the app asks again. */
        const val RECHECK_MS = 60L * 60 * 1000

        /** More than any price a store words; a longer one is cut, never drawn across the screen. */
        const val MAX_PRICE_CHARS = 32

        private const val TAG = "Supporter"

        fun problemOf(code: BillingCode): BillingProblem = when (code) {
            BillingCode.NetworkError -> BillingProblem.Network
            BillingCode.ServiceUnavailable, BillingCode.ServiceDisconnected, BillingCode.ServiceTimeout -> BillingProblem.Service
            BillingCode.DeveloperError -> BillingProblem.Developer
            BillingCode.ItemUnavailable -> BillingProblem.Product
            else -> BillingProblem.Failed
        }
    }
}
