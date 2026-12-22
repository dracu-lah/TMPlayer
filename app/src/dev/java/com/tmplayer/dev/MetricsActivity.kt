package com.tmplayer.dev

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * "TMPlayer metrics", a launcher entry of the debug and preview builds: what [ScreenProfiler] recorded,
 * read on the phone itself, with no computer. It runs in a task of its own and records nothing of itself.
 * Plain views and plain English, as everything in src/dev.
 */
class MetricsActivity : Activity() {

    private lateinit var table: TextView
    private lateinit var hudSwitch: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()
        hudSwitch = button("") {
            ScreenProfiler.setHud(!ScreenProfiler.hudOn, remember = true)
            refresh()
        }
        val buttons = LinearLayout(this).apply {
            addView(hudSwitch)
            addView(button("Start over") {
                ScreenProfiler.reset()
                refresh()
            })
            addView(button("Share") { share() })
        }
        table = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setPadding(0, pad, 0, pad)
        }
        val scroll = ScrollView(this).apply {
            isFocusable = true
            addView(HorizontalScrollView(this@MetricsActivity).apply { addView(table) })
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                setPadding(pad, pad, pad, pad)
                addView(buttons)
                addView(scroll)
            },
        )
        hudSwitch.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun refresh() {
        hudSwitch.text = if (ScreenProfiler.hudOn) "Overlay: on" else "Overlay: off"
        table.text = if (Build.VERSION.SDK_INT < 24) {
            "Frame metrics need Android 7 or newer."
        } else {
            val screens = ScreenProfiler.summaries()
            listOf(
                MetricsText.header(ScreenProfiler.about()),
                MetricsText.table(screens),
                MetricsText.coverage(screens.keys),
            ).joinToString("\n\n")
        }
    }

    private fun share() {
        val text = MetricsText.share(ScreenProfiler.device(), ScreenProfiler.refreshHz(), ScreenProfiler.hudOn, ScreenProfiler.summaries(), ScreenProfiler.about())
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { startActivity(Intent.createChooser(send, "Share metrics")) }
    }
}
