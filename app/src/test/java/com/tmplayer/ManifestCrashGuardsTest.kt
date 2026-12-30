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
import com.tmplayer.data.Store
import com.tmplayer.data.Effects
import com.tmplayer.ui.start.SplashMotion
import org.junit.Assert.assertSame
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertNull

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

    /** LG11: the stream to another app is a data sync service; Android 15's time limit ends it cleanly. */
    @Test
    fun `an external stream stops at once when its data sync time is up`() {
        val service = Robolectric.buildService(com.tmplayer.player.ExternalStreamService::class.java).create().startCommand(0, 1).get()
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, com.tmplayer.player.ExternalStreamService.FOREGROUND_TYPE)
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertNull(com.tmplayer.player.ExternalStreams.current())
    }

    @Test
    fun `the data sync services are declared with their type`() {
        for (type in listOf(FolderExportService::class.java, DownloadRelocationService::class.java, com.tmplayer.player.ExternalStreamService::class.java)) {
            val info = context.packageManager.getServiceInfo(ComponentName(context, type), 0)
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, info.foregroundServiceType)
        }
        assertNotNull(context.packageManager.getServiceInfo(ComponentName(context.packageName, "com.tmplayer.data.DownloadService"), 0))
    }

    // Moved from SplashResourcesTest: same tests, same assertions.
    /**
     * The launch splash (androidx.core.splashscreen): a mark on the window colour that leaves on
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
    @Config(sdk = [30])
    fun `the splash theme is the soft white ground, the still mark, and hands over to the app theme`() {
        val theme = context.resources.newTheme()
        theme.applyStyle(R.style.Theme_TMPlayer_Starting, true)
        val value = TypedValue()
        assertTrue(theme.resolveAttribute(androidx.core.splashscreen.R.attr.windowSplashScreenBackground, value, true))
        assertEquals(context.getColor(R.color.splash_background), value.data)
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

    private fun pathData(file: String): List<String> =
        Regex("""android:pathData="([^"]+)"""").findAll(File(res, file).readText()).map { it.groupValues[1] }.toList()

    @Test
    @Config(sdk = [34])
    fun `the still splash mark is exactly the launcher logo inside the 192 dp circle`() {
        assertEquals(pathData("drawable/ic_launcher_foreground.xml"), pathData("drawable/splash_icon.xml"))
        val colour = Regex("""android:fillColor="(#\w+)"""")
        fun colours(file: String) = colour.findAll(File(res, file).readText()).map { it.groupValues[1] }.toList()
        assertEquals(colours("drawable/ic_launcher_foreground.xml"), colours("drawable/splash_icon.xml"))
        // 288 dp canvas on a 108 unit viewport; the card sits inside the 36 unit radius circle
        // (192 dp) that Android 12 cuts a splash icon to.
        val icon = File(res, "drawable/splash_icon.xml").readText()
        assertTrue(icon.contains("""android:width="288dp""""))
        assertTrue(icon.contains("""android:viewportWidth="108""""))
        assertFalse(icon.contains("objectAnimator"))
    }

    private val motion = File(res, "drawable-v31/splash_icon_motion.xml")

    private class Run(val target: String, val start: Int, val length: Int, val property: String, val from: Float, val to: Float)

    private fun runs(): List<Run> {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(motion)
        fun org.w3c.dom.Element.all(tag: String) = getElementsByTagName(tag).let { n -> (0 until n.length).map { n.item(it) as org.w3c.dom.Element } }
        return doc.documentElement.all("target").flatMap { target ->
            var after = 0
            target.all("objectAnimator").flatMap { animator ->
                val length = animator.getAttribute("android:duration").toInt()
                val start = after + (animator.getAttribute("android:startOffset").toIntOrNull() ?: 0)
                after = start + length
                animator.all("propertyValuesHolder").map {
                    Run(
                        target.getAttribute("android:name"), start, length, it.getAttribute("android:propertyName"),
                        it.getAttribute("android:valueFrom").toFloat(), it.getAttribute("android:valueTo").toFloat(),
                    )
                }
            }
        }
    }

    @Test
    fun `the moving splash mark ends as the launcher logo`() {
        val last = runs().groupBy { it.target to it.property }.mapValues { (_, v) -> v.last().to }
        assertEquals(1f, last.getValue("play" to "scaleX"))
        assertEquals(1f, last.getValue("play" to "scaleY"))
        assertEquals(0f, last.getValue("knob" to "translateX"))
        // The launcher's blue fill ends at x 661.333 of the bar from 128 to 896.
        assertEquals((661.333f - 128f) / 768f, last.getValue("played" to "trimPathEnd"), 0.0001f)
        assertEquals(4, last.size)
        // Every shape is the launcher's: the blue's shape first as the empty track, the blue a stroke
        // over it that can grow, the ink path cut into knob and triangle.
        val launcher = pathData("drawable/ic_launcher_foreground.xml")
        val knob = launcher.last().substringBefore("zM426") + "z"
        val play = "M426" + launcher.last().substringAfter("zM426")
        val drawn = pathData("drawable-v31/splash_icon_motion.xml").filterNot { it.startsWith("M0,0") }
        assertEquals(launcher.take(4) + "M128,874.667 H896" + knob + play, drawn)
    }

    @Test
    @Config(sdk = [34])
    fun `the moving splash mark waits out the fade in, is over by 500 ms and the theme says so`() {
        val runs = runs()
        // The system's fade in covers about the first 100 ms (seen on the phone): nothing moves in it.
        val play = runs.filter { it.target == "play" }
        assertEquals(100, play.minOf { it.start })
        assertEquals(320, play.maxOf { it.start + it.length })
        val slider = runs.filter { it.target != "play" }
        assertEquals(listOf(140), slider.map { it.start }.distinct())
        assertEquals(480, runs.maxOf { it.start + it.length })
        val theme = splashTheme(R.style.Theme_TMPlayer_Starting)
        assertEquals(R.drawable.splash_icon_motion, theme(android.R.attr.windowSplashScreenAnimatedIcon).resourceId)
        assertEquals(480, theme(android.R.attr.windowSplashScreenAnimationDuration).data)
        assertNotNull(context.getDrawable(R.drawable.splash_icon_motion) as android.graphics.drawable.AnimatedVectorDrawable)
    }

    private fun splashTheme(style: Int): (Int) -> TypedValue {
        val theme = context.resources.newTheme().apply { applyStyle(style, true) }
        return { attr -> TypedValue().also { assertTrue(theme.resolveAttribute(attr, it, true)) } }
    }

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun `the reduced splash theme is still and keeps the night ground and the brand name`() {
        val theme = splashTheme(R.style.Theme_TMPlayer_Starting_Still)
        assertEquals(R.drawable.splash_icon, theme(android.R.attr.windowSplashScreenAnimatedIcon).resourceId)
        assertEquals(context.getColor(R.color.window_background), theme(android.R.attr.windowSplashScreenBackground).data)
        assertEquals(R.drawable.splash_brand, theme(android.R.attr.windowSplashScreenBrandingImage).resourceId)
    }

    private fun iconAsked(style: Int): Int? {
        val theme = context.resources.newTheme().apply { applyStyle(style, true) }
        val value = TypedValue()
        return if (theme.resolveAttribute(android.R.attr.windowSplashScreenBehavior, value, true)) value.data else null
    }

    @Test
    @Config(sdk = [34], qualifiers = "notnight")
    fun `both splash themes ask for the icon from any launcher, in light`() = bothThemesAskForTheIcon()

    @Test
    @Config(sdk = [34], qualifiers = "night")
    fun `both splash themes ask for the icon from any launcher, in dark`() = bothThemesAskForTheIcon()

    private fun bothThemesAskForTheIcon() {
        // 1 is icon_preferred.
        assertEquals(1, iconAsked(R.style.Theme_TMPlayer_Starting))
        assertEquals(1, iconAsked(R.style.Theme_TMPlayer_Starting_Still))
    }

    @Test
    fun `reduced motion or animations off ask for the still splash and full motion clears it`() {
        val still = R.style.Theme_TMPlayer_Starting_Still
        assertEquals(android.content.res.Resources.ID_NULL, SplashMotion.theme(Effects.Full, animators = true))
        assertEquals(still, SplashMotion.theme(Effects.Subtle, animators = true))
        assertEquals(still, SplashMotion.theme(Effects.Off, animators = true))
        assertEquals(still, SplashMotion.theme(Effects.Full, animators = false))
    }

    @Test
    @Config(sdk = [34], qualifiers = "television")
    fun `a television keeps the still splash on Android 12 and later`() {
        assertNull(iconAsked(R.style.Theme_TMPlayer_Starting))
        assertNull(iconAsked(R.style.Theme_TMPlayer_Starting_Still))
        val theme = splashTheme(R.style.Theme_TMPlayer_Starting)
        assertEquals(R.drawable.splash_icon, theme(android.R.attr.windowSplashScreenAnimatedIcon).resourceId)
        assertEquals(R.drawable.splash_brand, theme(android.R.attr.windowSplashScreenBrandingImage).resourceId)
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
        assertFalse(source.contains("setOnExitAnimationListener"))
        // The in-app loader has no splash of its own to repeat the mark: it stays a bare ground.
        assertFalse(File("../ui/src/shared/kotlin/com/tmplayer/ui/components/BrandLoader.kt").readText().contains("splash_icon"))
    }

    /**
     * No build sells anything: no BILLING permission and no Play Billing activity in the merged
     * manifest, in the Google Play build too (the donation surfaces were removed 2026-12-14).
     */
    @Test
    @Config(sdk = [34])
    fun `no build declares a billing permission or a billing activity`() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES,
        )
        val permissions = info.requestedPermissions.orEmpty().toList()
        assertFalse(permissions.toString(), permissions.any { it == "com.android.vending.BILLING" })
        val activities = info.activities.orEmpty().map { it.name }
        assertTrue(activities.toString(), activities.none { it.startsWith("com.android.billingclient") })
    }

    /** LG2: no Play In-App Updates and no SMS auto-fill library in the catalog or the app's build script. */
    @Test
    fun `no Play update or SMS auto fill library is declared`() {
        val text = File("build.gradle.kts").readText() + File("../gradle/libs.versions.toml").readText()
        for (name in listOf("com.google.android.play", "play-app-update", "auth-api-phone", "playAppUpdate")) {
            assertFalse(name, text.contains(name))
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

    private fun xml(path: String) = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))

    private fun org.w3c.dom.Element.children(tag: String) =
        getElementsByTagName(tag).let { n -> (0 until n.length).map { n.item(it) as org.w3c.dom.Element } }

    /**
     * A1: no backup, and no phone to phone copy either, which allowBackup alone does not stop on every
     * maker's Android 12: the Telegram sign in is in filesDir.
     */
    @Test
    @Config(sdk = [34])
    fun `nothing is backed up or copied to another phone, in any build`() {
        assertEquals(0, context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)
        val application = xml("src/main/AndroidManifest.xml").documentElement.children("application").single()
        assertEquals("false", application.getAttribute("android:allowBackup"))
        assertEquals("@xml/data_extraction_rules", application.getAttribute("android:dataExtractionRules"))

        val rules = xml("src/main/res/xml/data_extraction_rules.xml").documentElement
        val device = listOf("root", "file", "database", "sharedpref")
        val domains = (device + "external" + device.map { "device_$it" }).toSet()
        for (block in listOf("cloud-backup", "device-transfer")) {
            val section = rules.children(block).single()
            assertTrue(block, section.children("include").isEmpty())
            val excluded = section.children("exclude")
            assertTrue(block, excluded.all { it.getAttribute("path") == "." })
            assertEquals(block, domains, excluded.map { it.getAttribute("domain") }.toSet())
        }

        // No flavour's manifest undoes it.
        for (flavour in listOf("play", "noplay", "fdroid")) {
            val text = File("src/$flavour/AndroidManifest.xml").readText()
            assertFalse(flavour, text.contains("allowBackup") || text.contains("dataExtractionRules"))
        }
    }

    /** A2: the microphone button's recogniser is visible to the app on Android 11 and later. */
    @Test
    fun `the speech recogniser is in the queries`() {
        val queries = xml("src/main/AndroidManifest.xml").documentElement.children("queries").single()
        val actions = queries.children("action").map { it.getAttribute("android:name") }
        assertTrue(actions.toString(), android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH in actions)
    }
}
