package com.tmplayer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * An open past the last byte one of TMPlayer's own streams has ([TdDataSource], [JoinedDataSource]):
 * the container points at bytes the file does not have, an index in a part not in the chat or a
 * file cut short, and every try fails alike, so the player says why instead of retrying (TMP-5XBU).
 * A past-end from anywhere else (a download replaced on the disk, a proxy's 416) keeps its retry.
 */
class ReadPastEnd(position: Long, size: Long, what: String) :
    DataSourceException("Read at $position past the end of $what of $size bytes", PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) {
    companion object {
        fun check(position: Long, size: Long, what: String) {
            if (position > size) throw ReadPastEnd(position, size, what)
        }
    }
}

/** The scheme of a video joined from byte pieces: see [joinedUri]. */
const val JOINED_SCHEME = "tdjoin"

/**
 * One URI for a video cut into raw byte pieces ([com.tmplayer.data.SplitPieces]): each piece's
 * own URI (`tdfile://<id>` for a stream, `file://` for a download) with its exact length, in order.
 */
fun joinedUri(pieces: List<Pair<Uri, Long>>, windows: List<com.tmplayer.data.ArchiveSlice> = emptyList()): Uri {
    val builder = Uri.Builder().scheme(JOINED_SCHEME).authority("pieces")
    pieces.forEach { (uri, size) ->
        builder.appendQueryParameter("p", uri.toString())
        builder.appendQueryParameter("s", size.toString())
    }
    // A stored video inside a ZIP or a RAR: the stream seen through the windows that hold its bytes
    // (one, or one a volume of a RAR set), end to end, so the player meets the video's own bytes as if
    // they were the whole file ([com.tmplayer.data.ArchiveWindows]).
    windows.forEach { window ->
        builder.appendQueryParameter("zo", window.start.toString())
        builder.appendQueryParameter("zl", window.length.toString())
    }
    return builder.build()
}

/**
 * Plays a video cut into byte pieces as the one file it was: the pieces' bytes end to end, its
 * length their sum, a position mapped to a piece and an offset in it ([PieceMap]). Only the piece
 * being read is open, so only the ranges the player asks for are fetched, and each piece streams
 * through [TdDataSource] with its own Low storage and "Save mobile data" bounds, as any file does.
 *
 * Any other URI goes straight to [direct], so this sits where [TdDataSource] did.
 *
 * @param pieces makes the reader of one piece: [TdDataSource] for `tdfile://`, the disk for `file://`.
 * @param onLeftPiece told the URI of a piece a seek has moved off, so its download can stop.
 * @param onNearSeam told, once per seam, the URI and offset of the piece the reading is about to
 *   open and how many bytes of it to fetch ahead ([PieceSeam]), so its download is under way
 *   before the reading arrives instead of starting cold at the seam.
 * @param bytesPerSecond the video's bitrate in bytes a second, 0 when unknown.
 */
@UnstableApi
class JoinedDataSource(
    private val direct: DataSource,
    private val pieces: DataSource.Factory,
    private val onLeftPiece: (Uri) -> Unit = {},
    private val onNearSeam: (uri: Uri, offset: Long, lead: Long) -> Unit = { _, _, _ -> },
    private val bytesPerSecond: () -> Long = { 0L },
) : DataSource {

    private val listeners = ArrayList<TransferListener>()

    private var uri: Uri? = null
    private var joined: Joined? = null

    /** The reader of the piece being read, for a joined video. */
    private var current: DataSource? = null
    private var currentIndex = -1

    /** The piece read last, kept across a close and a reopen, which is how Media3 seeks. */
    private var lastIndex = -1

    /** Pieces already announced through [onNearSeam], kept across reopens so a seek back and forward does not ask twice. */
    private val announced = HashSet<Int>()

    /** Where the next byte is read in the pieces joined, and where that is in the file shown. */
    private var position = 0L
    private var shown = 0L
    private var bytesRemaining = 0L

    /** Bytes left before the window being read ends: the next window starts somewhere else in the pieces. */
    private var windowLeft = 0L

    /**
     * [windowStarts] are where in the joined bytes each window of the file shown begins, and
     * [windows] their lengths laid end to end: the file shown. One window of the whole without an archive.
     */
    private class Joined(val uris: List<Uri>, val map: PieceMap, val windowStarts: List<Long>, val windows: PieceMap) {
        /** Where [shownAt] of the file shown is in the joined bytes, and how much of its window is left, or null past the end. */
        fun place(shownAt: Long): Pair<Long, Long>? {
            val spot = windows.locate(shownAt) ?: return null
            return (windowStarts[spot.index] + spot.offset) to (windows.sizes[spot.index] - spot.offset)
        }
    }

    override fun addTransferListener(transferListener: TransferListener) {
        direct.addTransferListener(transferListener)
        listeners += transferListener
    }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        if (dataSpec.uri.scheme != JOINED_SCHEME) {
            joined = null
            return direct.open(dataSpec)
        }
        val video = parse(dataSpec.uri)
        joined = video
        // Positions asked for are in the windows; the pieces are read where the window holding one says.
        val total = video.windows.total
        ReadPastEnd.check(dataSpec.position, total, "a joined video")
        shown = dataSpec.position
        bytesRemaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) total - dataSpec.position else minOf(dataSpec.length, total - dataSpec.position)
        windowLeft = 0
        video.place(shown)?.let { (at, left) ->
            position = at
            windowLeft = left
        }
        if (bytesRemaining > 0) openPieceAt(position)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (joined == null) return direct.read(buffer, offset, length)
        if (length == 0) return 0
        while (true) {
            if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
            if (windowLeft == 0L) {
                // The end of a window: the next one (a RAR set's next volume) starts elsewhere in the pieces.
                closePiece()
                val (at, left) = joined!!.place(shown) ?: return C.RESULT_END_OF_INPUT
                position = at
                windowLeft = left
            }
            val source = current ?: openPieceAt(position) ?: return C.RESULT_END_OF_INPUT
            val wanted = minOf(length.toLong(), bytesRemaining, windowLeft).toInt()
            val read = source.read(buffer, offset, wanted)
            if (read == C.RESULT_END_OF_INPUT) {
                // The end of this piece: the next one carries on from its first byte.
                closePiece()
                val map = joined!!.map
                val next = currentIndexAfter(position, map) ?: return C.RESULT_END_OF_INPUT
                if (map.startOf(next) != position) throw IOException("Piece ${next + 1} does not start where the last ended")
                continue
            }
            position += read
            shown += read
            bytesRemaining -= read
            windowLeft -= read
            announceSeam()
            return read
        }
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (joined == null) direct.responseHeaders else emptyMap()

    override fun close() {
        if (joined == null) {
            direct.close()
        } else {
            closePiece()
        }
        joined = null
        uri = null
    }

    /** Opens the piece holding [at], from the byte in it, or returns null at the end of the video. */
    private fun openPieceAt(at: Long): DataSource? {
        val video = joined ?: return null
        val spot = video.map.locate(at) ?: return null
        // A seek that left one piece for another: the one left needs fetching no further.
        if (lastIndex >= 0 && lastIndex != spot.index && lastIndex != spot.index - 1) {
            announced -= lastIndex
            val _ = runCatching { onLeftPiece(video.uris[lastIndex]) }
        }
        val source = pieces.createDataSource()
        listeners.forEach(source::addTransferListener)
        val left = video.map.sizes[spot.index] - spot.offset
        source.open(
            DataSpec.Builder()
                .setUri(video.uris[spot.index])
                .setPosition(spot.offset)
                .setLength(left)
                .build(),
        )
        current = source
        currentIndex = spot.index
        lastIndex = spot.index
        return source
    }

    /** Tells [onNearSeam] once when the next piece to open is within the lead of being needed. */
    private fun announceSeam() {
        val video = joined ?: return
        val ahead = PieceSeam.next(video.map, position, video.windowStarts, video.windows, shown) ?: return
        if (ahead.piece in announced) return
        val rate = runCatching(bytesPerSecond).getOrDefault(0L)
        val available = video.map.sizes[ahead.piece] - ahead.offset
        if (!PieceSeam.due(ahead.distance, rate, available)) return
        announced += ahead.piece
        val _ = runCatching { onNearSeam(video.uris[ahead.piece], ahead.offset, PieceSeam.lead(rate, available)) }
    }

    private fun closePiece() {
        val source = current ?: return
        current = null
        currentIndex = -1
        source.close()
    }

    private fun currentIndexAfter(at: Long, map: PieceMap): Int? = map.locate(at)?.index

    private fun parse(uri: Uri): Joined {
        val uris = uri.getQueryParameters("p").map(Uri::parse)
        val sizes = uri.getQueryParameters("s").map { it.toLongOrNull() ?: throw IOException("Bad piece size in $uri") }
        if (uris.isEmpty() || uris.size != sizes.size) throw IOException("Not a joined video: $uri")
        val map = PieceMap(sizes)
        val starts = uri.getQueryParameters("zo").map { it.toLongOrNull() ?: throw IOException("Bad window in $uri") }
        val lengths = uri.getQueryParameters("zl").map { it.toLongOrNull() ?: throw IOException("Bad window in $uri") }
        if (starts.size != lengths.size) throw IOException("Bad window in $uri")
        // A window that leaves the pieces is a bad archive, not something to read past the end of.
        starts.zip(lengths).forEach { (start, length) ->
            if (start < 0 || length < 0 || length > map.total - start) throw IOException("Window outside the pieces in $uri")
        }
        if (starts.isEmpty()) return Joined(uris, map, listOf(0L), PieceMap(listOf(map.total)))
        return Joined(uris, map, starts, PieceMap(lengths))
    }

    class Factory(
        private val direct: DataSource.Factory,
        private val pieces: DataSource.Factory,
        private val onLeftPiece: (Uri) -> Unit = {},
        private val onNearSeam: (uri: Uri, offset: Long, lead: Long) -> Unit = { _, _, _ -> },
        private val bytesPerSecond: () -> Long = { 0L },
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            JoinedDataSource(direct.createDataSource(), pieces, onLeftPiece, onNearSeam, bytesPerSecond)
    }
}
