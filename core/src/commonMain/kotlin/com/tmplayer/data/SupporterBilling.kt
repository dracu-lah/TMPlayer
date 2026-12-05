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

/** The store's answer about the product: its price in the buyer's own currency, as the store words it. */
data class ProductAnswer(val code: BillingCode, val formattedPrice: String?)

/** The store's answer about what this account owns. */
data class PurchasesAnswer(val code: BillingCode, val purchases: List<StorePurchase>)

/**
 * What the Supporter logic needs from a store. Google Play's adapter lives in the Play build only
 * (`app/src/playlib`); every other build has no store, so nothing here ever runs there.
 */
interface BillingPort {
    /** Connects to the store, or answers at once when it is connected. */
    suspend fun connect(): BillingCode

    /** The product [id] with its price, or a null price with [BillingCode.Ok] when the store does not offer it. */
    suspend fun product(id: String): ProductAnswer

    /** Every one-time purchase this account holds in the store. */
    suspend fun purchases(): PurchasesAnswer

    /** Tells the store the purchase was granted, which it needs within 3 days or it refunds it. */
    suspend fun acknowledge(token: String): BillingCode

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
 * What the Supporter row and the thank-you screen draw.
 *
 * [offered]: the row is shown at all. False until the store answers, and for good on a device
 * without Google Play (a TV without Play: the row is never drawn). [price] is the store's own
 * words for the price in the buyer's currency, never a number of ours. [busy] while the store is
 * asked or its sheet is open. [thanks] once a purchase made in this session went through: the calm
 * thank-you screen, shown once.
 */
data class SupporterUi(
    val offered: Boolean = false,
    val status: SupporterStatus = SupporterStatus.None,
    val price: String? = null,
    val busy: Boolean = false,
    val problem: BillingProblem? = null,
    val thanks: Boolean = false,
)

/**
 * The one-time Supporter purchase (T10b, product [PRODUCT_ID], a non-consumable one-time product),
 * over any [BillingPort]. It unlocks nothing; the state only draws a thank-you and a badge.
 *
 * - **Start:** the cached record is shown at once (no badge popping in later), then the store is
 *   connected with retries ([CONNECT_TRIES], doubling from [FIRST_RETRY_MS]), the price is asked
 *   for and the purchases are restored.
 * - **Purchased:** granted, cached, and acknowledged (on every start too, while one is not: the
 *   store refunds an unacknowledged purchase after 3 days).
 * - **Pending:** shown as waiting for payment, never granted.
 * - **Unspecified:** ignored.
 * - **Gone from the store's list** (refunded, revoked, never bought): the badge goes.
 * - **The store cannot be asked:** the cache stands in for 7 days ([SupporterCache]); each return
 *   to the app asks again.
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
) {
    private val ui = MutableStateFlow(SupporterUi())
    val state: StateFlow<SupporterUi> = ui.asStateFlow()

    private val lock = Mutex()
    private var connected = false
    private var started = false
    private var lastCheckMs = 0L
    private var lastCheckOk = false

    /** The viewer opened the store's sheet in this process: a purchase that goes through is thanked. */
    private var launched = false

    init {
        port.setListener { code, purchases -> scope.launch { onStoreUpdate(code, purchases) } }
    }

    /** Shows the cache, then asks the store. Once per process. */
    fun start(): Job? {
        if (started) return null
        started = true
        return scope.launch {
            val cached = SupporterCache.status(readCache(), now())
            publish(cached)
            if (cached == SupporterStatus.Supporter) ui.update { it.copy(offered = true) }
            lock.withLock { sync() }
        }
    }

