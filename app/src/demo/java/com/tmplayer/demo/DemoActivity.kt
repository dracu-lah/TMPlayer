package com.tmplayer.demo

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.tmplayer.platform.Logger
import kotlinx.coroutines.launch

/**
 * The demo's screens (CP35): Home, chats, search and Settings over the sample library. Not built
 * yet: it opens the demo again after a process restart and leaves it when it finishes.
 */
class DemoActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DemoSession.attach(this)
        // Back after the process ended inside the demo: Android brings this screen back alone.
        if (!DemoSession.active.value) lifecycleScope.launch { if (!DemoSession.enter(this@DemoActivity)) finish() }
        Logger.i("tm-demo", "demo screens not built yet")
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) DemoSession.leave(this)
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, DemoActivity::class.java)
    }
}
