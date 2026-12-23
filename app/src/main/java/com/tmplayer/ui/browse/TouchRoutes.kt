package com.tmplayer.ui.browse

/** Where Back goes between the pages the phone's floating bar reaches. */
internal object TouchRoutes {
    /**
     * Where Back from [to] should go, when [to] was opened from [from].
     *
     * Settings and Downloads sit side by side behind the bar's picture ([lateral]): stepping from one to the
     * other is a change of page, not a step deeper, so Back from the second goes where Back from
     * the first went ([fromBack]) rather than bouncing between the two. When that is [to] itself
     * (Downloads opened from Settings' Cached videos row, then Settings from the popover), [to] keeps the
     * Back it had ([toBack]). Anything that would still land on a side page falls back to [home].
     *
     * On a television neither is a side page ([sidePage]): Back returns to the page [to] was opened from,
     * unless that page was itself opened from [to], when going back to it would bounce between the two.
     */
    fun <T> backTarget(to: T, from: T, fromBack: T?, toBack: T?, lateral: (T) -> Boolean, home: T): T {
        if (!lateral(from) && fromBack == to) return toBack?.takeUnless { it == to || it == from } ?: home
        val target = if (lateral(from)) fromBack ?: home else from
        if (target == to) return toBack?.takeUnless { it == to || lateral(it) } ?: home
        return if (lateral(target)) home else target
    }

    /**
     * Whether Settings or Downloads ([behindPicture]) is a side page here. Only on the phone: a
     * television's Downloads is a tab of its top bar, so Back from Settings returns to it.
     */
    fun sidePage(behindPicture: Boolean, tv: Boolean): Boolean = behindPicture && !tv
}
