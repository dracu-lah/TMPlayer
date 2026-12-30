package com.tmplayer.online

import com.tmplayer.data.ChatKind
import com.tmplayer.data.MediaName
import com.tmplayer.data.MediaText
import com.tmplayer.data.NameDiagnosis
import com.tmplayer.data.TitleReport
import com.tmplayer.json.JSONArray
import com.tmplayer.json.JSONObject
import com.tmplayer.platform.sha256

/**
 * Classifies how trustworthy a deterministic filename/caption parse is before falling back to
 * `POST /tmdb/resolve`, scrubs personal data ([TitleReport.scrub] plus web URLs, `@handles`, hex
 * hashes and embedded random IDs), filters out camera and personal clips (`VID_`, `IMG_`, `PXL_`,
 * `DSC_`, `WhatsApp Video`, `Screen Recording`, etc.), and enforces the rule that a chat's title
 * may accompany a lookup only for channels, supergroups and forum topics, never 1:1 private chats.
 */
object ParseConfidence {

    enum class Level {
        /** Camera roll, screen recording, messenger auto-name or random hash/ID with no title caption: never sent. */
        Personal,

        /** Clean deterministic title parse. Eligible for `/tmdb/resolve` only if Stage 1+2 ends in `NoMatch`. */
        High,

        /** Bare episode (`S01E01`), 60-64 char truncation, embedded random ID, or >5-word yearless noisy title. */
        Low,
    }

    /** One PII-scrubbed item in a `POST /tmdb/resolve` batch (up to [MAX_BATCH] items). */
    data class ResolveAskItem(
        val name: String,
        val caption: String? = null,
        val chat: String? = null,
        val year: Int? = null,
        val season: Int? = null,
        val episode: Int? = null,
        val durationSec: Int = 0,
        val languages: List<String> = emptyList(),
        val hints: List<String> = emptyList(),
        val anime: Boolean = false,
    ) {
        /** Normalized SHA-256 signature matching `computeResolveSig` in `webapp/tmdb/resolve.ts`. */
        val sig: String by lazy(LazyThreadSafetyMode.NONE) {
            val cleanName = if (isPersonalClip(name)) "" else MetaMatch.normalise(scrub(name, MAX_NAME))
            val cleanCaption = caption?.takeUnless(::isPersonalClip)?.let { MetaMatch.normalise(scrub(it, MAX_CAPTION)) }.orEmpty()
            val cleanChat = chat?.let { MetaMatch.normalise(scrub(it, MAX_CHAT)) }.orEmpty()
            val series = season != null || episode != null
            val durationBucket = if (year == null && !series && durationSec >= 60) ((durationSec + 30) / 60).toString() else ""
            val langs = languages.distinct().sorted().joinToString(",")
            val sortedHints = hints.distinct().sorted().joinToString(",")
            val canonical = listOf(
                "v1",
                "n:$cleanName",
                "c:$cleanCaption",
                "ch:$cleanChat",
                "y:${year?.toString().orEmpty()}",
                "s:${season?.toString().orEmpty()}",
                "e:${episode?.toString().orEmpty()}",
                "d:$durationBucket",
                "l:$langs",
                "h:$sortedHints",
                "a:${if (anime) "1" else "0"}",
            ).joinToString("|")
            sha256Hex(canonical)
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put("name", name)
            if (!caption.isNullOrBlank()) put("caption", caption)
            if (!chat.isNullOrBlank()) put("chat", chat)
            if (year != null) put("year", year)
            if (season != null) put("season", season)
            if (episode != null) put("episode", episode)
            if (durationSec >= 60) put("durationSec", durationSec.coerceAtMost(MAX_DURATION_SEC))
            if (languages.isNotEmpty()) put("languages", JSONArray(languages.take(MAX_LANGS)))
            if (hints.isNotEmpty()) put("hints", JSONArray(hints.take(MAX_HINTS)))
            if (anime) put("anime", true)
        }
    }

    const val MAX_BATCH = 8
    const val MAX_NAME = TitleReport.MAX_NAME
    const val MAX_CAPTION = 400
    const val MAX_CHAT = TitleReport.MAX_CHAT

