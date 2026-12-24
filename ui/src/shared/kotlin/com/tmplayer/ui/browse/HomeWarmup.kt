package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.WatchLaterRecord

/**
 * Home drawn from the disk before Telegram is ready ([com.tmplayer.data.EarlyHome], UX2): while
 * [waiting], a press on a card cannot open anything yet, so it is [hold]ed, and the shell runs it
 * the moment Telegram is ready, through the same path a press takes on a live Home (so a card whose
 * message was deleted meanwhile ends on its page's own "no longer there", never on a wrong video).
 * Otherwise a press goes straight through.
 */
object HomeWarmup {
    /** True while the shell draws Home from the disk and Telegram is not ready; set by the shell. */
    @Volatile
    var waiting: Boolean = false

    /** Where a held press goes: keeps [press] to run once Telegram is ready; [title] names the card for the Starting pill. */
    @Volatile
    var hold: (title: String, press: () -> Unit) -> Unit = { _, press -> press() }

    /** Read when a card is pressed, not when it is drawn, so the cards never recompose for it. */
    fun gate(open: (MediaItem, String) -> Unit): (MediaItem, String) -> Unit =
        { item, chat -> if (waiting) hold(item.title) { open(item, chat) } else open(item, chat) }

    fun gateResume(open: (ResumeRecord) -> Unit): (ResumeRecord) -> Unit =
        { record -> if (waiting) hold(record.title) { open(record) } else open(record) }

    fun gateLater(open: (WatchLaterRecord) -> Unit): (WatchLaterRecord) -> Unit =
        { record -> if (waiting) hold(record.title) { open(record) } else open(record) }
}
