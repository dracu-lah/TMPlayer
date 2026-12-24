package com.tmplayer.data

import com.tmplayer.i18n.L
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageVideo
import java.text.SimpleDateFormat
import java.io.File
import java.util.Date
import java.util.Locale

/**
 * Turns Telegram messages into playable entries, dropping everything that is not a video.
 *
 * Videos are posted both as videos and, very often because it preserves quality and
 * multi-track audio, as plain documents, so both shapes are accepted and documents are
 * screened by MIME type and file extension.
 */
object MediaMapper {

    /** Container formats Media3 can demux, plus the ones NextLib's decoders cover. See [MediaText]. */
    internal val VIDEO_EXTENSIONS: Set<String> get() = MediaText.VIDEO_EXTENSIONS

    /**
     * The video in [message], or null when there is none or it is self-destructing.
     *
     * [chatProtected] is the chat's "restrict saving content", for a caller that has the chat to
     * hand; the message's own flag usually says the same, see [ContentProtection.verdict].
     *
     * [chatSensitive] is Telegram's 18+ mark on the chat; the message's own mark counts too
     * ([MediaItem.sensitive]). Neither hides the video, the screens blur it.
     */
    fun fromMessage(message: Message, chatProtected: Boolean = false, chatSensitive: Boolean): MediaItem? =
        if (selfDestructs(message)) null else mapped(message, chatProtected, chatSensitive)

    /** A page of search results, with the self-destructing videos left out and counted. */
    fun screen(messages: List<Message>, chatProtected: Boolean, chatSensitive: Boolean): ContentProtection.Screened {
        val screened = ContentProtection.screen(messages, ::selfDestructs) { mapped(it, chatProtected, chatSensitive) }
        // An album's photo, where the page holds it (a history window does, a video search does not),
        // gives its videos a caption and a picture. See [AlbumPosts].
        val photos = AlbumPosts.pick(messages.mapNotNull(::albumPhotoOf))
        return if (photos.isEmpty()) screened else screened.copy(items = AlbumPosts.fold(screened.items, photos))
    }

    /**
     * The photo of an album in [message], or null for anything else: not a photo, not in an album,
     * timed, withheld, or still being sent. A photo with no size Telegram listed keeps its caption
     * with no picture. The photo is shown only: nothing here saves it, so a protected chat's photo
     * is as safe as its videos' covers.
     */
    fun albumPhotoOf(message: Message): AlbumPhoto? {
        val content = message.content as? dev.g000sha256.tdl.dto.MessagePhoto ?: return null
        if (message.mediaAlbumId == 0L || selfDestructs(message)) return null
        if (message.schedulingState != null || message.sendingState != null) return null
        if (!message.restrictionInfo?.restrictionReason.isNullOrEmpty()) return null
        return AlbumPhoto(
            chatId = message.chatId,
            albumId = message.mediaAlbumId,
            messageId = message.id,
            fileId = coverSize(content.photo)?.photo?.id ?: 0,
            key = stableKey(coverSize(content.photo)?.photo),
            mini = content.photo.minithumbnail?.data,
            caption = captionOf(content.caption.text),
        )
    }

    /** Media Telegram means to be seen once, in Telegram: a timer, or "view once". */
    fun selfDestructs(message: Message): Boolean = message.selfDestructType != null

    /**
     * Whether [content] is something [fromMessage] would list: a video, a silent clip, or a file
     * that looks like a video. For an edit, where TDLib sends the new content without its message.
     */
    fun isVideoContent(content: dev.g000sha256.tdl.dto.MessageContent): Boolean = when (content) {
        is MessageVideo, is MessageAnimation -> true
        is dev.g000sha256.tdl.dto.MessagePaidMedia -> content.media.any { it is dev.g000sha256.tdl.dto.PaidMediaVideo }
        is dev.g000sha256.tdl.dto.MessageRichMessage -> firstBlockVideo(content.message.blocks, 0) != null
        is dev.g000sha256.tdl.dto.MessagePoll -> pollVideo(content) != null
        is MessageDocument -> content.document.fileName.orEmpty().let { fileName ->
            looksLikeVideo(fileName, content.document.mimeType.orEmpty(), fileSize(content.document.document.size, content.document.document.expectedSize)) ||
                MediaText.looksLikeVideoArchive(MediaText.archiveName(fileName, content.caption?.text), content.document.document.size)
        }
        else -> false
    }

