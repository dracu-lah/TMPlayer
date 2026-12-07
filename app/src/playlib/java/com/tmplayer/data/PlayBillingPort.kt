package com.tmplayer.data

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference

/**
 * Google Play Billing behind [BillingPort], in the Play build only (and in the unit tests of every
 * build, like [PlayStoreUpdates]). One client for the process, with Play's own reconnection on and
 * pending payments allowed for one-time products, so a cash or bank payment waits as "pending".
 * The sponsor steps are consumable in-app products and the legacy `supporter` a non-consumable
 * one; both are INAPP to Play, which only [SupporterBilling] tells apart (it consumes the steps).
 *
 * A device without the Play Store answers [BillingCode.BillingUnavailable] on connect, and the
 * Supporter row is never drawn there. Nothing here throws to its caller.
 */
class PlayBillingPort(context: Context) : BillingPort {
    @Volatile
    private var listener: ((BillingCode, List<StorePurchase>) -> Unit)? = null

    @Volatile
    private var activity: WeakReference<Activity>? = null

    /** The last details Play gave for each product, which the purchase sheet needs. */
    private val details = HashMap<String, ProductDetails>()

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases -> listener?.invoke(code(result), purchases.orEmpty().map(::toStore)) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** The activity the purchase sheet opens over; MainActivity sets it while it is created. */
    fun attach(activity: Activity?) {
        this.activity = activity?.let(::WeakReference)
    }

    override fun setListener(listener: (BillingCode, List<StorePurchase>) -> Unit) {
        this.listener = listener
    }

    /** The connection being made, so a second ask while Play is still answering the first waits for it. */
    private var connecting: CompletableDeferred<BillingCode>? = null

    override suspend fun connect(): BillingCode {
        if (client.isReady) return BillingCode.Ok
        // One start at a time: Play answers a second startConnection during the first with a
        // developer error ("already connecting"), which read as "the store refused this app" on a
        // slow TV. A later ask joins the one in flight, so a late first answer is a normal answer.
        val (pending, mine) = synchronized(this) {
            val open = connecting?.takeUnless { it.isCompleted }
            if (open != null) open to false else CompletableDeferred<BillingCode>().also { connecting = it } to true
        }
        if (mine) start(pending)
        // Play answers within seconds; one that never answers is a service that is not there.
        return withTimeoutOrNull(CONNECT_TIMEOUT_MS) { pending.await() } ?: BillingCode.ServiceTimeout
    }

    private fun start(pending: CompletableDeferred<BillingCode>) {
        runCatching {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    pending.complete(code(result))
                }

                override fun onBillingServiceDisconnected() {
                    pending.complete(BillingCode.ServiceDisconnected)
                }
            })
        }.onFailure { pending.complete(BillingCode.Error) }
    }

    override suspend fun products(ids: List<String>): ProductsAnswer {
        if (ids.isEmpty()) return ProductsAnswer(BillingCode.Ok, emptyMap())
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                ids.map {
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(it)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                },
            )
            .build()
        val result = client.queryProductDetails(params)
        // Only what was asked for; Play leaves out an id it does not offer.
        val found = result.productDetailsList.orEmpty().filter { it.productId in ids }
        synchronized(details) { found.forEach { details[it.productId] = it } }
        return ProductsAnswer(code(result.billingResult), found.associate { it.productId to priceOf(it) })
    }

    override suspend fun purchases(): PurchasesAnswer {
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        val result = client.queryPurchasesAsync(params)
        return PurchasesAnswer(code(result.billingResult), result.purchasesList.map(::toStore))
    }

    override suspend fun acknowledge(token: String): BillingCode {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()
        return code(client.acknowledgePurchase(params))
    }

    override suspend fun consume(token: String): BillingCode {
        val params = ConsumeParams.newBuilder().setPurchaseToken(token).build()
        return code(client.consumePurchase(params).billingResult)
    }

    override fun launch(id: String): BillingCode {
        val host = activity?.get()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return BillingCode.Error
        val product = synchronized(details) { details[id] } ?: return BillingCode.ItemUnavailable
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product)
        // A one-time product may carry several purchase options; the first is the base price.
        product.oneTimePurchaseOfferDetailsList?.firstOrNull()?.offerToken?.let(item::setOfferToken)
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item.build())).build()
        return code(client.launchBillingFlow(host, params))
    }

    private fun priceOf(product: ProductDetails): String? =
        (product.oneTimePurchaseOfferDetailsList?.firstOrNull() ?: product.oneTimePurchaseOfferDetails)?.formattedPrice

    companion object {
        private const val CONNECT_TIMEOUT_MS = 20_000L

        fun code(result: BillingResult): BillingCode = codeOf(result.responseCode)

        /** Play's response codes in our names; one Play adds later reads as an error. */
        fun codeOf(response: Int): BillingCode = when (response) {
            BillingClient.BillingResponseCode.OK -> BillingCode.Ok
            BillingClient.BillingResponseCode.USER_CANCELED -> BillingCode.UserCanceled
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE -> BillingCode.ServiceUnavailable
            BillingClient.BillingResponseCode.SERVICE_DISCONNECTED -> BillingCode.ServiceDisconnected
            BillingClient.BillingResponseCode.SERVICE_TIMEOUT -> BillingCode.ServiceTimeout
            BillingClient.BillingResponseCode.NETWORK_ERROR -> BillingCode.NetworkError
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> BillingCode.BillingUnavailable
            BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED -> BillingCode.FeatureNotSupported
            BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> BillingCode.ItemUnavailable
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> BillingCode.ItemAlreadyOwned
            BillingClient.BillingResponseCode.ITEM_NOT_OWNED -> BillingCode.ItemNotOwned
            BillingClient.BillingResponseCode.DEVELOPER_ERROR -> BillingCode.DeveloperError
            else -> BillingCode.Error
        }

        fun kindOf(state: Int): PurchaseKind = when (state) {
            Purchase.PurchaseState.PURCHASED -> PurchaseKind.Purchased
            Purchase.PurchaseState.PENDING -> PurchaseKind.Pending
            else -> PurchaseKind.Unspecified
        }

        fun toStore(purchase: Purchase): StorePurchase = StorePurchase(
            products = purchase.products.orEmpty(),
            kind = kindOf(purchase.purchaseState),
            token = purchase.purchaseToken.orEmpty(),
            acknowledged = purchase.isAcknowledged,
        )
    }
}
