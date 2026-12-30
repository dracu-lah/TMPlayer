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
 * The order of the list is a preference and stays saved.
 */
@Stable
class ChatPageVisit {
    var choice by mutableStateOf(ChatPageChoice())

    /** How many times being away put the defaults back, for what has to move the focus after it. */
    var expiries by mutableIntStateOf(0)
        private set

    private var leftAtMs: Long? = null

    /** The app left the screen. */
    fun appLeft(nowMs: Long = System.currentTimeMillis()) {
        leftAtMs = leftAtMs ?: nowMs
    }

    /** The app is back on the screen; nothing happens when it never left. */
    fun appBack(nowMs: Long = System.currentTimeMillis()) {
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
