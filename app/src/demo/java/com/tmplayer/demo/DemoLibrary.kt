package com.tmplayer.demo

import com.tmplayer.data.ChatKind
import com.tmplayer.data.MediaItem
import com.tmplayer.data.NewEpisode
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.WatchLaterRecord
import com.tmplayer.data.WatchPoint
import com.tmplayer.promo.PromoCatalog

/**
 * The demo's library (CP35): the promo fixture's personal-video chats and clips, with the chat of
 * three playable Blender videos in front. Same members as [PromoCatalog.Library] where the shell
 * reads them, so Home and the chats draw from either.
 */
class DemoLibrary(private val pictures: PromoCatalog.Pictures) {

    private val base = PromoCatalog.Library(pictures)

    /** The chat of playable videos first, then the fixture's. */
    val chats: List<PromoCatalog.Chat> = listOf(
        PromoCatalog.Chat(DemoClips.CHAT_ID, SAMPLES_TITLE, DemoClips.bigBuckBunny.picture, ChatKind.Channel),
    ) + PromoCatalog.chats

    private val samples: List<MediaItem> = DemoClips.all.map { clip ->
        MediaItem(
            chatId = clip.chatId,
            messageId = clip.messageId,
            fileId = 0,
            title = clip.title,
            sizeBytes = clip.sizeBytes,
            durationSec = clip.durationSec,
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = pictures.bytes(clip.picture),
            date = 9_500 + (clip.messageId - 1_600).toInt(),
            fileName = clip.title + ".mp4",
            width = 1280,
            height = DemoClips.height(clip),
            // The CC BY credit, which a video's page shows as its overview.
            caption = creditOf(clip),
        )
    }

    /** Every chat's videos, newest first. */
    val byChat: Map<Long, List<MediaItem>> = mapOf(DemoClips.CHAT_ID to samples) + base.byChat

    val all: List<MediaItem> get() = byChat.values.flatten()

    /** The sample chat and the fixture's four starred chats. */
    val favourites: Set<Long> = base.favourites + DemoClips.CHAT_ID

    private val sintelItem = samples.first { it.messageId == DemoClips.sintel.messageId }

    /** Sintel 30 percent in, then the fixture's personal videos. */
    val continueWatching: List<ResumeRecord> = listOf(
        ResumeRecord(
            chatId = sintelItem.chatId, messageId = sintelItem.messageId, fileId = 0, title = sintelItem.title,
            chatTitle = SAMPLES_TITLE, sizeBytes = sintelItem.sizeBytes, durationSec = sintelItem.durationSec,
            positionMs = SINTEL_AT_MS, durationMs = sintelItem.durationSec * 1000L, updatedAt = 2_000L,
        ),
    ) + base.continueWatching

    val watchLater: List<WatchLaterRecord> = base.watchLater

    /** None: personal video names carry no episode code, so no show is followed here. */
    val newEpisodes: List<NewEpisode> = emptyList()

    /** Each Continue and Watch later record's video, for the tiles' pictures. */
    val art: Map<String, MediaItem> = base.art +
        (SettingsStore.progressKey(sintelItem.chatId, sintelItem.messageId) to sintelItem)

    val finished: Set<String> get() = base.finished

    fun point(item: MediaItem): WatchPoint? =
        if (item.chatId == sintelItem.chatId && item.messageId == sintelItem.messageId) {
            WatchPoint(SINTEL_AT_MS, item.durationSec * 1000L)
        } else {
            base.point(item)
        }

    fun isFinished(item: MediaItem) = base.isFinished(item)

    /** The clip behind [item], or null for a browse only card. */
    fun clipFor(item: MediaItem): DemoClip? = DemoClips.find(item.chatId, item.messageId)

    /** Whether [item] plays: only the three clips do. */
    fun isPlayable(item: MediaItem): Boolean = clipFor(item) != null

    companion object {
        /** A clip's credit line as its page shows it: "Sintel, (c) Blender Foundation, ...". */
        fun creditOf(clip: DemoClip): String = "${clip.title}, ${clip.credit}"

        /** The sample chat's title (the app's `demo.chat_samples` string). */
        const val SAMPLES_TITLE = "Open video samples"

        private const val SINTEL_AT_MS = 18_000L

        /**
         * Where the player starts [clip]: Sintel at the place its page and Continue watching say,
         * the rest at 0. [fromStart] (Restart, Play from start) is 0 for every clip.
         */
        fun startMs(clip: DemoClip, fromStart: Boolean = false): Long =
            if (!fromStart && clip.slug == DemoClips.sintel.slug) SINTEL_AT_MS else 0L
    }
}
