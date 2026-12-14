package com.tmplayer.data

import android.content.Context
import android.content.Intent

/** Takes a posted notification of this app down again. */
object NoticeActions {

    fun cancel(context: Context, intent: Intent?) {
        val id = intent?.getIntExtra(AppNotices.EXTRA_DISMISS, 0) ?: 0
        if (id != 0) { val _ = runCatching { AppNotices.manager(context).cancel(id) } }
    }
}
