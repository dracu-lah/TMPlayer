package com.tmplayer.data

/**
 * Which web addresses a phone opens in a browser tab over TMPlayer (Back returns to the same
 * screen), and which it hands to the browser or the app that owns them.
 *
 * In the tab: only the information pages the app itself offers, by name. Everything else goes
 * outside: Telegram, payments and donations, sign in pages, stores, downloads, videos, and whatever
 * is not https. An address out of a message or a chat description never asks this at all.
 */
object LinkTarget {
    /** These hosts and their subdomains: our own site, and the credits and services. */
    private val HOSTS = listOf(
        "tmplayer.org",
        "themoviedb.org",
        "anilist.co",
        "tvmaze.com",
        "omdbapi.com",
        "wikidata.org",
        "opensubtitles.com",
        "subdl.com",
        "sentry.io",
    )

    /** The source code's front page. Its releases, issues and sponsors pages go outside. */
    private const val SOURCE = "https://github.com/dracu-lah/TMPlayer"

    // The host ends at the path, the query or the fragment: a user@, a backslash or another port
    // does not match, so the host read here is the host the browser goes to.
    private val HTTPS = Regex("""[Hh][Tt][Tt][Pp][Ss]://([A-Za-z0-9.-]+)(?::443)?(?:[/?#].*)?""")

    fun inTab(url: String): Boolean {
        if (url.removeSuffix("/") == SOURCE) return true
        val host = HTTPS.matchEntire(url)?.groupValues?.get(1)?.lowercase() ?: return false
        return HOSTS.any { host == it || host.endsWith(".$it") }
    }
}
