package com.tmplayer.dev

import com.tmplayer.data.ArchiveFile
import com.tmplayer.data.ArchiveKind
import com.tmplayer.data.Archives
import com.tmplayer.data.MediaItem
import com.tmplayer.data.RarArchive
import com.tmplayer.data.ZipArchive
import com.tmplayer.data.ZipSource
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.valueOrNull
import dev.g000sha256.tdl.TdlClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.Writer

/**
 * Debug and preview builds only: one line per archive a chat lists ([ArchiveFile]) and per RAR or
 * ZIP the chat lists as a video, with what the player would say of it. A RAR's block headers are
 * read through TDLib by range (only where headers are, never the video), so a dump tells a stored
 * RAR from a compressed, locked or multi-volume one without opening each in the player.
 */
internal class RarProbe(private val client: TdlClient) {

    private var probed = 0

    suspend fun write(chat: String, items: List<MediaItem>, archives: List<ArchiveFile>, out: Writer) {
        val unique = Archives.merge(emptyList(), archives)
        val listed = Archives.listed(unique).mapTo(HashSet()) { it.messageId }
        for (file in unique) {
            val line = JSONObject()
                .put("chat", chat)
                .put("as", "archive")
                .put("messageId", file.messageId)
                .put("fileName", file.fileName)
                .put("sizeBytes", file.sizeBytes)
                .put("kind", file.kind.name)
                .put("volume", file.volume)
                .put("locked", file.locked)
                .put("candidate", file.candidate)
                .put("listed", file.messageId in listed)
                .put("why", file.why.name)
            if (file.kind == ArchiveKind.Rar) probe(file.fileId, file.sizeBytes)?.let { line.put("probe", it) }
            out.write(line.toString())
            out.write("\n")
        }
        for (item in items) {
            val name = item.fileName
            if (!Archives.opensAsContainer(name) && item.pieces.none { Archives.opensAsContainer(it.fileName) }) continue
            val line = JSONObject()
                .put("chat", chat)
                .put("as", "video")
                .put("messageId", item.messageId)
                .put("fileName", name)
                .put("sizeBytes", item.sizeBytes)
                .put("pieces", JSONArray(item.pieces.map { it.fileName }))
            if (item.pieces.isEmpty() && name.endsWith(".rar", ignoreCase = true)) probe(item.fileId, item.sizeBytes)?.let { line.put("probe", it) }
            out.write(line.toString())
            out.write("\n")
        }
    }

    /** What the RAR's headers say: its version, the player's verdict and each entry. Null past [MAX_PROBES]. */
    private suspend fun probe(fileId: Int, size: Long): JSONObject? {
        if (probed++ >= MAX_PROBES || size <= 0) return null
        val source = object : ZipSource {
            override val size: Long = size

            override suspend fun read(offset: Long, length: Int): ByteArray? = runCatchingCancellable {
                val want = minOf(length.toLong(), size - offset)
                if (want <= 0) return@runCatchingCancellable ByteArray(0)
                val _ = client.downloadFile(fileId, 1, offset, want, true)
                client.readFilePart(fileId, offset, want).valueOrNull?.data
            }.getOrNull()
        }
        val head = source.read(0, 8) ?: return JSONObject().put("error", "unreadable")
        val verdict = ZipArchive.inspect(source)
        val entries = RarArchive.entries(source).orEmpty().take(20).map { entry ->
            JSONObject()
                .put("name", entry.name)
                .put("method", entry.method)
                .put("packed", entry.compressedSize)
                .put("unpacked", entry.uncompressedSize)
                .put("dataStart", entry.dataStart)
                .put("encrypted", entry.encrypted)
                .put("split", entry.split)
        }
        return JSONObject()
            .put("rarVersion", RarArchive.versionOf(head))
            .put("verdict", verdict.kind.name)
            .put("reason", verdict.reason ?: JSONObject.NULL)
            .put("entries", JSONArray(entries))
    }

    private companion object {
        /** Files probed in one dump: each costs a few small TDLib downloads. */
        const val MAX_PROBES = 60
    }
}
