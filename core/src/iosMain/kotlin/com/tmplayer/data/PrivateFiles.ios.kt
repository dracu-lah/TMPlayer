package com.tmplayer.data

import java.io.File

/**
 * iOS's [PrivateFiles]: no java.nio.file here, so the owner only write is
 * [ApiPairStore.writeLegacy]'s, over POSIX chmod and rename (the stand in java.io.File). The app's
 * sandbox is private to it already; this is the second lock.
 */
internal object PrivateFiles {
    @Suppress("UNUSED_PARAMETER")
    fun write(dir: File, target: File, bytes: ByteArray): Boolean? = null
}