    /** Telegram Bot API / TDLib channel and supergroup ID ceiling (`-100...`). Positive IDs are 1:1 user/bot/self chats. */
    const val CHANNEL_ID_BASE = -1_000_000_000_000L

    /** TDLib `ChatTypeSecret` IDs sit at `-2_000_000_000_000L + secretChatId` and are 1:1 private user chats. */
    const val SECRET_CHAT_CEILING = -1_990_000_000_000L

    private const val MAX_DURATION_SEC = 86_400
    private const val MAX_LANGS = 8
    private const val MAX_HINTS = 4
    private const val NOISY_WORD_THRESHOLD = 5
    private const val TRUNCATED_STEM_MIN = 58
    private const val TRUNCATED_STEM_MAX = 66

    private val VIDEO_EXT = Regex("""\.(?:mkv|mp4|m4v|mov|webm|avi|ts|m2ts|wmv|flv|3gp|mpg|mpeg|ogv)(?:\.(?:part\d+|\d{3}|zip|rar))?$""", RegexOption.IGNORE_CASE)
    private val WEB_URL = Regex("""\b(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)
    private val USER_PLACEHOLDER = Regex("""(?:^|\s)@[\p{L}\p{N}_]+""", RegexOption.IGNORE_CASE)
    private val HEX_OR_UUID = Regex("""\b[0-9a-f]{16,}\b|\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b""", RegexOption.IGNORE_CASE)
    private val CRC_BRACKET = Regex("""\[[0-9a-f]{8}\]""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""\s+""")
    private val TWO_LETTERS = Regex("""\p{L}{2,}""")
    private val YEAR_FOUR = Regex("""\b(?:19|20)\d{2}\b""")
    private val FANSUB_GROUP = Regex("""^\s*\[[^\]]{2,40}\]""")
    private val DASH_EPISODE = Regex("""\s-\s\d{1,4}(?:v\d)?(?:\s|\(|\[|$)""")
    private val SXXEXX = Regex("""\bS\d{1,2}\s?E\d{1,4}\b|\b\d{1,2}x\d{2,3}\b""", RegexOption.IGNORE_CASE)
    private val SERIES_MARKER = Regex(
        """\bS\d{1,2}\s?E\d{1,4}\b|\b\d{1,2}x\d{2,3}\b|\b(?:ep|episode|e)\.?\s?\d{1,4}\b|\b(?:season|s)\s?\d{1,2}\b|\b(?:19|20)\d{2}[ .-]\d{2}[ .-]\d{2}\b|\s-\s\d{1,4}(?:v\d)?(?:\s|\(|\[|$)""",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_SERIES_WORDS = Regex(
        """^(?:s\d{1,2}\s*e\d{1,4}(?:\s*e?\d{1,4})?|\d{1,2}x\d{2,3}|(?:ep|episode|e|part|pt)\.?\s*\d{1,4}|(?:season|s)\.?\s*\d{1,2}(?:\s*complete)?)(?:\s+(?:480p|540p|720p|1080p|1440p|2160p|4k|hd|fhd|uhd|web|webrip|webdl|bluray|hdrip|x264|x265|hevc|avc|aac|esub|esubs|sub|dub|dual|multi))*$""",
        RegexOption.IGNORE_CASE,
    )

    private val PERSONAL_STEM_PATTERNS = listOf(
        Regex(
            """^(?:vid|img|mov|pxl|mvimg|dsc|dscn|dscf|mvi|dji|gopr|gx\d{2}|gh\d{2}|sam|c\d{3,4}|svid|video|movie|clip|file|document|telegram|tg|record|recording|screen[ _-]?record(?:ing)?|screenrecorder|rpreplay(?:[ _-]?final)?|whatsapp[ _-]?video|wa|snapchat|inshot|capcut|trimmed|vn\d{2,4}|aud|voice)[ _.-]*(?:\d[\d _.:-]*|(?:at[ _]\d[\d _.:-]*(?: ?[ap]m)?)|wa\d+|\(\d+\)|[0-9a-f]{6,})+$""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """^(?:whatsapp[ _-]?video|screen[ _-]?record(?:ing)?|screenrecorder|rpreplay(?:[ _-]?final)?|camera|my[ _-]?video|new[ _-]?video|untitled|video|vid|movie|clip|file|recording|download)(?:[ _.-]*\(?\d+\)?)?$""",
            RegexOption.IGNORE_CASE,
        ),
    )

    /** True when [fileName] alone is a camera, screen-recorder, messenger or random-ID clip name. */
    fun isPersonalClip(fileName: String): Boolean {
        val bounded = safeHead(fileName.trim(), TitleReport.MAX_SCRUB)
        if (bounded.isEmpty()) return true
        if (MediaText.isGenericName(bounded)) return true
        val withoutExt = VIDEO_EXT.replace(bounded, "").trim()
        val stem = withoutExt.let { s ->
            val dot = s.lastIndexOf('.')
            if (dot > 0 && s.length - dot <= 5) s.substring(0, dot) else s
        }.trim()
        if (stem.isEmpty()) return true
        if (!stem.any(Char::isWhitespace) && stem.length >= 16 && MediaText.looksLikeAnId(stem)) return true
        val words = stem.replace(Regex("""[._-]+"""), " ").replace(SPACES, " ").trim()
        if (MediaText.isGenericTitleWord(words, null)) return true
        return PERSONAL_STEM_PATTERNS.any { it.matches(stem) || it.matches(words) }
    }

    /** True when neither [fileName] nor [caption] holds anything beyond a personal/camera/generic clip name. */
    fun isPersonalOrGeneric(fileName: String, caption: String? = null): Boolean {
        val filePersonal = fileName.isBlank() || isPersonalClip(fileName)
        if (!filePersonal) return false
        val firstCaption = MediaText.captionOf(caption).lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (firstCaption.isEmpty() || isPersonalClip(firstCaption)) return true
        return scrub(firstCaption, MAX_CAPTION).isEmpty()
    }

    private val DATE_TOKEN = Regex("""(?:19|20)\d{2}[ .\-]\d{2}[ .\-]\d{2}|\d{2}[ .\-]\d{2}[ .\-](?:19|20)\d{2}""")

    /**
     * Scrubs [text] through [TitleReport.scrub] (preserving dates adjacent to phone numbers) and
     * additionally removes `@user` placeholders, web URLs, hex hashes, CRC tags, file extensions
     * and embedded random ID tokens.
     */
    fun scrub(text: String, maxChars: Int = MAX_NAME): String {
        if (text.isBlank()) return ""
        val withoutExt = VIDEO_EXT.replace(safeHead(text, TitleReport.MAX_SCRUB), " ")
        val dates = ArrayList<String>()
        val shielded = DATE_TOKEN.replace(withoutExt) { m ->
            val idx = dates.size
            dates += m.value
            " __TMDATE${idx}__ "
        }
        var out = TitleReport.scrub(shielded)
        for (i in dates.indices) {
            out = out.replace("__TMDATE${i}__", dates[i])
        }
        out = WEB_URL.replace(out, " ")
        out = USER_PLACEHOLDER.replace(out, " ")
        out = HEX_OR_UUID.replace(out, " ")
        out = CRC_BRACKET.replace(out, " ")
        val tokens = out.split(SPACES).filter { it.isNotEmpty() }
        val filtered = if (tokens.size > 1) {
            tokens.filterNot { tok -> MediaText.looksLikeAnId(tok.trim('[', ']', '(', ')')) }
        } else {
            tokens
        }
        val joined = (filtered.ifEmpty { tokens }).joinToString(" ").replace(SPACES, " ").trim()
        return safeHead(joined, maxChars).trim()
    }

    /**
     * Returns the PII-scrubbed channel/group/topic title ONLY for broadcast channels, supergroups
     * (`-100...`) or forum topics; returns `null` for 1:1 private user/people chats, bots,
     * Saved Messages, TDLib secret chats and small basic groups.
     */
    fun scrubChatTitle(
        chatId: Long,
        chatTitle: String?,
        chatKind: ChatKind? = null,
        topicTitle: String? = null,
    ): String? {
        if (chatKind == ChatKind.Direct || chatKind == ChatKind.Saved) return null
        if (chatId >= 0L || chatId <= SECRET_CHAT_CEILING) return null
        val allowedGroupOrChannel = chatKind == ChatKind.Channel || chatId < CHANNEL_ID_BASE || !topicTitle.isNullOrBlank()
        if (!allowedGroupOrChannel) return null

        val cleanChat = chatTitle?.let { scrub(it, MAX_CHAT) }.orEmpty()
        val cleanTopic = topicTitle?.let { scrub(it, MAX_CHAT) }.orEmpty()
        val combined = when {
            cleanChat.isEmpty() -> cleanTopic
            cleanTopic.isEmpty() || cleanChat.contains(cleanTopic, ignoreCase = true) -> cleanChat
            else -> safeHead("$cleanChat $cleanTopic", MAX_CHAT).trim()
        }
        return combined.takeIf { TWO_LETTERS.containsMatchIn(it) }
    }

    private val PROMO_OR_NOISE_WORD = setOf(
        "superhit", "blockbuster", "exclusive", "official", "full", "watch", "online", "presents",
        "present", "uncut", "unrated", "dubbed", "subbed", "noisy", "release", "promo", "special",
        "collection", "complete", "latest", "hd", "hq", "camrip", "pre", "clean", "print",
    )
    private val RAW_CLUTTER = Regex("""@[\p{L}\p{N}_]{2,}|(?:https?://|www\.|t\.me/|telegram\.me/)\S+|\[[^\]]+\]|\{[^}]+\}|\|""", RegexOption.IGNORE_CASE)
    private val GLUED_WORD_DIGIT = Regex("""\p{L}+\d+|\d+\p{L}+""")

    /** Classifies the deterministic parse confidence of [fileName] and [caption]. */
    fun levelOf(fileName: String, caption: String? = null): Level {
        if (isPersonalOrGeneric(fileName, caption)) return Level.Personal
        val parsed = MediaName.parse(fileName, caption)
        if (NameDiagnosis.of(parsed) != null) return Level.Low
        val stem = VIDEO_EXT.replace(fileName.trim(), "").trim()
        if (stem.length in TRUNCATED_STEM_MIN..TRUNCATED_STEM_MAX || stem.endsWith("...") || stem.endsWith("\u2026")) {
            return Level.Low
        }
        if (RAW_CLUTTER.containsMatchIn(fileName) || (!caption.isNullOrBlank() && RAW_CLUTTER.containsMatchIn(caption))) {
            return Level.Low
        }
        if (fileName.split(Regex("""[\s._-]+""")).any { MediaText.looksLikeAnId(it) }) return Level.Low
        if (parsed.title.split(' ').any { MediaText.looksLikeAnId(it) || GLUED_WORD_DIGIT.matches(it) }) return Level.Low
        val words = MetaMatch.normalise(parsed.title).split(' ').filter { it.isNotEmpty() }
        if (words.any { it in PROMO_OR_NOISE_WORD }) return Level.Low
        if ((parsed.year == null && words.size > NOISY_WORD_THRESHOLD) || words.size >= 5) return Level.Low
        if (!caption.isNullOrBlank() && MediaText.captionOf(caption).lineSequence().count { it.isNotBlank() } > 1) {
            return Level.Low
        }
        if (MetaQuery.of(fileName, caption) == null) return Level.Low
        return Level.High
    }

    /**
     * Builds a scrubbed [ResolveAskItem] ready for `POST /tmdb/resolve`, or `null` when the file is
     * a personal/camera clip, empty after scrubbing, a bare `S01E01` without an eligible channel/topic
     * title, or carries no year, episode marker or container runtime that could ever pass [MetaConfidence].
     */
    fun buildResolveItem(
        fileName: String,
        caption: String? = null,
        chatId: Long = 0L,
        chatTitle: String? = null,
        chatKind: ChatKind? = null,
        topicTitle: String? = null,
        durationSec: Int = 0,
        hints: List<String> = emptyList(),
        fallbackYear: Int? = null,
        fallbackSeason: Int? = null,
        fallbackEpisode: Int? = null,
        fallbackLanguages: List<String> = emptyList(),
        fallbackAnime: Boolean = false,
    ): ResolveAskItem? {
        if (isPersonalOrGeneric(fileName, caption)) return null
        val filePersonal = fileName.isBlank() || isPersonalClip(fileName)
        val firstCaption = MediaText.captionOf(caption).lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val captionPersonal = firstCaption.isEmpty() || isPersonalClip(firstCaption)

        val cleanFile = if (filePersonal) "" else scrub(fileName, MAX_NAME)
        val cleanCap = if (captionPersonal) "" else scrub(firstCaption, MAX_CAPTION)
        val primaryName = cleanFile.ifEmpty { cleanCap }
        if (primaryName.isEmpty()) return null
        val secondaryCaption = if (cleanFile.isNotEmpty() && cleanCap.isNotEmpty() && !cleanCap.equals(cleanFile, ignoreCase = true)) cleanCap else null

        val cleanChat = scrubChatTitle(chatId, chatTitle, chatKind, topicTitle)
        val normPrimary = MetaMatch.normalise(primaryName)
        val bareSeries = BARE_SERIES_WORDS.matches(normPrimary)
        if (bareSeries && cleanChat == null) return null

        val hasTitleClue = hasTitleWords(primaryName) || (secondaryCaption != null && hasTitleWords(secondaryCaption)) || (cleanChat != null && hasTitleWords(cleanChat))
        if (!hasTitleClue) return null

        val parsed = MediaName.parse(if (filePersonal) firstCaption else fileName, caption)
        val year = parsed.year ?: fallbackYear
        val episode = parsed.episode ?: fallbackEpisode
        val season = parsed.season ?: fallbackSeason ?: if (episode != null) 1 else null
        val isSeries = parsed.isSeries || bareSeries || season != null || episode != null ||
            SERIES_MARKER.containsMatchIn(MediaText.separated(fileName)) || SERIES_MARKER.containsMatchIn(MediaText.separated(firstCaption))
        val safeDur = durationSec.coerceIn(0, MAX_DURATION_SEC)
        if (year == null && !isSeries && safeDur < 60) return null

        val langs = (MediaName.languages(fileName) + (if (firstCaption.isNotEmpty()) MediaName.languages(firstCaption) else emptyList()) + fallbackLanguages)
            .map { it.lowercase() }
            .filter { it.length in 2..3 && it.all { c -> c in 'a'..'z' } }
            .distinct()
            .take(MAX_LANGS)
        val cleanHints = hints
            .map { it.lowercase() }
            .filter { it.length == 2 && it.all { c -> c in 'a'..'z' } }
            .distinct()
            .take(MAX_HINTS)
        val anime = fallbackAnime || (parsed.season == null && episode != null &&
            (FANSUB_GROUP.containsMatchIn(fileName) || DASH_EPISODE.containsMatchIn(fileName)) && !SXXEXX.containsMatchIn(MediaText.separated(fileName)))

        return ResolveAskItem(
            name = primaryName,
            caption = secondaryCaption,
            chat = cleanChat,
            year = year,
            season = season,
            episode = episode,
            durationSec = if (safeDur >= 60) safeDur else 0,
            languages = langs,
            hints = cleanHints,
            anime = anime,
        )
    }

    private fun hasTitleWords(text: String): Boolean {
        val norm = MetaMatch.normalise(text)
        if (norm.isEmpty() || MediaText.isGenericTitleWord(norm, null)) return false
        return TWO_LETTERS.containsMatchIn(norm) || YEAR_FOUR.containsMatchIn(norm)
    }

    private fun safeHead(text: String, max: Int): String {
        if (text.length <= max) return text
        val end = if (text[max - 1].isHighSurrogate()) max - 1 else max
        return text.substring(0, end)
    }

    private fun sha256Hex(text: String): String =
        sha256(text.encodeToByteArray()).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
