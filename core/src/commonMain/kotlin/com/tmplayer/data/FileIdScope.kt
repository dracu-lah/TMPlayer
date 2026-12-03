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
