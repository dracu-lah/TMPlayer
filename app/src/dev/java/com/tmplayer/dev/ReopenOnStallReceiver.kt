package com.tmplayer.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tmplayer.platform.Logger
import com.tmplayer.player.TdByteWindow

/**
 * The test build's switch for [TdByteWindow.reopenOnStall], declared in the preview manifest alone:
 * `adb shell am broadcast -n com.tmplayer.test/com.tmplayer.dev.ReopenOnStallReceiver
 * -a com.tmplayer.REOPEN_ON_STALL --ez on true`. Off again when the process ends.
 */
class ReopenOnStallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TdByteWindow.reopenOnStall = intent.getBooleanExtra("on", false)
        Logger.i("TdDataSource", "reopen on a stall: ${if (TdByteWindow.reopenOnStall) "on" else "off"}")
    }
}
