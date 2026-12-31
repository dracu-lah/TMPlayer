package com.tmplayer.online

import com.tmplayer.platform.IOException
import com.tmplayer.platform.PlainLock

/**
 * TVmaze and AniList through TMPlayer's own cache first (T5 of the OMDb proxy plan,
 * 2026-12-12): the web player's server (webapp/tmdb/metaproxy.ts) answers a call many viewers make
 * from Cloudflare's edge cache, so a repeat title loads faster and those free APIs get fewer
 * requests. Pictures are not carried, nor is Jikan: its limit is per address, which Cloudflare's
 * shared addresses would spend for every viewer at once.
 *
 * The server runs on Cloudflare's free plan (100,000 requests a day, shared with the TMDB route),
 * so the API itself is always the way out:
 * - **Direct on any doubt.** A call that fails, times out ([CONNECT_MS], [READ_MS]), answers 429 or
 *   5xx, has no route mark ([TmdbRoute.ROUTE_HEADER]: an older deploy, a page in the way) or a body
 *   that is not whole JSON goes to the API directly, and that service skips the cache for
 *   [SKIP_MS], so a viewer does not wait twice on every call. A network change clears that.
 * - **A refusal is for that call only.** A marked 400 (a call the server does not carry, from a
 *   newer app) or a marked 503 with [BUSY_HEADER] (the server's own allowance or pace, not the
 *   service's) goes direct without the pause.
 * - **What goes.** The same path and parameters, or the same GraphQL body, with only Accept,
 *   Content-Type and the app's User-Agent; no account, chat or file name.
 * - **An answer is an answer.** A marked 200 or 404 is upstream's, passed on as it came, so the
 *   parsers and their rate handling are unchanged.
 *
 * [base] blank asks the API directly, always.
 */
internal class MetaProxy(
    private val inner: HttpTransport,
    private val base: String,
    private val now: () -> Long,
) : HttpTransport {

    enum class Service(val path: String) { TvMaze("tvmaze"), AniList("anilist") }

    private val lock = PlainLock()
    private val skipUntil = HashMap<Service, Long>()

    override suspend fun send(request: HttpRequest): HttpResponse {
        val service = serviceOf(request) ?: return inner.send(request)
        val url = proxyUrl(request, service) ?: return inner.send(request)
        if (lock.locked { (skipUntil[service] ?: 0L) > now() }) return inner.send(request)
        val headers = request.headers.filterKeys { name -> KEPT_HEADERS.any { it.equals(name, ignoreCase = true) } }
        val response = try {
            inner.send(HttpRequest(request.method, url, headers, request.body, CONNECT_MS, READ_MS))
        } catch (e: IOException) {
            skip(service, NetworkFailure.sort(e).first.word)
            return inner.send(request)
        }
        val why = when {
            response.header(TmdbRoute.ROUTE_HEADER) != "1" -> "HTTP ${response.code}, not the route's answer"
            response.code == 200 && !wholeJson(response.body) -> "a broken body"
            response.code == 200 || response.code == 404 -> return response
            response.code in 400..499 && response.code != 429 -> return refused(request, url, headers)
            response.code == 503 && response.header(BUSY_HEADER) == "busy" -> return inner.send(request)
            else -> "HTTP ${response.code}"
        }
        skip(service, why)
        return inner.send(request)
    }

    /**
     * A call the server does not carry goes to the API. A server older than the release day
     * refuses the search that asks for it: should the API then fail too (a network that blocks it),
     * the server is asked the search it knows, which answers with no day.
     */
    private suspend fun refused(request: HttpRequest, url: String, headers: Map<String, String>): HttpResponse {
        val older = request.body?.takeIf { DAY_ASKED in it }?.replace(DAY_ASKED, YEAR_ASKED)
            ?: return inner.send(request)
        suspend fun fromCache(): HttpResponse? = try {
            inner.send(HttpRequest(request.method, url, headers, older, CONNECT_MS, READ_MS))
                .takeIf { it.header(TmdbRoute.ROUTE_HEADER) == "1" && it.code == 200 && wholeJson(it.body) }
        } catch (e: IOException) {
            null
        }
        val direct = try {
            inner.send(request)
        } catch (e: IOException) {
            return fromCache() ?: throw e
        }
        return if (direct.code == 200) direct else fromCache() ?: direct
    }

    private fun skip(service: Service, why: String) {
        lock.locked { skipUntil[service] = now() + SKIP_MS }
        ProviderLog.metaProxySkipped(service.path, why, SKIP_MS / 60_000)
    }

    /** Another network: the cache gets a fresh chance. */
    fun networkChanged() {
        lock.locked { skipUntil.clear() }
    }

    private fun serviceOf(request: HttpRequest): Service? = when {
        request.method == "GET" && request.url.startsWith("${TvMazeApi.BASE}/") -> Service.TvMaze
        request.method == "POST" && request.url == AniListApi.BASE && request.body != null -> Service.AniList
        else -> null
    }

    /** Where [request] goes on the route, or null when [base] is blank. */
    private fun proxyUrl(request: HttpRequest, service: Service): String? {
        val root = base.trim().trimEnd('/').takeIf { it.isNotEmpty() } ?: return null
        return when (service) {
            Service.TvMaze -> "$root/tvmaze/" + request.url.removePrefix("${TvMazeApi.BASE}/")
            Service.AniList -> "$root/anilist"
        }
    }

    companion object {
        /** The route on the web player's server ([TmdbApi.ROUTE]); its three paths are added here. */
        const val BASE = TmdbApi.ROUTE

        /** Short: the API is there to ask instead, so a slow route costs a few seconds once. */
        const val CONNECT_MS = 2_500
        const val READ_MS = 5_000

        /** How long a service asks its API directly after the route failed it. */
        const val SKIP_MS = 10 * 60_000L

        /** The server's mark on a refusal of its own (metaproxy.ts BUSY_HEADER). */
        const val BUSY_HEADER = "X-Meta-Proxy"

        /** AniListApi.QUERY's date, and what it asked before the release day. */
        private const val DAY_ASKED = "startDate { year month day } title"
        private const val YEAR_ASKED = "startDate { year } title"

        private val KEPT_HEADERS = listOf("Accept", "Content-Type", "User-Agent")

        /** Whether [body] looks like a whole JSON object or list: one cut short ends elsewhere. */
        internal fun wholeJson(body: ByteArray): Boolean {
            var first = 0
            var last = body.size - 1
            while (first <= last && body[first].isBlankByte()) first++
            while (last > first && body[last].isBlankByte()) last--
            if (first >= last) return false
            val open = body[first].toInt().toChar()
            val close = body[last].toInt().toChar()
            return (open == '{' && close == '}') || (open == '[' && close == ']')
        }

        private fun Byte.isBlankByte(): Boolean = this == SPACE || this == TAB || this == LF || this == CR

        private const val SPACE: Byte = 32
        private const val TAB: Byte = 9
        private const val LF: Byte = 10
        private const val CR: Byte = 13
    }
}
