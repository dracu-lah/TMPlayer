package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.AccountBook
import com.tmplayer.data.AccountStore
import com.tmplayer.data.AccountSwitcher
import com.tmplayer.data.Accounts
import com.tmplayer.data.AuthState
import com.tmplayer.data.ClientHost
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.Profile
import com.tmplayer.data.SignedInAs
import com.tmplayer.platform.Paths
import com.tmplayer.ui.lock.ProfileFlow
import com.tmplayer.ui.lock.ProfilePlatform
import com.tmplayer.ui.lock.ProfilesGate
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Add account's steps on the desktop, drawn. Only when ADD_ACCOUNT_SHOTS_DIR names a folder. */
@OptIn(ExperimentalTestApi::class)
class AddAccountRenderTest {

    private val out = System.getenv("ADD_ACCOUNT_SHOTS_DIR")

    @Test
    fun picker() = shot("desktop-1-picker", names = 2)

    @Test
    fun pressed() = shot("desktop-2-pressed", names = 1, add = true)

    @Test
    fun signIn() = shot("desktop-5-sign-in", names = 1, signIn = true)

    private fun shot(name: String, names: Int, add: Boolean = false, signIn: Boolean = false) {
        assumeTrue(out != null)
        val dir = Files.createTempDirectory("add-account").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val switcher = AccountSwitcher(AccountBook(AccountStore(File(dir, Accounts.FILE_NAME))), Host, base = { Folders(dir) })
        runBlocking {
            listOf("Asha", "Ben").take(names).forEachIndexed { index, who ->
                if (index > 0) switcher.add()
                switcher.noteSignedIn(SignedInAs(switcher.profiles.value.activeId, Host.generation, 100L + index, who, null))
            }
            if (signIn) switcher.add()
        }
        val flow = ProfileFlow(switcher, Quiet, scope)
        runComposeUiTest {
            mainClock.autoAdvance = false
            setContent {
                TmMaterialTheme(dark = true) {
                    Surface(Modifier.fillMaxSize(), color = Tone.background) {
                        ProfilesGate(flow, signInStep = signIn) {
                            if (signIn) SignInScreen(AuthState.Qr("tg://login?token=AAAA")) else Text("Home")
                        }
                    }
                }
            }
            settle()
            if (signIn) runOnUiThread { flow.close() }
            if (add) {
                runOnUiThread { flow.close() }
                settle()
                runOnUiThread { flow.add() }
            }
            settle()
            save(name)
        }
        scope.cancel()
    }

    private fun ComposeUiTest.settle() = repeat(20) {
        mainClock.advanceTimeBy(100)
        Thread.sleep(30)
    }

    private fun ComposeUiTest.save(name: String) {
        val image = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
        javax.imageio.ImageIO.write(image, "png", File(out!!).apply { mkdirs() }.resolve("$name.png"))
    }

    private class Folders(private val root: File) : Paths {
        override val databaseDir get() = File(root, "tdlib").apply { mkdirs() }
        override val filesDir get() = File(root, "cache")
        override val downloadsDir get() = File(root, "downloads")
        override fun disk() = DiskInfo(50L shl 30, 100L shl 30)
    }

    private object Host : ClientHost {
        var generation = 1L
        override suspend fun reopen(paths: Paths, timeoutMs: Long, onClosed: () -> Unit): Boolean {
            onClosed()
            generation++
            return true
        }
        override suspend fun awaitOpen() = Unit
        override suspend fun endSession(timeoutMs: Long) = true
        override fun sessionNow(): Long = generation
        override val signedIn: Flow<SignedInAs> = emptyFlow()
    }

    private object Quiet : ProfilePlatform {
        override fun playing() = false
        override fun downloading() = false
        override suspend fun beforeSwitch(onWaiting: (List<String>) -> Unit) = Unit
        override suspend fun switchCancelled() = Unit
        override suspend fun wipe(profile: Profile, last: Boolean, deleteDownloads: Boolean) = Unit
        override fun say(text: String) = Unit
    }
}
