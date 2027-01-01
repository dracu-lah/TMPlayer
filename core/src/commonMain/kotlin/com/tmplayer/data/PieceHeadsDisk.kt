package com.tmplayer.data

import com.tmplayer.platform.Background
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File

/** Keeps [PieceHeads] in [file] across restarts. A file that cannot be read or written costs a second read of a few heads. */
object PieceHeadsDisk {

    /** More than [PieceHeads] ever writes. */
    private const val MAX_BYTES = 200_000L
    private const val SETTLE_MS = 500L

    fun attach(file: File) {
        // A removed account's message ids do not stay behind.
        Accounts.onPurge {
            PieceHeads.clear()
            val _ = runCatching { file.delete() }
        }
        Background.scope.launch {
            load(file)
            PieceHeads.state.drop(1).conflate().collect {
                delay(SETTLE_MS)
                save(file)
            }
        }
    }

    fun load(file: File) {
        val text = runCatching { file.takeIf { it.isFile && it.length() <= MAX_BYTES }?.readText() }.getOrNull() ?: return
        PieceHeads.restore(text)
    }

    fun save(file: File) {
        val _ = runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".tmp")
            temp.writeText(PieceHeads.encode())
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }
}
