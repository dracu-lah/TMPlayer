package com.tmplayer.data

import android.app.Activity
import android.content.Context

/**
 * The reviewer demo (CP35): sample videos with no Telegram account, in the Google Play build only.
 * [createDemoEntry] gives one there and null in every other build, which then carries no demo
 * class at all ([Store.demo]).
 */
interface DemoEntry {
    /** Opens the demo over [activity], the sign in screen. Pressing it again while it opens does nothing. */
    fun open(activity: Activity)

    /** Deletes what a demo left on disk if the process ended inside it. Cheap when there is nothing. */
    fun sweep(context: Context)
}
