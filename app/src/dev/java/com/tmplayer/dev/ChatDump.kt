package com.tmplayer.dev

import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessageAudio
import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageSticker
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.MessageVideoNote
import dev.g000sha256.tdl.dto.MessageVoiceNote
import dev.g000sha256.tdl.dto.TextEntityTypeTextUrl
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The pure half of the chat dump (debug and preview builds only, see [ChatDumpReceiver]): what a
 * message holds, as one JSON object, and the names of the files saved beside it. Nothing here
 * touches TDLib or the disk, and everything read from a message is treated as untrusted.
 */
object ChatDump {

    /**
     * A file of a message worth saving: a photo, an image or text document (a screenshot, a log)
     * or, when asked ([video]: held to the dump's video size), a video or video document.
     */
    data class Download(val fileId: Int, val sizeBytes: Long, val extension: String, val video: Boolean)

    data class Content(
        /** "text", "photo", "document", "video", ... or the TDLib type for the rest ("poll", "contact"). */
        val kind: String,
        /** The text or caption, cut at [MAX_TEXT]. */
        val text: String,
        val fileName: String? = null,
        val mimeType: String? = null,
        val sizeBytes: Long = 0,
        val durationSec: Int = 0,
        /** Addresses hidden behind link text, which the text alone does not show. */
        val links: List<String> = emptyList(),
        val download: Download? = null,
    )

    data class Row(
        val id: Long,
        val date: Int,
        val editDate: Int,
        val outgoing: Boolean,
        val sender: String,
        val senderId: Long,
        /** The message this one answers, 0 for none. */
        val replyTo: Long,
        /** The chat of [replyTo] when it is another chat, else 0. */
        val replyChat: Long,
        val replyQuote: String,
        val forwarded: Boolean,
        /** The album (a poster and its video sent together) the message belongs to, 0 for none. */
        val albumId: Long = 0,
        val content: Content,
        /** The file saved beside the dump for this message, or null. */
        val saved: String? = null,
        /** Why a file was not saved, or null. */
        val note: String? = null,
    )