    private fun fromVideo(
        message: Message,
        video: dev.g000sha256.tdl.dto.Video,
        caption: String?,
        post: MessageVideo? = null,
    ): MediaItem {
        val size = fileSize(video.video.size, video.video.expectedSize)
        // The uploader's own cover, where they chose one, is the card's picture in place of the
        // frame Telegram took (CP80).
        val cover = post?.cover?.let(::coverSize)
        val base = fromVideoFile(message, video, caption, size)
        if (post == null) return base
        return base.copy(
            thumbnailFileId = cover?.photo?.id ?: base.thumbnailFileId,
            pictureKey = if (cover != null) stableKey(cover.photo) else base.pictureKey,
            miniThumbnail = post.cover?.minithumbnail?.data ?: base.miniThumbnail,
            qualities = TelegramQualities.fromTdlib(post.alternativeVideos.orEmpty().toList(), video.height, size),
            startSec = post.startTimestamp.coerceAtLeast(0),
            storyboard = storyboardOf(post.storyboards.orEmpty().toList()),
            hasCover = cover != null,
            largeCoverFileId = post.cover?.let(::largeCoverSize)?.photo?.id ?: 0,
        )
    }

    /** The size of a cover photo to draw on a card: the largest no wider than a television's card. */
    internal fun coverSize(photo: dev.g000sha256.tdl.dto.Photo): dev.g000sha256.tdl.dto.PhotoSize? = sizeUpTo(photo, COVER_MAX_WIDTH)

    /** The size for a page or a carousel: the largest up to 1920 px wide, null when the card's is that already. */
    internal fun largeCoverSize(photo: dev.g000sha256.tdl.dto.Photo): dev.g000sha256.tdl.dto.PhotoSize? {
        val card = coverSize(photo) ?: return null
        return sizeUpTo(photo, LARGE_COVER_MAX_WIDTH)?.takeIf { card.width > 0 && it.width > card.width && it.photo.id != card.photo.id }
    }

    private fun sizeUpTo(photo: dev.g000sha256.tdl.dto.Photo, widest: Int): dev.g000sha256.tdl.dto.PhotoSize? {
        // A size that names no file is no picture; one that reports no width is the last pick,
        // since nothing says how big it is.
        val listed = photo.sizes.orEmpty().filter { it.photo.id != 0 }
        val sizes = listed.filter { it.width > 0 }.ifEmpty { listed }
        return sizes.filter { it.width <= widest }.maxByOrNull { it.width } ?: sizes.minByOrNull { it.width }
    }

    private const val COVER_MAX_WIDTH = 800
    private const val LARGE_COVER_MAX_WIDTH = 1920

    /**
     * Telegram's stable id of a picture's file ([MediaItem.thumbnailKey]), or empty when it has
     * none or one that could not name a file on the disk ([HomeThumbs.validKey]).
     */
    internal fun stableKey(file: dev.g000sha256.tdl.dto.File?): String {
        if (file == null || file.id == 0) return ""
        return file.remote.uniqueId.takeIf(HomeThumbs::validKey).orEmpty()
    }

    /** The storyboard whose tiles come closest to a scrub preview's width without passing it. */
    private fun storyboardOf(boards: List<dev.g000sha256.tdl.dto.VideoStoryboard>): StoryboardFiles? {
        val usable = boards.filter { it.storyboardFile.id != 0 && it.mapFile.id != 0 && it.width > 0 && it.height > 0 }
        val board = usable.filter { it.width <= StoryboardMaps.PREFERRED_TILE_WIDTH }.maxByOrNull { it.width }
            ?: usable.minByOrNull { it.width }
            ?: return null
        return StoryboardFiles(board.storyboardFile.id, board.mapFile.id, board.width, board.height)
    }

