package com.tmplayer.data

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.os.Build
import android.os.Looper
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.BuildConfig
import com.tmplayer.i18n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPackageInstaller
import org.robolectric.util.ReflectionHelpers
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What the installer was asked to do, and what it is told to fail at. */
private object Fake {
    val written = LinkedHashMap<String, ByteArrayOutputStream>()
    var sessions = 0
    var sessionId = -1
    var committed = false
    var failCreate = false
    var failWrite = false
    var failCommit = false

    fun reset() {
        written.clear()
        sessions = 0
        sessionId = -1
        committed = false
        failCreate = false
        failWrite = false
        failCommit = false
    }
}

@Implements(PackageInstaller::class)
class RecordingInstaller : ShadowPackageInstaller() {
    @Implementation
    override fun createSession(params: PackageInstaller.SessionParams): Int {
        if (Fake.failCreate) throw IOException("no session")
        Fake.sessions++
        return super.createSession(params).also { Fake.sessionId = it }
    }
}

@Implements(PackageInstaller.Session::class)
class RecordingSession : ShadowPackageInstaller.ShadowSession() {
    @Implementation
    override fun openWrite(name: String, offsetBytes: Long, lengthBytes: Long): OutputStream {
        if (Fake.failWrite) throw IOException("Broken pipe")
        return ByteArrayOutputStream().also { Fake.written[name] = it }
    }

    @Implementation
    override fun commit(statusReceiver: IntentSender) {
        if (Fake.failCommit) throw SecurityException("refused")
        Fake.committed = true
    }
}

