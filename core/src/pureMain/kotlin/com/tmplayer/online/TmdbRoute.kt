package com.tmplayer.online

import com.tmplayer.platform.IOException
import com.tmplayer.platform.LruMap
import com.tmplayer.platform.monotonicMillis
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Marks the calls of something the viewer opened (a search, a details page), see [askedByViewer]. */
private object AskedByViewer : CoroutineContext.Element, CoroutineContext.Key<AskedByViewer> {
    override val key: CoroutineContext.Key<*> get() = this
}

/** [block] asked by the viewer, not by a tile: after a pause its calls are not spaced out behind the tiles'. */
suspend fun <T> askedByViewer(block: suspend () -> T): T = withContext(AskedByViewer) { block() }

internal suspend fun askedByViewer(): Boolean = currentCoroutineContext()[AskedByViewer] != null

/**
 * TMPlayer's own way to TMDB (fix 6 of the network plan, 2026-12-07): some networks do not let
 * TMDB through (a Jio hotspot answers its names with nothing, others reset the connection during
 * the handshake), so posters and details stayed blank while videos played. When a call to TMDB's
 * API or picture host fails at network level ([NetworkFailure.sort]: while connecting, or skipped
 * by [SourceHealth]'s breaker), the same call goes to the web player's server
 * ([TmdbApi.ROUTE], webapp/tmdb/handler.ts), and every later call to that host does too until the
 * network changes ([SourceHealth.networkChanged]), when TMDB is asked directly again first; without one,
 * a call now and then tries TMDB itself ([SourceHealth.tryDirect]).
 *
 * - **Never on an answer.** Any HTTP answer from TMDB (a 404, a refused key, a block page) is
 *   TMDB's or the network's say and is handled as before; only a call that got no answer moves.
 * - **What goes.** The call's path and parameters with the key left out ([TmdbApi.routeUrl]): the
 *   cleaned title, the year, TMDB or IMDb ids, the language, as the web player sends. Only Accept
 *   and the app's User-Agent (its version) as headers. No key, account, chat or file name.
 * - **Quiet when busy.** The server answers 429 or 503 with Retry-After above its allowance (it is
 *   on Cloudflare's free plan): the route is then left alone for that long, every call meanwhile
 *   fails at once as skipped, and a 429 reaches [TmdbApi] as a throttle, which pauses TMDB. An
 *   answer is an answer, so the route's own breaker never opens on these. The server counts
 *   answers and pictures apart, so each has its own pause; after one, calls are spaced
 *   [PACED_GAP_MS] apart for a while, so the tiles waiting do not all ask at once.
 * - **Nothing asked twice soon.** The route's last answers are kept for [KEPT_MS]: a title is
 *   several calls, and one cut off half way by a pause starts again from what it already has.
 * - **Its own answers only.** An answer without the server's mark ([ROUTE_HEADER]: an older
 *   deploy, a page something put in the way) is not passed on: a 404 from it would read as "no
 *   such title" and be kept. The route is left alone a while instead.
 *
 * [inner] is the watched transport ([WatchedTransport]), so the route's host has its own health.
 */
