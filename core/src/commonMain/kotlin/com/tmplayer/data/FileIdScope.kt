package com.tmplayer.data

import java.util.UUID

/**
 * Which TDLib client the file ids in hand belong to (HX97).
 *
 * A TDLib file id is a number the running client hands out: after a restart, or on another
 * profile's database after a switch, the same number names a different file ([Td.fileIdFits]
 * says the same for the player). A picture kept by file id, in memory or on the disk, is
 * therefore only good for the client that gave the id: drawn under a later one it showed a chat's
 * profile picture on a video's card and a video's frame in a chat's circle.
 *
 * [generation] is the live client's ([TdSession.generation]), set by [Td] as each client starts;
 * [token] adds this process to it, for what is written to the disk and read back by a later run.
 *
 * Why a restart drops the picture ids even with TDLib's file database on (checked 2026-12-03, HX96
 * review): [Td] starts TDLib with `useFileDatabase = true`, and that database keeps what TDLib
 * knows about a file (its remote id, its local path, the parts on the disk), keyed by the file's
 * location, not by the integer id. The integer is handed out by the running client's file manager
 * in the order files are met, so the same database gives other numbers after a restart; TDLib's
 * API names only `remoteFile.id` as good across restarts. HX97's wrong pictures came from exactly
 * that (a cache drawn by the next launch). A key tied to the database would therefore not keep the
 * cache right: the process stays in the token. What is stable is `remoteFile.uniqueId`
 * ([MediaItem.thumbnailKey]), and Home keeps its thumbnails on the disk under it ([HomeThumbs], SP1),
 * so the first frame after a cold start draws them sharp; the rest have the inline previews until
 * the refresh brings the sharp pictures.
 */
object FileIdScope {

    /** This process, so a number written by an earlier run never matches. */
    private val process: String = UUID.randomUUID().toString().take(12)

    @Volatile
    var generation: Long = 0L
        private set

    /** The scope of the ids in hand now: this process and its live client. */
    val token: String get() = "$process:$generation"

    /** Called by [Td] when a new client starts; the ids of the one before no longer name the same files. */
    fun started(generation: Long) {
        this.generation = generation
    }
}