    const val MAX_TEXT = 20_000
    private const val MAX_NAME = 200
    private const val MAX_LINKS = 20
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp")
    private val TEXT_EXTENSIONS = setOf("txt", "log", "json", "srt", "vtt", "ass", "ssa", "sub", "xml")
    private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "avi", "mov", "webm", "ts", "m4v")
    private val SAFE_EXTENSION = Regex("[a-z0-9]{1,5}")

    fun content(content: MessageContent?): Content = when (content) {
        null -> Content("none", "")
        is MessageText -> Content("text", text(content.text), links = links(content.text))
        is MessagePhoto -> {
            val best = content.photo.sizes.filter { it.photo.id > 0 }.maxByOrNull { it.width.toLong() * it.height.toLong() }
            val size = best?.photo?.let(::size) ?: 0L
            Content(
                "photo", text(content.caption), sizeBytes = size, links = links(content.caption),
                download = best?.let { Download(it.photo.id, size, "jpg", video = false) },
            )
        }
        is MessageDocument -> {
            val doc = content.document
            val extension = extension(doc.fileName, doc.mimeType)
            val mime = doc.mimeType.lowercase(Locale.ROOT)
            val video = mime.startsWith("video/") || extension in VIDEO_EXTENSIONS
            val saved = video || mime.startsWith("image/") || mime.startsWith("text/") || extension in IMAGE_EXTENSIONS || extension in TEXT_EXTENSIONS
            Content(
                "document", text(content.caption), name(doc.fileName), name(doc.mimeType), size(doc.document),
                links = links(content.caption),
                download = if (saved && doc.document.id > 0) Download(doc.document.id, size(doc.document), extension, video) else null,
            )
        }
        is MessageVideo -> {
            val video = content.video
            Content(
                "video", text(content.caption), name(video.fileName), name(video.mimeType), size(video.video), video.duration.coerceAtLeast(0),
                links = links(content.caption),
                download = videoDownload(video.video, extension(video.fileName, video.mimeType)),
            )
        }
        is MessageAnimation -> {
            val animation = content.animation
            Content(
                "animation", text(content.caption), name(animation.fileName), name(animation.mimeType), size(animation.animation),
                animation.duration.coerceAtLeast(0), download = videoDownload(animation.animation, extension(animation.fileName, animation.mimeType)),
            )
        }
        is MessageVideoNote -> Content(
            "videoNote", "", sizeBytes = size(content.videoNote.video), durationSec = content.videoNote.duration.coerceAtLeast(0),
            download = videoDownload(content.videoNote.video, "mp4"),
        )
        is MessageVoiceNote -> Content("voice", text(content.caption), sizeBytes = size(content.voiceNote.voice), durationSec = content.voiceNote.duration.coerceAtLeast(0))
        is MessageAudio -> Content("audio", text(content.caption), name(content.audio.fileName), name(content.audio.mimeType), size(content.audio.audio), content.audio.duration.coerceAtLeast(0))
        is MessageSticker -> Content("sticker", content.sticker.emoji.take(MAX_NAME))
        else -> Content(content.javaClass.simpleName.removePrefix("Message").replaceFirstChar { it.lowercaseChar() }.ifEmpty { "unknown" }, "")
    }

    fun json(row: Row): JSONObject = JSONObject().apply {
        put("id", row.id)
        put("date", row.date)
        put("time", time(row.date))
        if (row.editDate > 0) put("edited", time(row.editDate))
        put("out", row.outgoing)
        put("sender", row.sender.take(MAX_NAME))
        put("senderId", row.senderId)
        if (row.replyTo != 0L) put("replyTo", row.replyTo)
        if (row.replyChat != 0L) put("replyChat", row.replyChat)
        if (row.replyQuote.isNotEmpty()) put("replyQuote", row.replyQuote.take(MAX_TEXT))
        if (row.forwarded) put("forwarded", true)
        if (row.albumId != 0L) put("album", row.albumId)
        val content = row.content
        put("kind", content.kind)
        if (content.text.isNotEmpty()) put("text", content.text.take(MAX_TEXT))
        content.fileName?.let { put("fileName", it) }
        content.mimeType?.let { put("mime", it) }
        if (content.sizeBytes > 0) put("sizeBytes", content.sizeBytes)
        if (content.durationSec > 0) put("durationSec", content.durationSec)
        if (content.links.isNotEmpty()) put("links", JSONArray(content.links.take(MAX_LINKS)))
        row.saved?.let { put("saved", it) }
        row.note?.let { put("note", it) }
    }

    /** `yyyy-MM-dd HH:mm` in UTC, or "" for a date before 1970 or past 2100. */
    fun time(unix: Int): String {
        if (unix <= 0 || unix > 4_102_444_800L) return ""
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return format.format(Date(unix * 1000L)) + " UTC"
    }

    /** [title] compared whole: styled letters folded (NFKC), spaces collapsed, any case. */
    fun title(title: String): String = Normalizer.normalize(title, Normalizer.Form.NFKC).trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    /** Only the letters and digits of [title], folded as in [title]: for a loose `~` match. */
    fun letters(title: String): String = title(title).filter { it.isLetterOrDigit() }

    /** A file name safe in one folder: lower case ASCII letters, digits and dashes, never empty, at most 40. */
    fun slug(title: String, chatId: Long): String =
        title.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trimEnd('-')
            .ifEmpty { "chat" + chatId.toString().trimStart('-') }

    /** The saved file of message [messageId]: `<slug>-<id>.<extension>`, the extension checked again. */
    fun savedName(slug: String, messageId: Long, extension: String): String =
        "$slug-$messageId.${extension.lowercase(Locale.US).takeIf { SAFE_EXTENSION.matches(it) } ?: "bin"}"

    /** From [fileName] when it ends in a short plain extension, else from [mimeType], else "bin". */
    fun extension(fileName: String?, mimeType: String?): String {
        val fromName = fileName.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.US)
        if (SAFE_EXTENSION.matches(fromName)) return fromName
        return when (mimeType.orEmpty().lowercase(Locale.US).substringBefore(';').trim()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/heic" -> "heic"
            "video/mp4" -> "mp4"
            "video/quicktime" -> "mov"
            "video/x-matroska" -> "mkv"
            "video/webm" -> "webm"
            else -> "bin"
        }
    }

    private fun videoDownload(file: TdFile, extension: String): Download? =
        if (file.id > 0) Download(file.id, size(file), extension, video = true) else null

    private fun text(text: FormattedText?): String = text?.text.orEmpty().take(MAX_TEXT)

    private fun name(value: String?): String? = value?.take(MAX_NAME)?.takeIf { it.isNotBlank() }

    private fun links(text: FormattedText?): List<String> =
        text?.entities.orEmpty().mapNotNull { (it.type as? TextEntityTypeTextUrl)?.url?.take(MAX_NAME) }.distinct().take(MAX_LINKS)

    private fun size(file: TdFile): Long = maxOf(file.size, file.expectedSize).coerceAtLeast(0)
}
