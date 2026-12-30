package com.tmplayer.desktop.os

/**
 * One press of a media key, counted once.
 *
 * With the player focused, a Play/Pause key can arrive twice: as a key event in the window, and
 * through the system media session (SMTC on Windows, MPRIS on Linux), in either order. The window
 * toggles while the session sends an explicit Play or Pause, so the wrong order pauses and then
 * resumes. Whichever path reports first owns the press; the other path's copy inside [WINDOW_MS]
 * is dropped. Two presses from the same path are never merged, so a real double tap still works.
 * Each kind of press has its own memory: a Next never swallows the Play that follows it.
 */
object MediaKeyEcho {
    const val WINDOW_MS = 400L

    enum class Source { Keyboard, Session }

    /** Which button: play and pause are one, as a toggle on one path may be a Pause on the other. */
    enum class Press { Play, Next, Previous }

    private val last = HashMap<Press, Pair<Source, Long>>()

    /** True when this press should act, false when it is the other path's echo. */
    @Synchronized
    fun claim(source: Source, press: Press = Press.Play, nowMs: Long = System.nanoTime() / 1_000_000): Boolean {
        val before = last[press]
        if (before != null && before.first != source && nowMs - before.second in 0 until WINDOW_MS) {
            // Consumed: a third copy should not find this one to pair with.
            last.remove(press)
            return false
        }
        last[press] = source to nowMs
        return true
    }

    @Synchronized
    internal fun reset() = last.clear()
}
