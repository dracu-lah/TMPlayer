package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.player.EndFailure

/**
 * Where a player finds the stored video inside a ZIP or a RAR it streams: the runs of the archive's
 * bytes ([ArchiveSlice]) that are the video's, end to end. One run for a ZIP or a whole RAR, one a
 * volume for a RAR set (`Name.part1.rar`, `.part2.rar`). One rule for the phone, the television and
 * the desktop, which show the runs to their player as the whole file.
 */
object ArchiveWindows {

    sealed interface Opened {
        /** The video plays: [windows] are its bytes in the joined stream, [name] its own, [notice] what the viewer should know. */
        data class Plays(val windows: List<ArchiveSlice>, val name: String, val notice: String?) : Opened

        /** It does not, and [reason] says why; [retryable] when another try could read it. */
        data class Refused(val reason: String, val retryable: Boolean, val endMissing: Boolean = false, val starved: Boolean = false) : Opened {
            /** What the `Video end:` line names: bytes that never came are not the archive's fault. */
            val endFailure: EndFailure
                get() = when {
                    starved -> EndFailure.Starved
                    endMissing -> EndFailure.PartMissing
                    else -> EndFailure.ArchivePacked
                }
        }
    }

    /**
     * The video in [source]: a whole archive (or one cut into raw byte pieces) for [volumeSizes]
     * null, else a RAR set whose volumes have these sizes, in order from the first, joined in [source].
     * [pieces] is how many raw pieces [source] joins (more than 1 lets a ZIP with no end record say its last piece is missing).
     */
    suspend fun open(source: ZipSource, volumeSizes: List<Long>? = null, pieces: Int = 0): Opened {
        var facts = ""
        // A read that brought nothing inside the archive: Telegram did not send the bytes in time.
        var unread = false
        val watched = object : ZipSource {
            override val size: Long = source.size
            override suspend fun read(offset: Long, length: Int): ByteArray? =
                source.read(offset, length).also { if (it == null && offset >= 0 && offset < size) unread = true }
        }
        val found = find(watched, volumeSizes, pieces) { facts = it }
        val opened = if (unread && found is Opened.Refused && found.retryable) found.copy(starved = true) else found
        // One line for a report (T5: a log carried no word on an archive), never the file's name.
        val what = if (volumeSizes == null) "one archive" else "RAR set of ${volumeSizes.size} volumes"
        Logger.i(TAG, "$what: " + when (opened) {
            is Opened.Plays -> "plays from ${opened.windows.size} windows, ${opened.windows.sumOf { it.length }} bytes${if (opened.notice != null) ", with a note" else ""}"
            is Opened.Refused -> "refused: ${opened.reason}"
        } + if (facts.isEmpty()) "" else " ($facts)")
        return opened
    }

    private suspend fun find(source: ZipSource, volumeSizes: List<Long>?, pieces: Int, told: (String) -> Unit): Opened {
        // A 7z is told by its first bytes whatever its name ("Name.001"): nothing here opens one.
        if (ArchiveSniff.kindOf(source) == ArchiveSniff.Kind.SevenZip) {
            return Opened.Refused(L.gridArchiveReason(ArchiveKind.SevenZip.label), retryable = false, endMissing = false)
        }
        val verdict = if (volumeSizes == null) ZipArchive.inspect(source, pieces = pieces) else RarArchive.inspectVolumes(source, volumeSizes)
        told(verdict.facts)
        val video = verdict.entry?.takeIf { verdict.kind == ZipVerdict.Kind.Playable }
            ?: return Opened.Refused(verdict.reason.orEmpty(), verdict.retryable, verdict.kind == ZipVerdict.Kind.EndMissing)
        val windows = verdict.slices.ifEmpty {
            val start = ZipArchive.dataOffset(source, video)
                ?: return Opened.Refused(if (verdict.rar) L.playerRarUnreadable else L.playerZipUnreadable, retryable = true)
            listOf(ArchiveSlice(start, video.uncompressedSize))
        }
        return Opened.Plays(windows, video.name.substringAfterLast('/'), verdict.notice)
    }

    private const val TAG = "Archive"

    /** Whether [fileName] is one volume of a RAR set the player follows (`Name.part2.rar`), not a whole RAR. */
    fun isRarVolume(fileName: String): Boolean = SplitPieces.pieceOf(fileName)?.rarVolume == true
}