internal class TmdbRoute(
    private val inner: HttpTransport,
    private val health: SourceHealth,
    private val route: String = TmdbApi.ROUTE,
    private val now: () -> Long = { monotonicMillis() },
    sleep: suspend (Long) -> Unit = { delay(it) },
) : HttpTransport {

    private class Kept(val response: HttpResponse, val at: Long)

    private val kept = LruMap<String, Kept>(KEPT_ANSWERS)
    private val apiPace = RateLimiter(PACED_GAP_MS, now, sleep)
    private val imagePace = RateLimiter(PACED_GAP_MS, now, sleep)

    override suspend fun send(request: HttpRequest): HttpResponse {
        val host = hostOf(request.url)
        if (host != TmdbApi.API_HOST && host != TmdbApi.IMAGE_HOST) return inner.send(request)
        if (!health.routes(host)) {
            try {
                return inner.send(request)
            } catch (e: IOException) {
                val (kind, connecting) = NetworkFailure.sort(e)
                val blocked = kind == NetworkFailure.Kind.Skipped || (connecting && kind != NetworkFailure.Kind.Offline)
                if (!blocked) throw e
                if (health.routeOn(host)) ProviderLog.route(host, kind.word)
                return viaRoute(request, host) ?: throw e
            }
        }
        if (request.method == "GET" && health.tryDirect(host)) {
            try {
                return inner.send(request).also { health.routeOff(host) }
            } catch (_: IOException) {
                // Still no way through: the route carries this one too.
            }
        }
        return viaRoute(request, host) ?: throw NetworkFailure(NetworkFailure.Kind.Skipped, false, "not carried by the route")
    }

    /** [request] through the route, or null when the route does not carry it (a HEAD, a size it lacks). */
    private suspend fun viaRoute(request: HttpRequest, host: String): HttpResponse? {
        if (request.method != "GET") return null
        val url = TmdbApi.routeUrl(request.url, route) ?: return null
        val pictures = host == TmdbApi.IMAGE_HOST
        // Pictures are kept on the disk by their own cache.
        if (!pictures) kept[url]?.takeIf { now() - it.at < KEPT_MS }?.let { return it.response }
        val key = pauseKey(host)
        stopWhilePaused(key)
        // What the viewer opened goes ahead of the tiles; a running pause still holds it.
        if (health.paced(key) && currentCoroutineContext()[AskedByViewer] == null) {
            (if (pictures) imagePace else apiPace).acquire()
            // Asked to wait again while this one stood in line.
            stopWhilePaused(key)
        }
        val headers = request.headers.filterKeys { it.equals("Accept", ignoreCase = true) || it.equals("User-Agent", ignoreCase = true) }
        val routed = HttpRequest("GET", url, headers)
        // The permit is taken after the pacing, so another source's picture never queues behind it;
        // a refusal is noted before it is given back.
        val gate = request.gate ?: return carry(routed, key, pictures)
        return gate.withTurn {
            stopWhilePaused(key)
            withContext(NonCancellable) { carry(routed, key, pictures).also { request.keep?.invoke(it) } }
        }
    }

    /** [routed] on the wire, and what its answer says about the route. */
    private suspend fun carry(routed: HttpRequest, key: String, pictures: Boolean): HttpResponse {
        val response = inner.send(routed)
        if (response.code == 429 || response.code == 503) {
            val waitMs = response.header("retry-after")?.trim()?.toLongOrNull()?.let { it * 1000 }?.coerceIn(MIN_PAUSE_MS, MAX_PAUSE_MS) ?: DEFAULT_PAUSE_MS
            if (health.pause(key, waitMs)) ProviderLog.routePaused(response.code, waitMs / 1000)
            return response
        }
        if (response.header(ROUTE_HEADER) != "1") {
            if (health.pause(key, NOT_ROUTE_PAUSE_MS)) ProviderLog.routePaused(response.code, NOT_ROUTE_PAUSE_MS / 1000)
            throw NetworkFailure(NetworkFailure.Kind.Other, false, "not the route's answer")
        }
        if (!pictures && response.code == 200) kept[routed.url] = Kept(response, now())
        return response
    }

    private fun stopWhilePaused(key: String) {
        if (health.paused(key)) throw NetworkFailure(NetworkFailure.Kind.Skipped, false, "route paused")
    }

    companion object {
        /** The route's [SourceHealth.pause] key for [host]'s calls. */
        fun pauseKey(host: String): String = "route|$host"

        /** The gap between calls after a pause: 4 a second, the server's refill. */
        const val PACED_GAP_MS = 250L

        /** The route's answers kept, and for how long. */
        const val KEPT_ANSWERS = 256
        const val KEPT_MS = 10 * 60_000L

        /** The server's mark on its own answers (handler.ts `ROUTE_HEADER`). */
        const val ROUTE_HEADER = "X-TMPlayer-Route"

        /** How long the route is left alone after a 429 or 503: what it asks, within these. */
        const val MIN_PAUSE_MS = 5_000L
        const val DEFAULT_PAUSE_MS = 60_000L
        const val MAX_PAUSE_MS = 10 * 60_000L

        /** After an answer that is not the route's own. */
        const val NOT_ROUTE_PAUSE_MS = 5 * 60_000L
    }
}
