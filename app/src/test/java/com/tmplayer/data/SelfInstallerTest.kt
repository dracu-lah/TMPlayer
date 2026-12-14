package com.tmplayer.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.BuildConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * Behavioral and source-set isolation tests for [SelfInstaller].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelfInstallerTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val sampleRelease = Release(
        version = "99.0.0",
        pageUrl = "https://github.com/tmplayer/tmplayer/releases/tag/v99.0.0",
    )

    @Test
    fun `spaceWords formats required and available space`() {
        val text = SelfInstaller.spaceWords(context, 40L * 1024 * 1024)
        assertTrue(text, text.isNotBlank())
        assertTrue(text, text.contains("free"))
    }

    @Test
    fun `canUpdateSilently is false when UPDATE_PACKAGES_WITHOUT_USER_ACTION is not declared`() = runTest {
        assertFalse(SelfInstaller.canUpdateSilently(context))
    }

    @Test
    @Config(sdk = [30])
    fun `canUpdateSilently is false below Android 12`() = runTest {
        assertFalse(SelfInstaller.canUpdateSilently(context))
    }

    @Test
    fun `beforeInstall hooks can be registered and removed safely`() {
        val hook: suspend () -> Unit = {}
        SelfInstaller.addBeforeInstall(hook)
        SelfInstaller.addBeforeInstall(hook)
        SelfInstaller.removeBeforeInstall(hook)
        SelfInstaller.removeBeforeInstall(hook)
    }

    @Test
    fun `corrupt APK is deleted and rejected`() = runTest {
        val badApk = tempDir.newFile("corrupt.apk").apply {
            writeBytes("not a valid apk".toByteArray())
        }
        val result = SelfInstaller.install(context, badApk, sampleRelease, foreground = true)
        assertFalse("unusable APK must be deleted", badApk.exists())
        if (BuildConfig.STORE_UPDATES) {
            assertEquals(SelfInstaller.Result.NeedsViewer, result)
        } else {
            assertTrue("expected Failed, got $result", result is SelfInstaller.Result.Failed)
        }
    }

    @Test
    fun `Play build stub contains zero PackageInstaller or self-install references`() {
        val playSource = File("src/play/java/com/tmplayer/data/SelfInstaller.kt").readText()
        assertFalse(playSource.contains("PackageInstaller"))
        assertFalse(playSource.contains("ACTION_INSTALL_PACKAGE"))
        assertFalse(playSource.contains("FileProvider"))
    }

    @Test
    fun `Play build install always disables self-install and deletes the file`() = runTest {
        assumeTrue("only applies to -PtmPlay=true builds", BuildConfig.STORE_UPDATES)
        val file = tempDir.newFile("update.apk").apply { writeBytes(ByteArray(32)) }
        assertFalse(SelfInstaller.canUpdateSilently(context))
        val result = SelfInstaller.install(context, file, sampleRelease, foreground = true)
        assertEquals(SelfInstaller.Result.NeedsViewer, result)
        assertFalse(file.exists())
    }

    @Test
    fun `Play build manifest does not declare SelfInstallReceiver`() {
        assumeTrue("only applies to -PtmPlay=true builds", BuildConfig.STORE_UPDATES)
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_RECEIVERS)
        assertTrue(info.receivers.orEmpty().none { it.name == "com.tmplayer.data.SelfInstallReceiver" })
    }

    @Test
    fun `default build rejects missing APK file cleanly`() = runTest {
        assumeFalse("default build only", BuildConfig.STORE_UPDATES)
        val missing = File(tempDir.root, "does-not-exist.apk")
        val result = SelfInstaller.install(context, missing, sampleRelease, foreground = true)
        assertTrue("expected Failed, got $result", result is SelfInstaller.Result.Failed)
    }

    @Test
    fun `default build uses explicit ComponentName PendingIntent and non-exported static receiver`() {
        assumeFalse("default build only", BuildConfig.STORE_UPDATES)
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_RECEIVERS)
        val receiver = info.receivers.orEmpty().firstOrNull { it.name == "com.tmplayer.data.SelfInstallReceiver" }
        assertNotNull("SelfInstallReceiver must be declared in non-Play manifest", receiver)
        assertFalse("SelfInstallReceiver must not be exported", receiver!!.exported)

        val method = SelfInstaller::class.java.declaredMethods.first { it.name.startsWith("statusCallbackIntent") }
        method.isAccessible = true
        val intent = method.invoke(SelfInstaller, context, 42) as Intent
        assertNotNull("Android 14+ FLAG_MUTABLE requires an explicit ComponentName", intent.component)
        assertEquals("com.tmplayer.data.SelfInstallReceiver", intent.component!!.className)

        val pending = PendingIntent.getBroadcast(
            context,
            42,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        assertNotNull(pending)
    }

    @Test
    fun `dex metadata stream write IOException triggers retry without profile`() {
        assumeFalse("default build only", BuildConfig.STORE_UPDATES)
        val method = SelfInstaller::class.java.declaredMethods.first { it.name.startsWith("dmWriteFailureMessage") }
        method.isAccessible = true
        val message = method.invoke(SelfInstaller, IOException("Broken pipe")) as String
        assertTrue(message, UpdateDexMetadata.retryWithout(SessionSteps.Step.Failed, message))
        val profile = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)
        assertNull(UpdateDexMetadata.next(profile, SessionSteps.Step.Failed, message))
    }
}
