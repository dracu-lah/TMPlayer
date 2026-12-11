package com.tmplayer.demo

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.tmplayer.platform.Logger

/**
 * The demo's player (CP35): one sample video over HTTPS, or from the demo's downloads. Not built
 * yet: it logs which clip was asked for and closes.
 */
class DemoPlayerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DemoSession.attach(this)
        Logger.i("tm-demo", "player for ${intent.getStringExtra(EXTRA_SLUG)} not built yet")
        finish()
    }

    companion object {
        private const val EXTRA_SLUG = "com.tmplayer.demo.SLUG"

        fun intent(context: Context, clip: DemoClip): Intent =
            Intent(context, DemoPlayerActivity::class.java).putExtra(EXTRA_SLUG, clip.slug)
    }
}