    private fun fromVideoFile(message: Message, video: dev.g000sha256.tdl.dto.Video, caption: String?, size: Long) = MediaItem(
        chatId = message.chatId,
        messageId = message.id,
        fileId = video.video.id,
        // A name Telegram cut, whole again from the caption: see MediaText.fullName.
        title = displayTitle(MediaText.fullName(video.fileName, caption), caption, L.mediaUntitledVideo),
        fileName = MediaText.fullName(video.fileName, caption),
        sizeBytes = size,
        durationSec = video.duration,
        mimeType = video.mimeType.orEmpty(),
        thumbnailFileId = video.thumbnail?.file?.id ?: 0,
        pictureKey = stableKey(video.thumbnail?.file),
        miniThumbnail = video.minithumbnail?.data,
        date = message.date,
        onDevice = onDevice(video.video),
        caption = captionOf(caption),
        width = video.width,
        height = video.height,
    )

    /** The video in [message] with its saving rule applied, whatever its timer says. */
    private fun mapped(message: Message, chatProtected: Boolean, chatSensitive: Boolean): MediaItem? {
        // Not a post yet: a scheduled one has a stand-in id until it goes out, and one still
        // sending may yet fail. Either would be a tile pointing at a message that does not exist.
        if (message.schedulingState != null || message.sendingState != null) return null
        // Withheld by Telegram on this platform or in this country. Listed, it opens to an error.
        if (!message.restrictionInfo?.restrictionReason.isNullOrEmpty()) return null
        // 18+ by Telegram's mark on the post or the chat: listed all the same, drawn blurred (LG6).
        val marked = chatSensitive || message.restrictionInfo?.hasSensitiveContent == true
        val topic = (message.topicId as? dev.g000sha256.tdl.dto.MessageTopicForum)?.forumTopicId ?: 0
        val item = video(message)
            ?.let { if (topic != 0) it.copy(topicId = topic) else it }
            ?.let { if (message.mediaAlbumId != 0L) it.copy(albumId = message.mediaAlbumId) else it }
            ?.copy(senderId = senderOf(message.senderId))
            ?.let { if (marked) it.copy(sensitive = true) else it }
            ?: return null
        return when (ContentProtection.verdict(message.canBeSaved, chatProtected, selfDestructs = false)) {
            ContentProtection.Verdict.Full -> item
            else -> {
                // Its picture must not stay on the disk either (an earlier version, or a chat that
                // turned protection on since, may have kept one): MediaItem.thumbnailKey is empty now.
                if (item.pictureKey.isNotEmpty()) HomeThumbs.forget(item.pictureKey)
                item.copy(canBeSaved = false)
            }
        }
    }

    private fun senderOf(sender: dev.g000sha256.tdl.dto.MessageSender): Long = when (sender) {
        is dev.g000sha256.tdl.dto.MessageSenderUser -> sender.userId
        is dev.g000sha256.tdl.dto.MessageSenderChat -> sender.chatId
    }