    /** The app came back to the front: asks again when the last answer failed, is old, or a payment waits. */
    fun refresh(): Job? {
        if (!started) return null
        val current = ui.value
        val due = !lastCheckOk || current.status == SupporterStatus.Pending || current.busy ||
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

    /** "Say thanks": opens the store's sheet. Does nothing for a Supporter or while a purchase is under way. */
    fun buy(): Job = scope.launch {
        lock.withLock {
            val current = ui.value
            if (current.status == SupporterStatus.Supporter || current.busy) return@withLock
            ui.update { it.copy(busy = true, problem = null) }
            if (!ensureConnected()) {
                ui.update { it.copy(busy = false, problem = it.problem ?: BillingProblem.Service) }
                return@withLock
            }
            if (ui.value.price == null) loadProduct()
            if (ui.value.price == null) {
                ui.update { it.copy(busy = false, problem = it.problem ?: BillingProblem.Product) }
                return@withLock
            }
            when (val code = guard(BillingCode.Error) { port.launch(PRODUCT_ID) }) {
                // The sheet is open; its result comes to onStoreUpdate.
                BillingCode.Ok -> launched = true
                BillingCode.UserCanceled -> ui.update { it.copy(busy = false) }
                BillingCode.ItemAlreadyOwned -> {
                    restore()
                    ui.update { it.copy(busy = false) }
                }
                else -> {
                    if (code == BillingCode.ServiceDisconnected) connected = false
                    ui.update { it.copy(busy = false, problem = problemOf(code)) }
                }
            }
        }
    }

    /** The thank-you screen was closed: it is not shown again. */
    fun thanked() {
        ui.update { it.copy(thanks = false) }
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

    /** Connect, price, purchases. Called under [lock]. */
    private suspend fun sync() {
        if (!ensureConnected()) {
            // The cache stands in while the store cannot be asked.
            publish(SupporterCache.status(readCache(), now()))
            lastCheckOk = false
            lastCheckMs = now()
            return
        }
        if (ui.value.price == null) loadProduct()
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

    private suspend fun loadProduct() {
        val answer = guard(ProductAnswer(BillingCode.Error, null)) { port.product(PRODUCT_ID) }
        when {
            answer.code == BillingCode.Ok && answer.formattedPrice.isNullOrBlank() -> {
                Logger.w(TAG, "The store does not offer $PRODUCT_ID")
                ui.update { it.copy(price = null, problem = if (it.status == SupporterStatus.Supporter) null else BillingProblem.Product) }
            }
            answer.code == BillingCode.Ok -> ui.update { it.copy(price = answer.formattedPrice?.take(MAX_PRICE_CHARS)) }
            else -> {
                if (answer.code == BillingCode.ServiceDisconnected) connected = false
                ui.update { it.copy(problem = if (it.status == SupporterStatus.Supporter) null else problemOf(answer.code)) }
            }
        }
    }

    /** Asks the store what this account owns and takes its word for it. Called under [lock]. */
    private suspend fun restore() {
        val answer = guard(PurchasesAnswer(BillingCode.Error, emptyList())) { port.purchases() }
        lastCheckMs = now()
        if (answer.code != BillingCode.Ok) {
            if (answer.code == BillingCode.ServiceDisconnected) connected = false
            lastCheckOk = false
            publish(SupporterCache.status(readCache(), now()))
            return
        }
        lastCheckOk = true
        apply(answer.purchases, complete = true)
    }

    /**
     * The store's purchases. [complete] is a full list (a restore), where a missing purchase means
     * it was refunded, revoked or never made; an update from the sheet lists only what changed.
     */
    private suspend fun apply(purchases: List<StorePurchase>, complete: Boolean) {
        val mine = purchases.filter { PRODUCT_ID in it.products }
        val paid = mine.firstOrNull { it.kind == PurchaseKind.Purchased }
        val waiting = mine.firstOrNull { it.kind == PurchaseKind.Pending }
        when {
            paid != null -> grant(paid)
            waiting != null -> {
                writeCache(SupporterRecord(owned = false, pending = true, confirmedAtMs = now()))
                publish(SupporterStatus.Pending)
            }
            complete -> {
                writeCache(SupporterRecord(owned = false, pending = false, confirmedAtMs = now()))
                publish(SupporterStatus.None)
            }
            // An update with only an unspecified purchase, or about another product: nothing changes.
            else -> mine.forEach { Logger.i(TAG, "Purchase in state ${it.kind}: nothing granted") }
        }
    }

    private suspend fun grant(purchase: StorePurchase) {
        val before = ui.value.status
        writeCache(SupporterRecord(owned = true, confirmedAtMs = now()))
        publish(SupporterStatus.Supporter)
        if (launched && before != SupporterStatus.Supporter) {
            launched = false
            ui.update { it.copy(thanks = true) }
        }
        if (!purchase.acknowledged) acknowledge(purchase.token)
    }

    private suspend fun acknowledge(token: String) {
        var wait = FIRST_RETRY_MS
        for (attempt in 1..ACK_TRIES) {
            val code = guard(BillingCode.Error) { port.acknowledge(token) }
            if (code == BillingCode.Ok) return
            Logger.w(TAG, "Acknowledge failed ($code), try $attempt of $ACK_TRIES")
            // A purchase already acknowledged elsewhere, or one the store no longer has: nothing to retry.
            if (code == BillingCode.ItemNotOwned || code == BillingCode.DeveloperError) return
            if (attempt < ACK_TRIES) {
                pause(wait)
                wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
            }
        }
        // The next start asks again: the store lists the purchase as not acknowledged until it is.
    }

    /** The cache file is read and written off the main thread (the billing scope runs on it, StrictMode disk rules). */
    private suspend fun readCache(): SupporterRecord? = withContext(io) { cache.read() }

    private suspend fun writeCache(record: SupporterRecord) = withContext(io) { cache.write(record) }

    private fun publish(status: SupporterStatus) {
        ui.update { it.copy(status = status, offered = it.offered || status == SupporterStatus.Supporter) }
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
        /** The one in-app product, as created in the Play Console (docs/distribution/play-console-setup.md). */
        const val PRODUCT_ID = "supporter"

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
