package com.tmplayer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
}
