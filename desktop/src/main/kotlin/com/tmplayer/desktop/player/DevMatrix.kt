package com.tmplayer.desktop.player

import com.tmplayer.data.ArchiveSniff
import com.tmplayer.data.ArchiveWindows
import com.tmplayer.data.EpisodeNeighbours
import com.tmplayer.data.Archives
import com.tmplayer.data.ZipSource
import kotlinx.coroutines.delay
import org.openani.mediamp.source.MediaData
import java.io.File
import java.io.IOException

/**
 * The playback matrix (`--expect`, [main]): each clip of testmedia/expected.tsv played in the real
 * [PlayerScreen], and what happened compared with its desktop column.
 */
internal data class MatrixRow(
    val name: String,
    val width: Int,
    val height: Int,
    val video: String,
    val audio: String,
    val desktop: String,
    /** A known reason the desktop does not do it yet; "" for none. Never a silent failure ([matrixGap]). */
    val gap: String = "",
) {
    val plays: Boolean get() = desktop == "play"
}

/** The rows of expected.tsv. A comment or the header is left out; a broken row throws. */
internal fun matrixRows(text: String): List<MatrixRow> = text.lines()
    .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("name\t") }
    .map { line ->
        val cells = line.split('\t').map(String::trim)
        require(cells.size >= 6 && cells[0].isNotEmpty()) { "Not a row: $line" }
        val width = requireNotNull(cells[1].toIntOrNull()) { "No width: $line" }
        val height = requireNotNull(cells[2].toIntOrNull()) { "No height: $line" }
        require(cells[5] == "play" || cells[5].startsWith("refuse")) { "Neither play nor refuse: $line" }
        MatrixRow(cells[0], width, height, cells[3], cells[4], cells[5], cells.getOrElse(9) { "" })
    }

/** What is wrong with what happened to [row], or null when it is what the table asks for. */
internal fun matrixFault(
    row: MatrixRow,
    status: PlaybackStatus,
    tracks: List<MediaTrack>,
    openFailure: String?,
    soundError: Boolean = false,
): String? {
    val said = openFailure ?: status.error
    if (!row.plays) {
        return if (said != null || status.noPicture) null else "should say why it cannot play, but ${if (status.ended) "played to the end" else "said nothing"}"
    }
    val audio = tracks.filter { it.type == TrackType.Audio }
    val video = tracks.firstOrNull { it.type == TrackType.Video }
    return when {
        said != null -> "failed: $said"
        status.noPicture -> "no picture"
        !status.ended -> "did not reach the end (at ${status.positionMs} ms, opened ${status.opened})"
        status.videoWidth != row.width || status.videoHeight != row.height -> "picture is ${status.videoWidth}x${status.videoHeight}"
        video?.codec != row.video -> "video codec is ${video?.codec}"
        audio.none { it.codec == row.audio } -> "sound codec is ${audio.map { it.codec }}"
        audio.none { it.selected } -> "no sound track playing (no sound output?)"
        // A damaged track stays selected and plays to the end in silence: only mpv's own line says so.
        soundError -> "the sound did not decode"
        else -> null
    }
}

/** Whether a failed [row] is its known gap: named in the table, and the player said what was wrong. */
internal fun matrixGap(row: MatrixRow, status: PlaybackStatus, openFailure: String?): Boolean =
    row.gap.isNotEmpty() && (openFailure != null || status.error != null || status.noPicture)

/**
 * A clip as the app would open it: a single file as [LocalPlayerMedia] does; pieces named `.001` and on
 * joined, and an archive's stored video seen through it, from the same parts as the streamed player
 * ([JoinedStreamBytes], [ArchiveSniff], [ArchiveWindows], [WindowedBytes]). No neighbours, so
 * nothing plays on by itself.
 */
internal class MatrixMedia(private val file: File, private val local: LocalPlayerMedia = LocalPlayerMedia(file)) : PlayerMedia by local {

    /** Why [open] refused the file, in the player's words. */
    @Volatile
    var failure: String? = null
        private set

    override suspend fun episodes() = EpisodeNeighbours.around(item, emptyList())

    override suspend fun open(): MediaData {
        val piece = PIECE.matches(file.name)
        val name = if (piece) file.name.dropLast(4) else file.name
        if (!piece && !Archives.opensAsContainer(name)) return local.open()
        return try {
            joined(if (piece) pieces() else listOf(file), name)
        } catch (e: IOException) {
            failure = e.message
            throw e
        }
    }

    private fun pieces(): List<File> = file.absoluteFile.parentFile
        ?.listFiles { f -> PIECE.matches(f.name) && f.name.dropLast(4) == file.name.dropLast(4) }
        .orEmpty().sortedBy { it.name }

    private suspend fun joined(files: List<File>, name: String): MediaData {
        val bytes = JoinedStreamBytes(sizes = files.map { it.length() }, open = { index, _ -> LocalFileBytes(files[index]) })
        val archive = object : ZipSource {
            override val size: Long = bytes.size
            override suspend fun read(offset: Long, length: Int): ByteArray? = bytes.readRange(offset, length)
        }
        if (!ArchiveSniff.archiveOrRaw(Archives.opensAsContainer(name), ArchiveSniff.headOf(archive) ?: ByteArray(0))) {
            return TdMediaData(bytes, "matrix/$name")
        }
        return when (val opened = ArchiveWindows.open(archive, null, if (files.size > 1) files.size else 0)) {
            is ArchiveWindows.Opened.Refused -> throw IOException(opened.reason)
            is ArchiveWindows.Opened.Plays -> TdMediaData(WindowedBytes(bytes, opened.windows), "matrix/${opened.name.substringAfterLast('/')}")
        }
    }

    private companion object {
        val PIECE = Regex(""".+\.\d{3}""")
    }
}

private const val SOUND_ERROR = "[ad] Error decoding audio."

/** Waits for [engine] to finish [row]'s clip or refuse it, at most [timeoutMs], and says what is wrong. */
internal suspend fun matrixWatch(row: MatrixRow, media: MatrixMedia, engine: PlaybackEngine, timeoutMs: Long = 30_000): String? {
    val from = System.currentTimeMillis()
    // A pooled engine may still hold the last clip's end for a moment: wait for this one to start.
    var started = false
    while (System.currentTimeMillis() - from < timeoutMs) {
        val s = engine.state.value
        if (media.failure != null || s.error != null || (!row.plays && s.noPicture)) break
        if (s.opened && !s.ended) started = true
        if (started && s.ended) break
        delay(50)
    }
    return matrixFault(row, engine.state.value, engine.tracks.value, media.failure, MpvLogLines.app.said(SOUND_ERROR))
}
