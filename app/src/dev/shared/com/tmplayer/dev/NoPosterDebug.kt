package com.tmplayer.dev

import com.tmplayer.data.NoPosterFilter
import com.tmplayer.ui.browse.DebugGridHook
import com.tmplayer.ui.browse.DebugGridTools

/**
 * The words of the debug "No poster only" switch (owner, 2026-12-08): hard-coded English on
 * purpose, in the dev source set that only the debug and preview builds compile, so a release has
 * neither the switch nor these strings and nothing here needs a translation. [install] is called by
 * name from `App.onCreate` in those builds.
 */
object NoPosterDebug : DebugGridHook {

    @JvmStatic
    fun install() {
        DebugGridTools.hook = NoPosterDebug
    }

    override val groupTitle: String = "Debug"

    override val noPosterLabel: String = "No poster only (films, shows, files)"

    override fun caption(why: NoPosterFilter.Why, title: String, year: Int?): String {
        val parsed = buildString {
            append(title.ifBlank { "(no title)" })
            if (year != null) append(" (").append(year).append(')')
        }
        val reason = when (why) {
            NoPosterFilter.Why.NotSearchedYet -> "not searched yet"
            NoPosterFilter.Why.NoMatch -> "no TMDB match"
            NoPosterFilter.Why.NotBackedUp -> "match not backed by year or runtime"
            NoPosterFilter.Why.ProviderHasNone -> "the match has no poster"
            NoPosterFilter.Why.NoTitle -> "no title in the name"
        }
        return "$parsed: $reason"
    }
}
