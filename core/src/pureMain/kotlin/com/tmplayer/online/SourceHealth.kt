package com.tmplayer.online

import com.tmplayer.platform.IOException
import com.tmplayer.platform.PlainLock
import com.tmplayer.platform.monotonicMillis
import kotlin.concurrent.Volatile

/**
 * How each metadata and picture host has been doing (2026-12-07, after posters stayed blank on a
 * Jio hotspot that blocks TMDB while videos played): the last outcome per host, a breaker that
 * stops waiting on a host the network will not let through, and the once-a-minute limit on the
 * log lines that say so. The API and the pictures share one, through [WatchedTransport].
 *
 * - **Breaker.** Three failures in a row while connecting (DNS, a refused or reset connection, a
 *   failed handshake, a connect timeout) skip the host for 30 seconds; each failure after a skip
 *   doubles it, up to five minutes. Any answer from the host (an error status included: the
 *   network let it through) or a network change ([networkChanged]) closes it. A slow answer, a
 *   read timeout or the device being offline never counts, so a slow phone line is not taken for
 *   a block.
 * - **Recovery.** A host whose breaker had opened and that answers again calls [onRecovered], which
 *   [OnlineMetadata] turns into a new [MetaEpoch], so the tiles on screen with no answer ask again.
 * - **Bounded.** The hosts are the providers' few; past [MAX_HOSTS] the table starts over.
 *
 * [now] is injectable for the tests; any clock that only goes forward will do.
 */
class SourceHealth(private val now: () -> Long = { monotonicMillis() }) {

    /** What a host did last: [word] is `ok`, `http` (with [code]) or a [NetworkFailure.Kind.word]; [at] by [now]. */
    data class Outcome(val word: String, val code: Int, val at: Long)

    private class Host {
        var last: Outcome? = null
        var streak = 0
        var openUntil = 0L
        var skipMs = FIRST_SKIP_MS
        var tripped = false
        var loggedAt: Long? = null
        var quiet = 0
    }

    private val hosts = HashMap<String, Host>()
    private val lock = PlainLock()

    /** Told, outside the lock, when a host whose breaker had opened answers again. */
    @Volatile
    var onRecovered: (() -> Unit)? = null

    /** Whether [host] is being skipped right now. */
    fun skips(host: String): Boolean = lock.locked { (hosts[host]?.openUntil ?: 0L) > now() }

    /** What [host] did last, or null when it has not been asked. */
    fun last(host: String): Outcome? = lock.locked { hosts[host]?.last }

    /** [host] answered with [code]: the network lets it through, so its breaker closes. True when one was open. */
    fun answered(host: String, code: Int): Boolean {
        val closed = lock.locked {
            val entry = entry(host)
            entry.last = Outcome(if (code in 200..299) "ok" else "http", code, now())
            val was = entry.tripped
            entry.reset()
            was
        }
        if (closed) {
            ProviderLog.recovered(host)
            onRecovered?.invoke()
        }
        return closed
    }

    /**
     * [host] gave no answer, failing as [kind]. Only a failure while [connecting] counts towards the
     * breaker; true when this one opened it.
     */
    fun failed(host: String, kind: NetworkFailure.Kind, connecting: Boolean): Boolean = lock.locked {
        val entry = entry(host)
        val at = now()
        entry.last = Outcome(kind.word, 0, at)
        if (!connecting || kind == NetworkFailure.Kind.Skipped || kind == NetworkFailure.Kind.Offline) return@locked false
        entry.streak++
        // Already open: the other requests that were in flight when it opened do not double it.
        if (entry.streak < TRIP_AFTER || entry.openUntil > at) return@locked false
        entry.openUntil = at + entry.skipMs
        entry.skipMs = (entry.skipMs * 2).coerceAtMost(MAX_SKIP_MS)
        entry.tripped = true
        true
    }

    /** Another network, or the same one back: every host gets a fresh chance, directly. The outcomes are kept. */
    fun networkChanged() {
        lock.locked {
            hosts.values.forEach { it.reset() }
            routed.clear()
            routePausedUntil = 0
        }
    }

    // ---- TMPlayer's route ([TmdbRoute]) -------------------------------------------------------

    private val routed = HashSet<String>()
    private var routePausedUntil = 0L

