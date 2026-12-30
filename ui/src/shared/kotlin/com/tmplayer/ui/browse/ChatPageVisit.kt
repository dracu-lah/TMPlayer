package com.tmplayer.ui.browse

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.data.Accounts

/**
 * The chip and folder chosen on the Chats page, for this visit only (user, 2026-12-30: the page
 * starts on All chats and All, not on an old choice). Held in memory, never written down, so a
 * fresh start is on the defaults and a value an earlier version stored is never read. Opening a
 * chat or a video, switching tabs or turning the phone keeps it. The app away for more than two
 * minutes ([SearchLifetime], the search's own rule) or another account puts the defaults back.
 * Time in an outside player TMPlayer opened for a video ([handedOver]) is not away.
 * The order of the list is a preference and stays saved.
 */
@Stable
class ChatPageVisit {
    var choice by mutableStateOf(ChatPageChoice())

    /** How many times being away put the defaults back, for what has to move the focus after it. */
    var expiries by mutableIntStateOf(0)
        private set

    var clock: () -> Long = System::currentTimeMillis

    private var leftAtMs: Long? = null
    private var handedOver = false

    /** TMPlayer has just opened an outside player for a video: leaving the screen for it is not being away. */
    fun handedOver() {
        handedOver = true
    }

    /** The app is in front and in use again, so a hand over is over, also one that never left (a chooser shut). */
    fun resumed() {
        handedOver = false
    }

    /** The app left the screen. */
    fun appLeft(nowMs: Long = clock()) {
        if (!handedOver) leftAtMs = leftAtMs ?: nowMs
    }

    /** The app is back on the screen; nothing happens when it never left. */
    fun appBack(nowMs: Long = clock()) {
        val left = leftAtMs ?: return
        leftAtMs = null
        if (!SearchLifetime.keeps(SearchLifetime.processId, left, nowMs)) {
            reset()
            expiries++
        }
    }

    fun reset() {
        choice = ChatPageChoice()
    }

    companion object {
        /** The process's: the phone's, the television's and the desktop window's. */
        val app = ChatPageVisit().also { visit -> Accounts.onSwitch(visit::reset) }
    }
}
