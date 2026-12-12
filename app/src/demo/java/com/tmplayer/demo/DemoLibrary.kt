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
 * The demo's library (CP35): the promo fixture's chats and videos, with the chat of three
 * playable Blender videos in front. The fixture's own names read like a release collection, so
 * the browse only cards get plain names here ([neutralNames]), in the demo build alone:
 * `PromoCatalog` and the store screenshots keep theirs. Same members as [PromoCatalog.Library]
 * where the shell reads them, so Home and the chats draw from either.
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

    private val browseOnly: Map<Long, List<MediaItem>> = base.byChat.mapValues { (_, items) -> items.map(::neutral) }

    /** Every chat's videos, newest first. */
    val byChat: Map<Long, List<MediaItem>> = mapOf(DemoClips.CHAT_ID to samples) + browseOnly

    val all: List<MediaItem> get() = byChat.values.flatten()

    /** The sample chat and the fixture's four starred chats. */
    val favourites: Set<Long> = base.favourites + DemoClips.CHAT_ID

    private val renamed: Map<String, MediaItem> = browseOnly.values.flatten().associateBy { SettingsStore.progressKey(it.chatId, it.messageId) }

    private fun nameOf(chatId: Long, messageId: Long): MediaItem? = renamed[SettingsStore.progressKey(chatId, messageId)]

    private val sintelItem = samples.first { it.messageId == DemoClips.sintel.messageId }

    /** Sintel 30 percent in, then the fixture's, under their plain names. */
    val continueWatching: List<ResumeRecord> = listOf(
        ResumeRecord(
            chatId = sintelItem.chatId, messageId = sintelItem.messageId, fileId = 0, title = sintelItem.title,
            chatTitle = SAMPLES_TITLE, sizeBytes = sintelItem.sizeBytes, durationSec = sintelItem.durationSec,
            positionMs = SINTEL_AT_MS, durationMs = sintelItem.durationSec * 1000L, updatedAt = 2_000L,
        ),
    ) + base.continueWatching.map { record ->
        nameOf(record.chatId, record.messageId)?.let { record.copy(title = it.title) } ?: record
    }

    val watchLater: List<WatchLaterRecord> = base.watchLater.map { record ->
        nameOf(record.chatId, record.messageId)?.let { record.copy(title = it.title, fileName = it.fileName) } ?: record
    }

    /** None: plain names carry no episode code, so no show is followed here. */
    val newEpisodes: List<NewEpisode> = emptyList()

    /** Each Continue and Watch later record's video, for the tiles' pictures. */
    val art: Map<String, MediaItem> = base.art.mapValues { (key, item) -> nameOf(item.chatId, item.messageId) ?: item } +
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

    private fun neutral(item: MediaItem): MediaItem {
        val name = requireNotNull(neutralNames[item.fileName]) { "no plain name for ${item.fileName}" }
        return item.copy(
            title = name,
            fileName = name,
            caption = if (item.caption.isEmpty()) "" else name,
            mimeType = "video/mp4",
        )
    }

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

        /**
         * The fixture's file names to the ones the demo shows: what a person calls their own
         * videos. No year, resolution, codec or release tag, and no real title.
         */
        internal val neutralNames: Map<String, String> = mapOf(
            "The Quiet Orbit (2024) 2160p.mkv" to "Trip to the coast.mp4",
            "The Quiet Orbit (2024) 1080p.mkv" to "Trip to the coast, short cut.mp4",
            "Saltwater Lanterns (2023) 1080p.mkv" to "Birthday dinner.mp4",
            "Saltwater Lanterns (2023) 720p.mkv" to "Birthday dinner, phone copy.mp4",
            "Monsoon Express (2022) 1080p.mkv" to "Garden in spring.mp4",
            "Paper Kingdoms (2021) 1080p.mkv" to "Paper crafts.mp4",
            "Last Light at Kestrel Point (2020) 1080p.mkv" to "Harbour walk.mp4",
            "Neon Tiffin (2024) 720p.mp4" to "Street food night.mp4",
            "Harbour Lines S01E01.mkv" to "Morning at the dock.mp4",
            "Harbour Lines S01E02.mkv" to "Evening meeting.mp4",
            "Harbour Lines S01E03.mkv" to "Boat ride.mp4",
            "Harbour Lines S01E04.mkv" to "Market visit.mp4",
            "Skybound Academy - 01 1080p.mkv" to "Glider club, first flight.mp4",
            "Skybound Academy - 02 1080p.mkv" to "Glider club, race day.mp4",
            "Skybound Academy - 03 1080p.mkv" to "Glider club, library visit.mp4",
            "Skybound Academy - 04 1080p.mkv" to "Glider club, sunset.mp4",
            "Coding from Zero - Welcome and setup.mp4" to "Course intro.mp4",
            "Coding from Zero - Lesson 01 - Variables.mp4" to "Lecture 1.mp4",
            "Coding from Zero - Lesson 02 - Loops.mp4" to "Lecture 2.mp4",
            "Coding from Zero - Lesson 03 - Functions.mp4" to "Lecture 3.mp4",
            "Coding from Zero - Lesson 04 - Files.mp4" to "Lecture 4.mp4",
            "Wild Coasts S01E01 2160p.mkv" to "Seabird cliffs.mp4",
            "Wild Coasts S01E02 2160p.mkv" to "Mangrove walk.mp4",
            "Wild Coasts S01E03 2160p.mkv" to "Reef dive.mp4",
            "old-fort-live-full-set-1080p.mp4" to "Concert from the crowd.mp4",
            "ladakh-ride-day-3-4k.mp4" to "Mountain ride, day 3.mp4",
        )
    }
}
