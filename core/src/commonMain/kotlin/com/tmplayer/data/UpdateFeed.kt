package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI

/** A failure the viewer can be told about in words, rather than as "something went wrong". */
internal class UpdateFailure(val text: String) : java.io.IOException(text)

/** One downloadable file of a release. [sha256] is null when the source did not say. */
data class ReleaseAsset(
    val url: String,
    val sha256: String? = null,
    val size: Long = 0,
) {
    val name: String get() = url.substringAfterLast('/')
}

/**
 * The newest TMPlayer release, as every target reads it.
 *
 * [assets] is keyed the way `site/public/latest.json` keys it ("android-universal", "windows-x64-msi",
 * "linux-x64-appimage" and so on, see [UpdateFeed.keyFor]), whichever source it came from, so
 * picking a package is the same lookup on the phone and on a computer. A key is simply absent when
 * a release does not carry that file, as the portable zip, the deb, the rpm and the Flatpak are
 * absent from every release after 1.21.0.
 */
data class Release(
    val version: String,
    val pageUrl: String,
    val notes: String = "",
    /**
     * The same notes as a list, one change per item: `latest.json`'s `changes`, or the leading
     * "- " list of the GitHub release page. Empty from a feed written before 1.27.1, which only
     * has [notes]; [points] reads those instead.
     */
    val changes: List<String> = emptyList(),
    val assets: Map<String, ReleaseAsset> = emptyMap(),
    /** The release's `SHA256SUMS` file, for an asset whose own hash is not known. */
    val checksumsUrl: String? = null,
    /**
     * Whether the Google Play page of TMPlayer is live: `latest.json`'s `playListed`, on only for a
     * plain `true`. Null from GitHub, which cannot say, so what was last learned stays.
     */
    val playListed: Boolean? = null,
)

/**
 * Where a new version is learned of, and how two versions are put in order. One of each for the
 * phone, the TV and the desktop.
 *
 * The first place asked is `latest.json` on the project's site: a static file on a CDN, with no
 * quota. The GitHub API is the fallback, for when the site cannot be reached: it allows an
 * anonymous caller sixty requests an hour per address, shared by everything behind the same router,
 * and a conditional request answered with 304 still counts, so it cannot be the first call of
 * every launch on every device.
 *
 * Neither ever names a pre-release: the site's feed is written by stable tags alone, and GitHub's
 * `releases/latest` passes over pre-releases by definition. An install with "Get test versions"
 * on also reads GitHub's release list, pre-releases included ([newest]).
 */
object UpdateFeed {

    const val FEED_URL = "https://tmplayer.org/latest.json"
    private const val REPO = "dracu-lah/TMPlayer"
    private const val GITHUB_LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    /** The newest releases, pre-releases included (and drafts, which only the owner is shown). */
    const val GITHUB_RELEASES = "https://api.github.com/repos/$REPO/releases?per_page=10"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"

    /** What an HTTP GET answered: the status and, for a 2xx, the body. */
    data class Answer(val code: Int, val body: String)

    /**
     * Asks the site, then GitHub. Throws [UpdateFailure] with a sentence for the viewer when
     * neither answered with a release.
     */
    fun latest(userAgent: String, get: (url: String, headers: Map<String, String>) -> Answer = ::httpGet): Release {
        val headers = mapOf("User-Agent" to userAgent)
        val fromSite = runCatching {
            val answer = get(FEED_URL, headers)
            if (answer.code !in 200..299) throw UpdateFailure(L.updateSiteAnswered(answer.code.toString()))
            parseFeed(answer.body) ?: throw UpdateFailure(L.updateSiteUnreadable)
        }
        fromSite.getOrNull()?.let { return it }
        Logger.w(TAG, "Update feed unavailable, asking GitHub: ${fromSite.exceptionOrNull()?.message}")

        return parseGitHub(askGitHub(GITHUB_LATEST, headers, get)) ?: throw UpdateFailure(L.updateNoVersion)
    }

