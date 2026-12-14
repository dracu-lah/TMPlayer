package com.tmplayer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertNotEquals
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.DownloadRelocationService
import com.tmplayer.data.FolderExportService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.util.TypedValue
import androidx.compose.ui.graphics.toArgb
import com.tmplayer.ui.theme.TmSchemes
import org.junit.Assert.assertFalse
import java.io.File
import com.tmplayer.data.BillingCode
import com.tmplayer.data.NoStoreBilling
import com.tmplayer.data.PlayBillingPort
import com.tmplayer.data.PurchaseKind
import com.tmplayer.data.Store
import com.tmplayer.data.createStoreBilling
import org.junit.Assert.assertSame
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertNull
import com.tmplayer.data.BillingPort
import com.tmplayer.data.PortStoreBilling
import com.tmplayer.data.ProductsAnswer
import com.tmplayer.data.PurchasesAnswer
import com.tmplayer.data.StorePurchase
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterRecord
import com.tmplayer.data.SupporterRecordStore
import com.tmplayer.data.SupporterStatus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * Crashes Sentry saw that the merged manifest and the foreground services must keep ending.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManifestCrashGuardsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** TMPLAYER-ANDROID-9: no MediaButtonReceiver, so a media button never starts a missing service. */
    @Test
    fun `no media button receiver is declared`() {
        val pm = context.packageManager
        val receivers = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(context.packageName), 0)
        assertTrue(receivers.map { it.activityInfo.name }.toString(), receivers.isEmpty())
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_RECEIVERS)
        assertTrue(info.receivers.orEmpty().none { it.name == "androidx.media3.session.MediaButtonReceiver" })
    }

    /** TMPLAYER-ANDROID-22: a data sync service stops itself when Android 15 says its time is up. */
    @Test
    fun `a folder export stops at once when its data sync time is up`() {
        val service = Robolectric.buildService(FolderExportService::class.java).create().startCommand(0, 1).get()
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test
    fun `a downloads move stops at once when its data sync time is up`() {
        val service = Robolectric.buildService(DownloadRelocationService::class.java).create().startCommand(0, 1).get()
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test
    fun `the data sync services are declared with their type`() {
        for (type in listOf(FolderExportService::class.java, DownloadRelocationService::class.java)) {
            val info = context.packageManager.getServiceInfo(ComponentName(context, type), 0)
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, info.foregroundServiceType)
        }
        assertNotNull(context.packageManager.getServiceInfo(ComponentName(context.packageName, "com.tmplayer.data.DownloadService"), 0))
    }

    // Moved from SplashResourcesTest: same tests, same assertions.
    /**
     * The launch splash (androidx.core.splashscreen): a still mark on the window colour that leaves on
     * the app's first frame, the same colour as the first Compose frame so nothing flashes between the
     * two, light, dark and on a television (UX2, 2026-12-06).
     */

    private val res = File("src/main/res")

    private fun windowColour(folder: String): Int {
        val text = File(res, "$folder/colors.xml").readText()
        val hex = Regex("""name="window_background">#([0-9A-Fa-f]{6})<""").find(text)!!.groupValues[1]
        return (0xFF000000 or hex.toLong(16)).toInt()
    }

    @Test
    @Config(sdk = [34])
    fun `the launcher activity starts on the splash theme and no other activity does`() {
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals(R.style.Theme_TMPlayer_Starting, info.theme)
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertEquals("only MainActivity", 1, Regex("Theme\\.TMPlayer\\.Starting").findAll(manifest).count())
    }

    @Test
    @Config(sdk = [34])
    fun `the splash theme is the window colour, the still mark, and hands over to the app theme`() {
        val theme = context.resources.newTheme()
        theme.applyStyle(R.style.Theme_TMPlayer_Starting, true)
        val value = TypedValue()
        assertTrue(theme.resolveAttribute(androidx.core.splashscreen.R.attr.windowSplashScreenBackground, value, true))
        assertEquals(context.getColor(R.color.window_background), value.data)
        assertTrue(theme.resolveAttribute(androidx.core.splashscreen.R.attr.windowSplashScreenAnimatedIcon, value, true))
        assertEquals(R.drawable.splash_icon, value.resourceId)
        assertTrue(theme.resolveAttribute(androidx.core.splashscreen.R.attr.postSplashScreenTheme, value, true))
        assertEquals(R.style.Theme_TMPlayer, value.resourceId)
    }

    @Test
    @Config(sdk = [34])
    fun `the window colour is the first frame's own ground, light dark and television`() {
        // The loader's ground and the screens' background (TmSchemes) are the colour the window had.
        assertEquals(TmSchemes.Light.background.toArgb(), windowColour("values"))
        assertEquals(TmSchemes.Dark.background.toArgb(), windowColour("values-night"))
        // A television is dark whatever it reports about night mode.
        assertEquals(TmSchemes.Dark.background.toArgb(), windowColour("values-television"))
    }

    @Test
    @Config(sdk = [34])
    fun `the splash mark is the launcher's foreground inside the 192 dp circle, still`() {
        val icon = File(res, "drawable/splash_icon.xml").readText()
        val foreground = File(res, "drawable/ic_launcher_foreground.xml").readText()
        val marks = Regex("""android:pathData="([^"]+)"""").findAll(foreground).map { it.groupValues[1] }.toList()
        assertTrue(marks.isNotEmpty())
        marks.forEach { assertTrue("the launcher's path is in the splash mark: $it", icon.contains(it)) }
        // 288 dp canvas on a 108 unit viewport: the disc of radius 36 units is 192 dp across, the
        // circle Android 12 cuts a splash icon to, so 12 and later and 6 to 11 draw the same disc.
        assertTrue(icon.contains("""android:width="288dp""""))
        assertTrue(icon.contains("""android:viewportWidth="108""""))
        assertTrue(icon.contains("A36,36 0 1 1 54,90"))
        // No animation: a still vector, no animated-vector or objectAnimator anywhere.
        assertFalse(icon.contains("animated-vector"))
        assertFalse(icon.contains("objectAnimator"))
    }

    @Test
    @Config(sdk = [34])
    fun `the activity installs the splash before super onCreate and never holds it`() {
        val source = File("src/main/java/com/tmplayer/MainActivity.kt").readText()
        val install = source.indexOf("installSplashScreen()")
        val create = source.indexOf("super.onCreate(savedInstanceState)")
        assertTrue(install in 1 until create)
        // Waiting on TDLib or the network would be a fake wait: the splash goes on the first frame.
        assertFalse(source.contains("setKeepOnScreenCondition"))
        // The in-app loader has no splash of its own to repeat the mark: it stays a bare ground.
        assertFalse(File("../ui/src/shared/kotlin/com/tmplayer/ui/components/BrandLoader.kt").readText().contains("splash_icon"))
    }

    @Test
    @Config(sdk = [34])
    fun `base API 23 drawables avoid v24 aapt gradients while adaptive, round, monochrome and logo drawables draw cleanly`() {
        for (base in listOf(
            "drawable/ic_launcher_background.xml",
            "drawable/ic_launcher_foreground.xml",
            "drawable/ic_launcher_round_foreground.xml",
            "drawable/ic_launcher_monochrome.xml",
            "drawable/splash_icon.xml",
            "drawable/ic_logo.xml",
        )) {
            val xml = File(res, base).readText()
            assertFalse("$base must not require API 24 aapt:attr", xml.contains("aapt:attr"))
        }
        assertTrue(File(res, "drawable-v24/ic_launcher_background.xml").isFile)
        assertTrue(File(res, "mipmap-anydpi-v26/ic_launcher_round.xml").readText().contains("@drawable/ic_launcher_round_foreground"))
        assertTrue(File(res, "mipmap/ic_launcher_round.xml").readText().contains("@drawable/ic_launcher_round_foreground"))

        val bitmap = android.graphics.Bitmap.createBitmap(108, 108, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        for (id in listOf(
            R.mipmap.ic_launcher,
            R.mipmap.ic_launcher_round,
            R.drawable.ic_launcher_background,
            R.drawable.ic_launcher_foreground,
            R.drawable.ic_launcher_round_foreground,
            R.drawable.ic_launcher_monochrome,
            R.drawable.splash_icon,
            R.drawable.ic_logo,
        )) {
            val drawable = checkNotNull(androidx.core.content.res.ResourcesCompat.getDrawable(context.resources, id, context.theme))
            drawable.setBounds(0, 0, 108, 108)
            drawable.draw(canvas)
        }
    }

    // Moved from StoreBillingFlavorTest: same tests, same assertions.
    /**
     * The open source builds (GitHub, F-Droid, preview) sell nothing (T10b): no BILLING permission and
     * no Play Billing activity in the merged manifest, the stand-in that offers nothing, and no
     * Supporter row. Run without -PtmPlay, which is every build but Google Play's. Also Play's codes
     * read in our names, from the adapter the Play build ships (compiled into every build's tests).
     */

    @Test
    @Config(sdk = [34])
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
    @Config(sdk = [34])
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
    @Config(sdk = [34])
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
    @Config(sdk = [34])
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

    @Test
    @Config(sdk = [34])
    fun `the shipped sources outside Play's own folders name no billing class`() {
        // src/play and src/playlib are the Play build's; every other build compiles main and noplay.
        val shipped = listOf(File("src/main/java"), File("src/noplay/java"), File("src/fdroid"))
            .filter { it.isDirectory }
            .flatMap { dir -> dir.walk().filter { it.isFile && (it.extension == "kt" || it.extension == "java" || it.extension == "xml") }.toList() }
        assertTrue("found the sources", shipped.size > 100)
        val offenders = shipped.filter { file ->
            val text = file.readText()
            "com.android.billingclient" in text || "PlayBillingPort(" in text || "vending.BILLING" in text
        }
        assertTrue(offenders.toString(), offenders.isEmpty())
    }

    @Test
    @Config(sdk = [34])
    fun `a sponsor step purchase Play reports becomes ours`() {
        val step = com.android.billingclient.api.Purchase(
            """{"productIds":["supporter_199"],"purchaseState":0,"purchaseToken":"t199","acknowledged":true}""",
            "",
        )
        val store = PlayBillingPort.toStore(step)
        assertEquals(listOf("supporter_199"), store.products)
        assertEquals("t199", store.token)
        assertTrue(store.acknowledged)
    }

    /** A store in memory for the Play build's [PortStoreBilling], which every build's tests compile. */
    private class MemoryPort : BillingPort {
        val calls = mutableListOf<String>()
        var heard: ((BillingCode, List<StorePurchase>) -> Unit)? = null
        override suspend fun connect() = BillingCode.Ok
        override suspend fun products(ids: List<String>) = ProductsAnswer(BillingCode.Ok, ids.associateWith { "price of $it" })
        override suspend fun purchases() = PurchasesAnswer(BillingCode.Ok, emptyList())
        override suspend fun acknowledge(token: String) = BillingCode.Ok.also { calls += "ack:$token" }
        override suspend fun consume(token: String) = BillingCode.Ok.also { calls += "consume:$token" }
        override fun launch(id: String) = BillingCode.Ok.also { calls += "launch:$id" }
        override fun setListener(listener: (BillingCode, List<StorePurchase>) -> Unit) {
            heard = listener
        }
    }

    @Test
    @Config(sdk = [34])
    fun `the Play build's billing buys the chosen step, thanks, and consumes after the thank-you`() = runTest {
        val port = MemoryPort()
        val records = object : SupporterRecordStore {
            var record: SupporterRecord? = null
            override fun read() = record
            override fun write(record: SupporterRecord) {
                this.record = record
            }
        }
        val logic = SupporterBilling(port, records, this, now = { 1_800_000_000_000L }, pause = { }, io = StandardTestDispatcher(testScheduler))
        val billing = PortStoreBilling(logic) { }
        try {
            billing.start()
            advanceUntilIdle()
            assertEquals(SupporterBilling.STEPS, billing.state.value.steps.map { it.id })
            assertEquals("price of supporter_99", billing.state.value.price)
            billing.buy("supporter_199")
            advanceUntilIdle()
            assertEquals(listOf("launch:supporter_199"), port.calls)
            port.heard?.invoke(BillingCode.Ok, listOf(StorePurchase(listOf("supporter_199"), PurchaseKind.Purchased, "t", false)))
            advanceUntilIdle()
            assertEquals(SupporterStatus.Supporter, billing.state.value.status)
            assertEquals("t", billing.state.value.thanksToken)
            assertFalse("consume:t" in port.calls)
            billing.consumeAfterThanks("t")
            advanceUntilIdle()
            assertEquals(listOf("launch:supporter_199", "ack:t", "consume:t"), port.calls)
            assertFalse(billing.state.value.thanks)
            assertTrue(records.record?.gave == true)
        } finally {
            com.tmplayer.data.Entitlements.reset()
        }
    }

    /**
     * The reviewer demo (CP35) is the Google Play build's alone: every other build has no demo
     * entry, no demo activity or service in its merged manifest, and no shipped source that names
     * one (src/demo is compiled into those builds' unit tests only).
     */
    @Test
    @Config(sdk = [34])
    fun `a build without Play ships no demo`() {
        assumeFalse("the Google Play build carries the demo on purpose", BuildConfig.STORE_UPDATES)
        assertNull(com.tmplayer.data.createDemoEntry())
        assertNull(Store.demo)
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES,
        )
        val components = info.activities.orEmpty().map { it.name } + info.services.orEmpty().map { it.name }
        assertTrue(components.toString(), components.none { it.startsWith("com.tmplayer.demo.") })
        val shipped = listOf(File("src/main"), File("src/noplay/java"), File("src/fdroid"))
            .filter { it.isDirectory }
            .flatMap { dir -> dir.walk().filter { it.isFile && (it.extension == "kt" || it.extension == "java" || it.extension == "xml") }.toList() }
        assertTrue("found the sources", shipped.size > 100)
        val named = Regex("""com\.tmplayer\.demo|\bDemo(Session|Activity|PlayerActivity|DownloadService|Downloads|Clip)\b""")
        val offenders = shipped.filter { named.containsMatchIn(it.readText()) }
        assertTrue(offenders.toString(), offenders.isEmpty())
    }

    @Test
    @Config(sdk = [34])
    fun `the Play build declares the demo's screens and download service, none exported`() {
        assumeTrue("only the Google Play build has the demo", BuildConfig.STORE_UPDATES)
        assertSame(com.tmplayer.demo.DemoSession, com.tmplayer.data.createDemoEntry())
        assertSame(com.tmplayer.demo.DemoSession, Store.demo)
        val pm = context.packageManager
        for (type in listOf(com.tmplayer.demo.DemoActivity::class.java, com.tmplayer.demo.DemoPlayerActivity::class.java)) {
            assertFalse(type.name, pm.getActivityInfo(ComponentName(context, type), 0).exported)
        }
        assertEquals(R.style.Theme_TMPlayer_Player, pm.getActivityInfo(ComponentName(context, com.tmplayer.demo.DemoPlayerActivity::class.java), 0).theme)
        // Its own task and singleTask, so a tap on the launcher icon (MainActivity is singleTask) cannot clear it.
        val demo = pm.getActivityInfo(ComponentName(context, com.tmplayer.demo.DemoActivity::class.java), 0)
        val main = pm.getActivityInfo(ComponentName(context, com.tmplayer.MainActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, demo.launchMode)
        assertNotEquals(main.taskAffinity, demo.taskAffinity)
        // A left demo must not stay in Recents: its card would start a new demo from the sign in's back.
        assertTrue(demo.flags and ActivityInfo.FLAG_AUTO_REMOVE_FROM_RECENTS != 0)
        val service = pm.getServiceInfo(ComponentName(context, com.tmplayer.demo.DemoDownloadService::class.java), 0)
        assertFalse(service.exported)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, service.foregroundServiceType)
    }
}