    private fun video(message: Message): MediaItem? = when (val content = message.content) {
        is MessageVideo -> fromVideo(message, content.video, content.caption?.text, content)
        // A post sold for Stars, or one the viewer has bought: the video is there once unlocked.
        // Still locked it is a preview with no file, and nothing to play. A post of several takes
        // the first: a tile is one message, and the rest are a tap away in Telegram.
        is dev.g000sha256.tdl.dto.MessagePaidMedia -> content.media
            .firstNotNullOfOrNull { it as? dev.g000sha256.tdl.dto.PaidMediaVideo }
            ?.let { fromVideo(message, it.video, content.caption?.text) }

        // A rich message (up to 50 media) and a poll carry videos inside them. A tile is one
        // message, so it takes the first, as a paid post does.
        is dev.g000sha256.tdl.dto.MessageRichMessage -> firstBlockVideo(content.message.blocks, 0)
            ?.let { block -> block.video?.let { fromVideo(message, it, (block.caption?.text as? dev.g000sha256.tdl.dto.RichTextPlain)?.text) } }

        is dev.g000sha256.tdl.dto.MessagePoll -> pollVideo(content)?.let {
            val words = content.description.text.ifBlank { content.poll.question.text }
            fromVideo(
                message, it.video, words,
                MessageVideo(it.video, it.alternativeVideos, it.storyboards, it.cover, it.startTimestamp, dev.g000sha256.tdl.dto.FormattedText(words, emptyArray()), false, false, false),
            )
        }

        is MessageDocument -> {
            val document = content.document
            // A hash or a site tag for a file name, the release name in the caption: see MediaText.archiveName.
            val name = MediaText.archiveName(document.fileName.orEmpty(), content.caption?.text)
            if (!looksLikeVideo(name, document.mimeType.orEmpty(), fileSize(document.document.size, document.document.expectedSize)) &&
                !MediaText.looksLikeVideoArchive(name, fileSize(document.document.size, document.document.expectedSize))
            ) null
            else MediaItem(
                chatId = message.chatId,
                messageId = message.id,
                fileId = document.document.id,
                title = displayTitle(name, content.caption?.text, L.mediaUntitledFile),
                fileName = name,
                sizeBytes = fileSize(document.document.size, document.document.expectedSize),
                durationSec = 0,
                mimeType = document.mimeType.orEmpty(),
                thumbnailFileId = document.thumbnail?.file?.id ?: 0,
                pictureKey = stableKey(document.thumbnail?.file),
                miniThumbnail = document.minithumbnail?.data,
                date = message.date,
                onDevice = onDevice(document.document),
                caption = captionOf(content.caption?.text),
            )
        }

        // Silent MP4s, the way most short clips and trailers arrive.
        is MessageAnimation -> {
            val animation = content.animation
            MediaItem(
                chatId = message.chatId,
                messageId = message.id,
                fileId = animation.animation.id,
                title = displayTitle(animation.fileName, content.caption?.text, L.mediaUntitledClip),
                fileName = animation.fileName,
                sizeBytes = fileSize(animation.animation.size, animation.animation.expectedSize),
                durationSec = animation.duration,
                mimeType = animation.mimeType.orEmpty(),
                thumbnailFileId = animation.thumbnail?.file?.id ?: 0,
                pictureKey = stableKey(animation.thumbnail?.file),
                miniThumbnail = animation.minithumbnail?.data,
                date = message.date,
                onDevice = onDevice(animation.animation),
                caption = captionOf(content.caption?.text),
                width = animation.width,
                height = animation.height,
            )
        }

        // A round video message (CP81): square, named for what it is.
        is dev.g000sha256.tdl.dto.MessageVideoNote -> roundVideo(message, content.videoNote, null)

        // A link whose preview Telegram filled with a video file of its own (CP81). A preview of
        // somebody else's site (an embedded player) has no file here, and stays a link.
        is dev.g000sha256.tdl.dto.MessageText -> linkPreviewVideo(message, content)

        else -> null
    }

    /** The first block holding a video, in reading order, through the blocks that hold other blocks. Anyone writes these, so the depth is capped. */
    private fun firstBlockVideo(blocks: Array<dev.g000sha256.tdl.dto.PageBlock>, depth: Int): dev.g000sha256.tdl.dto.PageBlockVideo? {
        if (depth > MAX_BLOCK_DEPTH) return null
        return blocks.firstNotNullOfOrNull { block ->
            when (block) {
                is dev.g000sha256.tdl.dto.PageBlockVideo -> block.takeIf { it.video != null }
                is dev.g000sha256.tdl.dto.PageBlockCover -> firstBlockVideo(arrayOf(block.cover), depth + 1)
                is dev.g000sha256.tdl.dto.PageBlockCollage -> firstBlockVideo(block.blocks, depth + 1)
                is dev.g000sha256.tdl.dto.PageBlockSlideshow -> firstBlockVideo(block.blocks, depth + 1)
                is dev.g000sha256.tdl.dto.PageBlockDetails -> firstBlockVideo(block.blocks, depth + 1)
                is dev.g000sha256.tdl.dto.PageBlockBlockQuote -> firstBlockVideo(block.blocks, depth + 1)
                is dev.g000sha256.tdl.dto.PageBlockEmbeddedPost -> firstBlockVideo(block.blocks, depth + 1)
                is dev.g000sha256.tdl.dto.PageBlockList -> block.items.firstNotNullOfOrNull { firstBlockVideo(it.blocks, depth + 1) }
                else -> null
            }
        }
    }

    private const val MAX_BLOCK_DEPTH = 16