    /**
     * The release to offer: [latest], and with [testVersions] on also the newest of GitHub's
     * release list, pre-releases included, whichever of the two is newer ([choose]). A list that
     * cannot be read costs only the test versions: the stable answer still comes back, and only
     * when neither answered is the stable source's failure thrown.
     */
    fun newest(
        userAgent: String,
        testVersions: Boolean,
        get: (url: String, headers: Map<String, String>) -> Answer = ::httpGet,
    ): Release {
        if (!testVersions) return latest(userAgent, get)
        val stable = runCatching { latest(userAgent, get) }
        val test = runCatching {
            parseGitHubList(askGitHub(GITHUB_RELEASES, mapOf("User-Agent" to userAgent), get))
        }
        test.exceptionOrNull()?.let { Logger.w(TAG, "Test versions unavailable: ${it.message}") }
        val site = stable.getOrNull()?.playListed
        return choose(stable.getOrNull(), test.getOrNull())?.copy(playListed = site)
            ?: throw (stable.exceptionOrNull() ?: UpdateFailure(L.updateNoVersion))
    }

    /**
     * The newer of the stable answer and the newest test version. A tie goes to the stable one,
     * which comes from the site's feed with its notes written for the popup.
     */
    fun choose(stable: Release?, test: Release?): Release? = when {
        stable == null -> test
        test == null -> stable
        compare(test.version, stable.version) > 0 -> test
        else -> stable
    }

    /** A GET to GitHub's API: its body, or [UpdateFailure] with the sentence for the viewer. */
    private fun askGitHub(
        url: String,
        headers: Map<String, String>,
        get: (url: String, headers: Map<String, String>) -> Answer,
    ): String {
        // GitHub asks every caller to name itself and answers 403 to some that do not.
        val answer = runCatching {
            get(url, headers + ("Accept" to "application/vnd.github+json"))
        }.getOrElse { throw UpdateFailure(L.updateUnreachable) }
        if (answer.code !in 200..299) {
            // An anonymous caller gets sixty requests an hour per address, and a household behind
            // one address can spend them, so rate limiting is worth naming rather than reporting
            // as a network that is down.
            throw UpdateFailure(
                if (answer.code == 403 || answer.code == 429) {
                    L.updateRateLimited
                } else {
                    L.updateGithubAnswered(answer.code.toString())
                },
            )
        }
        return answer.body
    }

    /** An asset link this updater fetches: https, with a host. */
    internal fun isHttps(url: String): Boolean = url.startsWith("https://", ignoreCase = true) && url.length > "https://".length

    /** `latest.json`, schema 1. Null when it is not that. */
    fun parseFeed(json: String): Release? = runCatching {
        val root = JSONObject(json)
        if (root.optInt("schema", 0) != 1) return null
        val version = root.optString("version").removePrefix("v")
        if (version.isBlank()) return null
        val assets = buildMap {
            val list = root.optJSONObject("assets") ?: return@buildMap
            for (key in list.keys()) {
                val asset = list.optJSONObject(key) ?: continue
                // https only: an http asset would come down in clear on an Android 6 TV, which reads no
                // network security config (security audit L9). The signer check still guards the APK.
                val url = asset.optString("url").takeIf { isHttps(it) } ?: continue
                put(
                    key,
                    ReleaseAsset(
                        url = url,
                        sha256 = asset.optString("sha256").takeIf { it.length == 64 },
                        size = asset.optLong("size"),
                    ),
                )
            }
        }
        Release(
            version = version,
            pageUrl = root.optString("releaseUrl").ifBlank { "$RELEASES_PAGE/tag/v$version" }, // i18n-ok: a JSON field
            notes = root.optString("notes").trim(),
            changes = buildList {
                val list = root.optJSONArray("changes") ?: return@buildList
                for (i in 0 until list.length()) list.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
            },
            assets = assets,
            playListed = root.opt("playListed") == true,
        )
    }.getOrNull()

