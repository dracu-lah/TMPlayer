package com.tmplayer.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** `adb shell am broadcast -a com.tmplayer.DUMP_PERF [--ez reset true | --ez hud true]`: see [ScreenProfiler]. */
class PerfDumpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("hud")) {
            ScreenProfiler.setHud(intent.getBooleanExtra("hud", false))
            if (!intent.hasExtra("reset")) return
        }
        val file = ScreenProfiler.dump(context)
        android.util.Log.i("tm-perf-dump", "file ${file?.absolutePath}")
        if (intent.getBooleanExtra("reset", false)) ScreenProfiler.reset()
    }
}