    /** A poll's first video: the question's own, else an answer's. A quiz explanation's is left out, as it gives the answer away. */
    private fun pollVideo(content: dev.g000sha256.tdl.dto.MessagePoll): dev.g000sha256.tdl.dto.PollMediaVideo? =
        (listOf(content.media) + content.poll.options.map { it.media })
            .firstNotNullOfOrNull { it as? dev.g000sha256.tdl.dto.PollMediaVideo }

    private fun roundVideo(message: Message, note: dev.g000sha256.tdl.dto.VideoNote, title: String?): MediaItem? {
        if (note.video.id == 0) return null
        return MediaItem(
            chatId = message.chatId,
            messageId = message.id,
            fileId = note.video.id,
            title = title?.takeIf { it.isNotBlank() } ?: L.mediaRoundVideo,
            sizeBytes = fileSize(note.video.size, note.video.expectedSize),
            durationSec = note.duration,
            mimeType = "video/mp4",
            thumbnailFileId = note.thumbnail?.file?.id ?: 0,
            pictureKey = stableKey(note.thumbnail?.file),
            miniThumbnail = note.minithumbnail?.data,
            date = message.date,
            onDevice = onDevice(note.video),
            width = note.length,
            height = note.length,
        )
    }

    /** The video inside [content]'s link preview, where Telegram carries the file. */
    private fun linkPreviewVideo(message: Message, content: dev.g000sha256.tdl.dto.MessageText): MediaItem? {
        val preview = content.linkPreview ?: return null
        return when (val type = preview.type) {
            is dev.g000sha256.tdl.dto.LinkPreviewTypeVideo -> {
                val video = type.video
                if (video.video.id == 0 || fileSize(video.video.size, video.video.expectedSize) <= 0L) return null
                val named = preview.title.ifBlank { content.text.text }
                fromVideo(message, video, named)
            }
            is dev.g000sha256.tdl.dto.LinkPreviewTypeVideoNote -> roundVideo(message, type.videoNote, preview.title)
            else -> null
        }
    }

    /** Whether [item] is a round video message, which lists draw in a circle. */
    fun isRound(item: MediaItem): Boolean = MediaText.isRound(item)

    /** See [MediaText.shareAlbumCaptions]. */
    fun shareAlbumCaptions(items: List<MediaItem>): List<MediaItem> = MediaText.shareAlbumCaptions(items)

    fun looksLikeVideo(fileName: String, mimeType: String, sizeBytes: Long = 0): Boolean = MediaText.looksLikeVideo(fileName, mimeType, sizeBytes)

    /** See [MediaText.qualityTags]. */
    fun qualityTags(fileName: String?): List<String> = MediaText.qualityTags(fileName)

    /** See [MediaText.displayTitle]. */
    fun displayTitle(fileName: String?, caption: String?, fallback: String): String =
        MediaText.displayTitle(fileName, caption, fallback)

    /** See [MediaText.isGenericName]. */
    fun isGenericName(fileName: String): Boolean = MediaText.isGenericName(fileName)

    /** See [MediaText.captionLine]. */
    fun captionLine(item: MediaItem, repeated: Set<String> = emptySet()): String? = MediaText.captionLine(item, repeated)

    /** See [MediaText.repeatedCaptionLines]. */
    fun repeatedCaptionLines(items: List<MediaItem>): Set<String> = MediaText.repeatedCaptionLines(items)

    internal fun captionOf(text: String?): String = MediaText.captionOf(text)

    /** TDLib reports 0 for a file it has never touched, but usually knows the expected size. */
    internal fun fileSize(size: Long, expectedSize: Long) = MediaText.fileSize(size, expectedSize)

    internal fun onDevice(file: dev.g000sha256.tdl.dto.File, open: (String) -> File = ::File): Boolean {
        if (!file.local.isDownloadingCompleted || file.local.path.isBlank()) return false
        val diskFile = open(file.local.path)
        return LocalFilePolicy.evaluate(
            downloadCompleted = true,
            pathPresent = true,
            regularFile = diskFile.isFile,
            length = diskFile.length(),
            size = file.size,
            expectedSize = file.expectedSize,
        ) == LocalFileAvailability.Complete
    }

    fun formatSize(bytes: Long): String = MediaText.formatSize(bytes)

    fun formatDuration(seconds: Int): String = MediaText.formatDuration(seconds)
}
