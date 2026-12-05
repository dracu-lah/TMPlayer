package com.tmplayer

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.BillingCode
import com.tmplayer.data.NoStoreBilling
import com.tmplayer.data.PlayBillingPort
import com.tmplayer.data.PurchaseKind
import com.tmplayer.data.Store
import com.tmplayer.data.createStoreBilling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The open source builds (GitHub, F-Droid, preview) sell nothing (T10b): no BILLING permission and
 * no Play Billing activity in the merged manifest, the stand-in that offers nothing, and no
 * Supporter row. Run without -PtmPlay, which is every build but Google Play's. Also Play's codes
 * read in our names, from the adapter the Play build ships (compiled into every build's tests).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreBillingFlavorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a build without Play declares no billing permission and no billing activity`() {
        assumeFalse("the Google Play build carries billing on purpose", BuildConfig.STORE_UPDATES)
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES,
        )
        val permissions = info.requestedPermissions.orEmpty().toList()
        assertFalse(permissions.toString(), permissions.any { it == "com.android.vending.BILLING" })
        val activities = info.activities.orEmpty().map { it.name }
        assertTrue(activities.toString(), activities.none { it.startsWith("com.android.billingclient") })
    }

    @Test
    fun `a build without Play gets the stand-in, which offers nothing`() {
        assumeFalse(BuildConfig.STORE_UPDATES)
        assertSame(NoStoreBilling, createStoreBilling(context))
        assertFalse(Store.billing.active)
        assertFalse(Store.billing.state.value.offered)
        // Pressing anything on it does nothing and never throws.
        Store.billing.buy()
        Store.billing.retry()
        Store.billing.onResume()
        assertFalse(com.tmplayer.data.Entitlements.supporter)
    }

    @Test
    fun `Play's answer codes and purchase states read in our names, an unknown one as an error`() {
        assertEquals(BillingCode.Ok, PlayBillingPort.codeOf(0))
        assertEquals(BillingCode.UserCanceled, PlayBillingPort.codeOf(1))
        assertEquals(BillingCode.ServiceUnavailable, PlayBillingPort.codeOf(2))
        assertEquals(BillingCode.BillingUnavailable, PlayBillingPort.codeOf(3))
        assertEquals(BillingCode.ItemUnavailable, PlayBillingPort.codeOf(4))
        assertEquals(BillingCode.DeveloperError, PlayBillingPort.codeOf(5))
        assertEquals(BillingCode.Error, PlayBillingPort.codeOf(6))
        assertEquals(BillingCode.ItemAlreadyOwned, PlayBillingPort.codeOf(7))
        assertEquals(BillingCode.ItemNotOwned, PlayBillingPort.codeOf(8))
        assertEquals(BillingCode.NetworkError, PlayBillingPort.codeOf(12))
        assertEquals(BillingCode.ServiceDisconnected, PlayBillingPort.codeOf(-1))
        assertEquals(BillingCode.FeatureNotSupported, PlayBillingPort.codeOf(-2))
        assertEquals(BillingCode.ServiceTimeout, PlayBillingPort.codeOf(-3))
        assertEquals(BillingCode.Error, PlayBillingPort.codeOf(9_999))
        assertEquals(PurchaseKind.Purchased, PlayBillingPort.kindOf(1))
        assertEquals(PurchaseKind.Pending, PlayBillingPort.kindOf(2))
        assertEquals(PurchaseKind.Unspecified, PlayBillingPort.kindOf(0))
        assertEquals(PurchaseKind.Unspecified, PlayBillingPort.kindOf(77))
    }

    @Test
    fun `a purchase Play reports becomes ours, pending included`() {
        val paid = com.android.billingclient.api.Purchase(
            """{"productIds":["supporter"],"purchaseState":0,"purchaseToken":"tok","acknowledged":false}""",
            "",
        )
        val store = PlayBillingPort.toStore(paid)
        assertEquals(listOf("supporter"), store.products)
        assertEquals(PurchaseKind.Purchased, store.kind)
        assertEquals("tok", store.token)
        assertFalse(store.acknowledged)
        val waiting = com.android.billingclient.api.Purchase(
            """{"productIds":["supporter"],"purchaseState":4,"purchaseToken":"tok2","acknowledged":false}""",
            "",
        )
        assertEquals(PurchaseKind.Pending, PlayBillingPort.toStore(waiting).kind)
    }
}
