package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger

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
        data class Refused(val reason: String, val retryable: Boolean, val endMissing: Boolean = false) : Opened
    }

    /**
     * The video in [source]: a whole archive (or one cut into raw byte pieces) for [volumeSizes]
     * null, else a RAR set whose volumes have these sizes, in order from the first, joined in [source].
     * [pieces] is how many raw pieces [source] joins (more than 1 lets a ZIP with no end record say its last piece is missing).
     */
    suspend fun open(source: ZipSource, volumeSizes: List<Long>? = null, pieces: Int = 0): Opened {
        var facts = ""
        val opened = find(source, volumeSizes, pieces) { facts = it }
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