    /**
     * The API's `releases/latest` answer, reduced to the same shape. Its assets carry a `digest`
     * ("sha256:...") these days, which is used when present; the checksum file covers the rest.
     */
    fun parseGitHub(json: String): Release? = runCatching { parseGitHub(JSONObject(json)) }.getOrNull()

    /**
     * The API's release list, pre-releases included: the newest by version of those that are
     * published and carry at least one package. Drafts are left out, and so is a file still being
     * uploaded, so a release the workflow is publishing at this moment is not offered half there.
     */
    fun parseGitHubList(json: String): Release? = runCatching {
        val list = JSONArray(json)
        var best: Release? = null
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            if (item.optBoolean("draft")) continue
            val release = parseGitHub(item) ?: continue
            if (release.assets.isEmpty()) continue
            if (best == null || compare(release.version, best.version) > 0) best = release
        }
        best
    }.getOrNull()

    private fun parseGitHub(root: JSONObject): Release? = runCatching {
        val tag = root.optString("tag_name")
        val version = tag.removePrefix("v")
        if (version.isBlank()) return null
        var checksums: String? = null
        val assets = buildMap {
            val list = root.optJSONArray("assets") ?: return@buildMap
            for (i in 0 until list.length()) {
                val asset = list.optJSONObject(i) ?: continue
                val url = asset.optString("browser_download_url").takeIf { isHttps(it) } ?: continue
                // "starter" while it is still being uploaded; older answers leave the field out.
                if (asset.optString("state", "uploaded") != "uploaded") continue
                val name = asset.optString("name").ifBlank { url.substringAfterLast('/') }
                if (name.startsWith("SHA256SUMS") && name.endsWith(".txt")) checksums = url
                val key = keyFor(name) ?: continue
                if (containsKey(key)) continue
                put(
                    key,
                    ReleaseAsset(
                        url = url,
                        sha256 = asset.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 },
                        size = asset.optLong("size"),
                    ),
                )
            }
        }
        Release(
            version = version,
            pageUrl = root.optString("html_url").ifBlank { "$RELEASES_PAGE/tag/$tag" },
            notes = "",
            changes = leadingList(root.optString("body")),
            assets = assets,
            checksumsUrl = checksums,
        )
    }.getOrNull()

    /**
     * The "- " list a release page opens with, one item per change. Stops at the first other line
     * after it, so the page's table of files and its links are left out.
     */
    fun leadingList(markdown: String): List<String> {
        val items = mutableListOf<String>()
        for (raw in markdown.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("- ") || line.startsWith("* ") -> line.drop(2).trim().takeIf { it.isNotEmpty() }?.let(items::add)
                line.isEmpty() -> Unit
                items.isNotEmpty() -> break
            }
        }
        return items
    }

    /**
     * Notes written as one paragraph (a feed from before `changes`) cut back into points, a
     * sentence each, without the closing full stop a list item does not carry.
     */
    fun sentences(notes: String): List<String> =
        notes.split(SENTENCE_BREAK).map { it.trim().removeSuffix(".") }.filter { it.isNotEmpty() }

    /** A full stop, question or exclamation mark, then space, then a capital or a digit. */
    private val SENTENCE_BREAK = Regex("""(?<=[.!?])\s+(?=[\p{Lu}\d])""")

    /**
     * The feed key a release file name stands for, by the names CI gives them. The names CI no
     * longer makes are still recognised, so the GitHub fallback reads an older release the same way.
     */
    fun keyFor(fileName: String): String? {
        val name = fileName.lowercase()
        return when {
            name.endsWith(".apk") && "universal" in name -> "android-universal"
            // ".apk" per architecture is what releases up to 1.21.0 carried.
            name.endsWith(".apk") || name.endsWith(ABI_SUFFIX) ->
                ANDROID_ABIS.firstOrNull { name.substringBeforeLast('.').endsWith("-$it") }?.let { "android-$it" }
            name.endsWith("-windows-x64.msi") -> "windows-x64-msi-v2"
            name.endsWith("-windows-x64-portable.zip") -> "windows-x64-portable"
            name.endsWith(".appimage") -> "linux-x64-appimage"
            name.endsWith("_amd64.deb") -> "linux-x64-deb"
            name.endsWith(".x86_64.rpm") -> "linux-x64-rpm"
            name.endsWith(".flatpak") -> "linux-x64-flatpak"
            name.endsWith("-linux-x64.tar.gz") || name.endsWith("-linux-x64.tar.xz") -> "linux-x64-tarball"
            else -> null
        }
    }

    /**
     * How the per-architecture APKs end on a release. Not ".apk", so that Obtainium does not take
     * them for one and its users stay on the universal file; the download is saved as ".apk".
     */
    private const val ABI_SUFFIX = ".apkabi"

    /** x86_64 before x86, so the longer name is matched first. */
    private val ANDROID_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    /**
     * The APK for a device with [abis] (Android's `Build.SUPPORTED_ABIS`, most preferred first):
     * the file for the device's first architecture (about 10 MB less to download), else the
     * one-file APK, else any per-architecture file the device can run.
     */
    fun androidAsset(release: Release, abis: List<String>): ReleaseAsset? =
        abis.firstOrNull()?.let { release.assets["android-$it"] }
            ?: release.assets["android-universal"]
            ?: abis.firstNotNullOfOrNull { release.assets["android-$it"] }

    /**
     * Whether [release] carries something a computer on [os] ("windows", "linux", "macos") can
     * install: a release made for the phone alone is no news on a computer.
     */
    fun hasDesktopPackage(release: Release, os: String): Boolean =
        release.assets.keys.any { it.startsWith("$os-") }

    fun isNewer(candidate: String, installed: String): Boolean = compare(candidate, installed) > 0

    /**
     * Semantic version order with pre-releases: 2.0.0 is newer than 2.0.0-beta.1, which is newer
     * than 2.0.0-alpha.2. A leading "v" (the tag) and build metadata are ignored, and a missing
     * piece counts as zero, so 1.0 and 1.0.0 are the same. Text order would put 2.0.10 before
     * 2.0.9, which is exactly the release where it would start mattering.
     */
    fun compare(a: String, b: String): Int {
        val (coreA, preA) = split(a)
        val (coreB, preB) = split(b)
        for (i in 0 until maxOf(coreA.size, coreB.size)) {
            val c = coreA.getOrElse(i) { 0 }.compareTo(coreB.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        // A release outranks any of its own pre-releases.
        if (preA.isEmpty() || preB.isEmpty()) return preB.size.coerceAtMost(1) - preA.size.coerceAtMost(1)
        for (i in 0 until maxOf(preA.size, preB.size)) {
            val x = preA.getOrNull(i) ?: return -1
            val y = preB.getOrNull(i) ?: return 1
            val nx = x.toIntOrNull()
            val ny = y.toIntOrNull()
            val c = when {
                nx != null && ny != null -> nx.compareTo(ny)
                nx != null -> -1
                ny != null -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return 0
    }

    private fun split(version: String): Pair<List<Int>, List<String>> {
        val clean = version.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = clean.substringBefore('-')
        val pre = clean.substringAfter('-', "")
        return core.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 } to
            (if (pre.isEmpty()) emptyList() else pre.split('.'))
    }

    private fun httpGet(url: String, headers: Map<String, String>): Answer {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            headers.forEach(connection::setRequestProperty)
            // The status before the stream, or a 403 arrives as an empty IOException.
            val code = connection.responseCode
            if (code !in 200..299) {
                connection.errorStream?.close()
                return Answer(code, "")
            }
            return Answer(code, connection.inputStream.bufferedReader().readText())
        } finally {
            connection.disconnect()
        }
    }

    private const val TAG = "UpdateFeed"
    internal const val CONNECT_TIMEOUT_MS = 8_000
    internal const val READ_TIMEOUT_MS = 20_000
}

/** What the update popup lists under What's new: [Release.changes], or the notes cut into sentences. */
val Release.points: List<String> get() = changes.ifEmpty { UpdateFeed.sentences(notes) }
