package com.tmplayer.demo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Thumbnails
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.ui.components.LocalSheetHost
import com.tmplayer.ui.components.PhoneSheetHost
import com.tmplayer.ui.components.StillWhenVisible
import com.tmplayer.ui.components.TopMessageHost
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.noteTouchOrigin
import com.tmplayer.ui.components.showMessage
import com.tmplayer.ui.components.tvReachRoot
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.launch

/**
 * The demo's screens (CP35): Home with the "Demo mode" banner, the chats, a chat's grid, video
 * pages, search, Downloads and Settings over the sample library ([DemoShell]), above the sign in
 * (MainActivity) in the same task. Drawn only once [DemoSession.enter] has opened the sandbox, so
 * every store the screens build is the demo's copy; after a process restart inside the demo it
 * opens the demo again. Finishing it, by Back at the root or either Sign in, leaves the demo.
 */
class DemoActivity : ComponentActivity() {

    /** Bumped when an intent asks for the Downloads page (the download notification's tap). */
    private val openDownloads = mutableIntStateOf(0)

    private val notificationAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // The download runs either way; without notifications its progress is on the Downloads page only.
        if (!granted) showMessage(this, L.notifyOffBody)
    }

    // The TV resources follow the app's layout, not only the system's UI mode, as in MainActivity.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        FormFactor.uiModeOverride(newBase)?.let { wanted ->
            runCatching { applyOverrideConfiguration(wanted) }
                .onFailure { Logger.w(TAG, "ui mode override failed", it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (FormFactor.isTv(this) && !FormFactor.isTv(applicationContext)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        DemoSession.attach(this)
        // Under every Back the screens handle themselves (they register later, so they come first).
        onBackPressedDispatcher.addCallback(this) { DemoSession.leave(this@DemoActivity) }
        if (intent.getBooleanExtra(DemoDownloads.EXTRA_OPEN, false)) openDownloads.intValue++
        if (DemoSession.active.value) {
            show()
        } else {
            // Back after the process ended inside the demo: Android brings this screen back alone.
            lifecycleScope.launch { if (DemoSession.enter(this@DemoActivity)) show() else finish() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(DemoDownloads.EXTRA_OPEN, false)) openDownloads.intValue++
    }

    private fun show() {
        // The demo's pictures are full size, not Telegram's 40 px previews: no blur over them.
        Thumbnails.softenMini = false
        val pictures = DemoPictures.reader(this)
        val library = DemoLibrary(pictures)
        val actions = DemoActions(
            play = { clip -> startActivity(DemoPlayerActivity.intent(this, clip)) },
            playFromStart = { clip -> startActivity(DemoPlayerActivity.intent(this, clip, fromStart = true)) },
            download = ::download,
            leave = { DemoSession.leave(this) },
        )
        setContent {
            TMPlayerTheme {
                val dark = LocalDarkTheme.current
                LaunchedEffect(dark) {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                CompositionLocalProvider(LocalSheetHost provides PhoneSheetHost) {
                    Box(Modifier.fillMaxSize().background(Tone.background).noteTouchOrigin().tvReachRoot()) {
                        StillWhenVisible(enabled = !isTouch()) {
                            DemoShell(library, pictures, actions, openDownloads.intValue)
                        }
                        TopMessageHost()
                    }
                }
            }
        }
    }

    /** Starts [clip]'s download, then on a phone with Android 13 asks once for notifications, so its progress shows in the shade. */
    private fun download(clip: DemoClip) {
        DemoDownloads.start(this, clip)
        if (DemoSession.askedNotifications || FormFactor.isTv(this) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        DemoSession.askedNotifications = true
        runCatching { notificationAsk.launch(Manifest.permission.POST_NOTIFICATIONS) }
            .onFailure { Logger.w(TAG, "the notification question could not be put", it) }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            Thumbnails.softenMini = true
            // The remote's place on the demo's Home means nothing on the real one.
            com.tmplayer.ui.browse.HomeFocusMemory.forget()
            DemoSession.leave(this)
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "tm-demo"

        fun intent(context: Context): Intent = Intent(context, DemoActivity::class.java)
    }
}