    /** Whether [host]'s calls go through TMPlayer's route on this network. */
    fun routes(host: String): Boolean = lock.locked { host in routed }

    /** [host] could not be reached on this network: its calls go through the route until the network changes. True when this is news. */
    fun routeOn(host: String): Boolean = lock.locked { routed.add(host) }

    /** Whether the route asked to be left alone (a 429 or 503) and its time is not up. */
    fun routePaused(): Boolean = lock.locked { routePausedUntil > now() }

    /** The route is left alone for [ms]. True when it was not paused already. */
    fun pauseRoute(ms: Long): Boolean = lock.locked {
        val at = now()
        val was = routePausedUntil > at
        routePausedUntil = maxOf(routePausedUntil, at + ms)
        !was
    }

    /**
     * Whether a log line about [host] may be written now: the number of lines left out since the
     * last one, or null while the last one is under a minute old.
     */
    fun logTurn(host: String): Int? = lock.locked {
        val entry = entry(host)
        val at = now()
        val last = entry.loggedAt
        if (last != null && at - last < LOG_EVERY_MS) {
            entry.quiet++
            null
        } else {
            val quiet = entry.quiet
            entry.quiet = 0
            entry.loggedAt = at
            quiet
        }
    }

    private fun Host.reset() {
        streak = 0
        openUntil = 0
        skipMs = FIRST_SKIP_MS
        tripped = false
    }

    private fun entry(host: String): Host {
        if (host !in hosts && hosts.size >= MAX_HOSTS) hosts.clear()
        return hosts.getOrPut(host) { Host() }
    }

    companion object {
        /** Connect-level failures in a row that open a host's breaker. */
        const val TRIP_AFTER = 3

        /** The first skip; it doubles with each failure after one, up to [MAX_SKIP_MS]. */
        const val FIRST_SKIP_MS = 30_000L
        const val MAX_SKIP_MS = 5 * 60_000L

        /** At most one log line per host this often. */
        const val LOG_EVERY_MS = 60_000L

        /** Connect timeouts for metadata: an API call, and a picture (a tile waits on it). */
        const val API_CONNECT_MS = 8_000
        const val IMAGE_CONNECT_MS = 6_000

        /** More hosts than the providers have. */
        const val MAX_HOSTS = 64

        fun connectTimeoutFor(host: String): Int =
            if (host in OnlineMetadata.IMAGE_HOSTS) IMAGE_CONNECT_MS else API_CONNECT_MS
    }
}

/**
 * The metadata transport: [inner] with [health] around it. A host whose breaker is open is not
 * asked (a [NetworkFailure] of kind Skipped, at once); every request gets the metadata connect
 * timeout unless it set its own; every failure and every error status is counted and logged
 * through [ProviderLog.metadata], one line per host per minute. A 404 is an answer ("no such
 * title"), a HEAD's status (the warm-up's) does not matter, so neither is logged.
 */
internal class WatchedTransport(private val inner: HttpTransport, private val health: SourceHealth) : HttpTransport {
    override suspend fun send(request: HttpRequest): HttpResponse {
        val host = hostOf(request.url) ?: return inner.send(request)
        if (health.skips(host)) throw NetworkFailure(NetworkFailure.Kind.Skipped, false, "skipped for now")
        val timed = if (request.connectTimeoutMs > 0) request else request.copy(connectTimeoutMs = SourceHealth.connectTimeoutFor(host))
        val response = try {
            inner.send(timed)
        } catch (e: IOException) {
            val (kind, connecting) = NetworkFailure.sort(e)
            health.failed(host, kind, connecting)
            val name = if (e is NetworkFailure) e.message.orEmpty() else e::class.simpleName.orEmpty()
            log(host, kind.word + if (name.isEmpty()) "" else " ($name)")
            throw e
        }
        health.answered(host, response.code)
        val page = response.code in 200..299 && response.header("content-type")?.contains("text/html", ignoreCase = true) == true
        val error = response.code !in 200..299 && response.code != 404
        if (request.method != "HEAD" && (page || error)) log(host, "HTTP ${response.code}" + if (page) ", a web page" else "")
        return response
    }

    private fun log(host: String, why: String) {
        val quiet = health.logTurn(host) ?: return
        ProviderLog.metadata(host, why, quiet)
    }
}
