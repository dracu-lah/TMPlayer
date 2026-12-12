package com.tmplayer.online

import com.tmplayer.platform.Logger

/**
 * The one log line for a provider call that did not come back Ok: the method, where it went
 * (scheme, host and path only, since SubDL carries its key in the query) and why. Never the key,
 * the account token or the password, none of which reach this function. Tagged `TMPlayer` so a
 * `logcat -s TMPlayer` on a viewer's device shows it.
 */
internal object ProviderLog {
    const val TAG = "TMPlayer"

    private val WHITESPACE = Regex("\\s+")

    fun failed(provider: String, method: String, url: String, why: String, error: Throwable? = null) {
        Logger.w(TAG, "$provider $method ${where(url)} failed: $why", error)
    }

    fun status(provider: String, method: String, url: String, response: HttpResponse) {
        val said = response.text.take(200).replace(WHITESPACE, " ").trim()
        failed(provider, method, url, "HTTP ${response.code}" + if (said.isEmpty()) "" else ": $said")
    }

    /** The address without its query string. */
    fun where(url: String): String = url.substringBefore('?').substringBefore('#')

    /** The failure's class and message; a [NetworkFailure] is described by what it wraps. */
    fun describe(e: Throwable): String {
        val shown = (e as? NetworkFailure)?.cause ?: e
        return (shown::class.simpleName ?: "Exception") + (shown.message?.let { ": $it" } ?: "")
    }

    /**
     * A metadata or picture call that failed (2026-12-07): the provider, the host and the kind of
     * failure ([NetworkFailure.Kind.word], or `HTTP 403`), and the exception's class. Never the
     * path, the query, a key, a title or a file name, and not the exception's message either, which
     * on Android names the device's own address. [quiet] is how many failures of this host the
     * once-a-minute limit ([SourceHealth.logTurn]) left out since the last line.
     */
    fun metadata(host: String, why: String, quiet: Int = 0) {
        val more = if (quiet > 0) ", $quiet more since the last line" else ""
        Logger.w(TAG, "Metadata ${providerOf(host)} $host failed: $why$more")
    }

    /** A host whose breaker had opened answered again. */
    fun recovered(host: String) {
        Logger.i(TAG, "Metadata ${providerOf(host)} $host reachable again")
    }

    /**
     * [host] (TMDB's) could not be reached on this network ([why], a [NetworkFailure.Kind.word]): its
     * calls go through TMPlayer's route until the network changes ([TmdbRoute]). No path or title.
     */
    fun route(host: String, why: String) {
        Logger.i(TAG, "Metadata ${providerOf(host)} $host not reachable ($why): using TMPlayer's route (${TmdbApi.ROUTE_HOST}) until the network changes")
    }

    /** The route answered [code] (a 429 or 503 above its allowance, or an answer not its own): left alone [seconds]. */
    fun routePaused(code: Int, seconds: Long) {
        Logger.w(TAG, "Metadata TMPlayer route ${TmdbApi.ROUTE_HOST} answered HTTP $code: left alone ${seconds}s")
    }

    /** TMPlayer's cache route failed [service] ([MetaProxy]): its API is asked directly for [minutes]. */
    fun metaProxySkipped(service: String, why: String, minutes: Long) {
        Logger.w(TAG, "Metadata TMPlayer cache ${TmdbApi.ROUTE_HOST} for $service: $why; asking $service directly for ${minutes} min")
    }

    /** The provider a metadata or picture host belongs to, for the log line. */
    fun providerOf(host: String): String = when {
        host == TmdbApi.ROUTE_HOST -> "TMPlayer route"
        host.endsWith("themoviedb.org") || host.endsWith("tmdb.org") -> "TMDB"
        "tvmaze" in host -> "TVmaze"
        "anilist" in host || host.endsWith("anili.st") -> "AniList"
        "kitsu" in host -> "Kitsu"
        "jikan" in host -> "Jikan"
        "omdbapi" in host -> "OMDb"
        "wikidata" in host -> "Wikidata"
        "crunchyroll" in host -> "Crunchyroll"
        "aniskip" in host || "anime-skip" in host || "introdb" in host || "haglund" in host -> "Skip times"
        else -> "Other"
    }
}