/** The session and its fallbacks, on the Android versions that decide between them. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [RecordingInstaller::class, RecordingSession::class])
class SelfInstallerSessionTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(context as android.app.Application)
    private val apk get() = File(context.cacheDir, "updates/TMPlayer-99.apk")
    private val release = Release(version = "99.0.0", pageUrl = "https://example.org")
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(StandardTestDispatcher(scheduler))
    private val started = mutableListOf<Intent>()

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { out ->
            entries.forEach { (name, data) ->
                out.putNextEntry(ZipEntry(name))
                out.write(data)
                out.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private val dm28 = zip(mapOf("primary.prof" to ByteArray(48) { (it + 1).toByte() }))
    private val dm31 = zip(mapOf("primary.prof" to ByteArray(64) { it.toByte() }))

    @Before
    fun setUp() {
        assumeFalse("the Play build has no installer", BuildConfig.STORE_UPDATES)
        Fake.reset()
        // FileProvider keeps its folders from the first test; each test has a cache of its own.
        val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
        (cache.get(null) as MutableMap<*, *>).clear()
        Updates.enabled = true
        val packages = shadowOf(context.packageManager)
        packages.setCanRequestPackageInstalls(true)
        @Suppress("DEPRECATION")
        packages.getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("aa"))
    }

    private fun write(profile28: ByteArray? = dm28) {
        val entries = mutableMapOf("classes.dex" to ByteArray(10), UpdateDexMetadata.ENTRY to dm31)
        if (profile28 != null) entries[UpdateDexMetadata.ENTRY_28] = profile28
        apk.parentFile!!.mkdirs()
        apk.writeBytes(zip(entries))
        val info = PackageInfo().apply {
            packageName = context.packageName
            @Suppress("DEPRECATION")
            versionCode = BuildConfig.VERSION_CODE + 1
            @Suppress("DEPRECATION")
            signatures = arrayOf(Signature("aa"))
        }
        shadowOf(context.packageManager).setPackageArchiveInfo(apk.path, info)
    }

    private fun start(foreground: Boolean = true) =
        scope.async { SelfInstaller.install(context, apk, release, foreground) }

    private fun settle() {
        scheduler.runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        while (true) started += app.nextStartedActivity ?: break
    }

    private fun pump(what: String, until: () -> Boolean) {
        repeat(1_000) {
            settle()
            if (until()) return
            Thread.sleep(5)
        }
        fail("never: $what")
    }

    private fun finish(install: Deferred<SelfInstaller.Result>): SelfInstaller.Result {
        pump("the end") { install.isCompleted }
        return runBlocking { install.await() }
    }

    /** Committed, and the wait for the answer begun. */
    private fun committed() {
        pump("commit") { Fake.committed }
        repeat(20) {
            settle()
            Thread.sleep(5)
        }
    }

    private fun answer(status: Int, message: String? = null) {
        val intent = Intent()
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, Fake.sessionId)
            .putExtra(PackageInstaller.EXTRA_STATUS, status)
            .putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            intent.putExtra(Intent.EXTRA_INTENT, Intent("test.CONFIRM"))
        }
        val method = SelfInstaller::class.java.declaredMethods.first { it.name.startsWith("onStatusBroadcast") }
        method.isAccessible = true
        method.invoke(SelfInstaller, intent)
        settle()
    }

    private fun installerScreens() = started.count { it.action == Intent.ACTION_VIEW }

    private fun assertHandedOver(result: SelfInstaller.Result) {
        assertEquals(SelfInstaller.Result.HandedOver, result)
        assertEquals("handed over once", 1, installerScreens())
        assertTrue("the file is there for the installer", apk.exists())
        val stored = runBlocking { SettingsStore(context).updateInstallingNow() }
        assertEquals(false, UpdateRestart.Pending.decode(stored)?.session)
    }

    @Test
    fun `Android 9 with a profile writes the APK and base-28 as base_dm`() {
        write()
        val apkBytes = apk.readBytes()
        val install = start()
        committed()
        assertEquals(listOf("base.apk", "base.dm"), Fake.written.keys.toList())
        assertArrayEquals(apkBytes, Fake.written.getValue("base.apk").toByteArray())
        assertArrayEquals(dm28, Fake.written.getValue("base.dm").toByteArray())
        answer(PackageInstaller.STATUS_SUCCESS)
        assertEquals(SelfInstaller.Result.Installed, finish(install))
        assertEquals(0, installerScreens())
    }

    private fun handedOverWithoutSession(profile: ByteArray?) {
        write(profile)
        assertHandedOver(finish(start()))
        assertEquals(0, Fake.sessions)
    }

    @Test
    fun `Android 9 without a profile is handed over`() = handedOverWithoutSession(null)

    @Test
    fun `an empty profile is handed over`() = handedOverWithoutSession(ByteArray(0))

    @Test
    fun `a cut profile is handed over`() = handedOverWithoutSession(dm28.copyOf(3))

    @Test
    fun `an oversized profile is handed over`() =
        handedOverWithoutSession(dm28.copyOf(UpdateDexMetadata.MAX_BYTES.toInt() + 1))

    @Test
    fun `Android 9 without the permission to install is handed over`() {
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        handedOverWithoutSession(dm28)
    }

    @Test
    @Config(sdk = [24])
    fun `Android 7 is handed over`() = handedOverWithoutSession(dm28)

    @Test
    @Config(sdk = [26])
    fun `Android 8 is handed over`() = handedOverWithoutSession(dm28)

    @Test
    @Config(sdk = [29])
    fun `Android 10 is handed over`() = handedOverWithoutSession(dm28)

    @Test
    @Config(sdk = [30])
    fun `Android 11 is handed over`() = handedOverWithoutSession(dm28)

    private fun sessionOnNewer() {
        write()
        val install = start()
        committed()
        assertArrayEquals(dm31, Fake.written.getValue("base.dm").toByteArray())
        // A plain failure ends there, as it always has.
        answer(PackageInstaller.STATUS_FAILURE, "INSTALL_FAILED")
        assertTrue(finish(install) is SelfInstaller.Result.Failed)
        assertEquals(0, installerScreens())
    }

    @Test
    @Config(sdk = [31])
    fun `Android 12 installs in a session as before`() = sessionOnNewer()

    // Not on 33 and later: Robolectric answers only the older getPackageArchiveInfo.
    @Test
    @Config(sdk = [32])
    fun `Android 12L installs in a session as before`() = sessionOnNewer()

    @Test
    fun `no session to be had is handed over`() {
        write()
        Fake.failCreate = true
        assertHandedOver(finish(start()))
    }

    @Test
    fun `a failed write is handed over`() {
        write()
        Fake.failWrite = true
        assertHandedOver(finish(start()))
        assertEquals(1, Fake.sessions)
    }

    @Test
    fun `a refused commit is handed over`() {
        write()
        Fake.failCommit = true
        assertHandedOver(finish(start()))
        assertEquals(1, Fake.sessions)
    }

    private fun handedOverOn(status: Int, message: String?) {
        write()
        val install = start()
        committed()
        answer(status, message)
        assertHandedOver(finish(install))
        assertEquals("no second session", 1, Fake.sessions)
    }

    @Test
    fun `a failure status is handed over`() = handedOverOn(PackageInstaller.STATUS_FAILURE, "INSTALL_FAILED")

    @Test
    fun `a refused profile is handed over at once`() =
        handedOverOn(PackageInstaller.STATUS_FAILURE_INVALID, "INSTALL_FAILED_BAD_DEX_METADATA")

    @Test
    fun `no room is handed over`() = handedOverOn(PackageInstaller.STATUS_FAILURE_STORAGE, null)

    @Test
    fun `no to the question ends without a second one`() {
        write()
        val install = start()
        committed()
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION)
        assertEquals("test.CONFIRM", started.single().action)
        answer(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertEquals(SelfInstaller.Result.Cancelled, finish(install))
        assertEquals(0, installerScreens())
    }

    @Test
    fun `a minute without a word is handed over, and a late answer does nothing`() {
        write()
        val install = start()
        committed()
        scheduler.advanceTimeBy(60_001)
        assertHandedOver(finish(install))
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION)
        assertEquals(1, started.size)
    }

    @Test
    fun `with the question shown the long wait holds, and ignoring it asks no second time`() {
        write()
        val install = start()
        committed()
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION)
        scheduler.advanceTimeBy(5 * 60_000L)
        settle()
        assertTrue(!install.isCompleted)
        scheduler.advanceTimeBy(15 * 60_000L + 1)
        assertTrue(finish(install) is SelfInstaller.Result.Failed)
        assertEquals(0, installerScreens())
    }

    private fun endedOn(status: Int, message: String?): SelfInstaller.Result {
        write()
        val install = start()
        committed()
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION)
        answer(status, message)
        val result = finish(install)
        assertTrue("kept for another try", apk.exists())
        assertEquals("", runBlocking { SettingsStore(context).updateInstallingNow() })
        return result
    }

    private fun blockedOn(maker: String, status: Int, message: String?, words: () -> String) {
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", maker)
        assertEquals(SelfInstaller.Result.Failed(words()), endedOn(status, message))
    }

    @Test
    @Config(sdk = [32])
    fun `a blocked install says so and keeps the file`() =
        blockedOn("Google", PackageInstaller.STATUS_FAILURE_BLOCKED, null) { L.updateBlockedDevice }

    @Test
    @Config(sdk = [32])
    fun `on Samsung the block names Auto Blocker`() =
        blockedOn("samsung", PackageInstaller.STATUS_FAILURE_BLOCKED, null) { L.updateBlockedDeviceSamsung }

    @Test
    @Config(sdk = [32])
    fun `a verifier's refusal sent as aborted is a block`() = blockedOn(
        "Google",
        PackageInstaller.STATUS_FAILURE_ABORTED,
        "INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed",
    ) { L.updateBlockedDevice }

    @Test
    @Config(sdk = [32])
    fun `a cancel is quiet and keeps the file`() = assertEquals(
        SelfInstaller.Result.Cancelled,
        endedOn(PackageInstaller.STATUS_FAILURE_ABORTED, "INSTALL_FAILED_ABORTED: User rejected permissions"),
    )

    @Test
    @Config(sdk = [32])
    fun `a failure says why and keeps the file`() = assertEquals(
        SelfInstaller.Result.Failed(L.updateInstallFailed(reason = "INSTALL_FAILED_INTERNAL_ERROR")),
        endedOn(PackageInstaller.STATUS_FAILURE, "INSTALL_FAILED_INTERNAL_ERROR"),
    )

    @Test
    fun `Android 9 in the background makes no session`() {
        write()
        assertEquals(SelfInstaller.Result.NeedsViewer, finish(start(foreground = false)))
        assertEquals(0, Fake.sessions)
        assertNull(app.nextStartedActivity)
    }
}
