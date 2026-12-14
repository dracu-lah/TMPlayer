package android.system

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.errno
import platform.posix.stat

/** Android's android.system.StructStat: the fields TMPlayer reads for allocated file size. */
class StructStat(
    val st_blocks: Long,
    val st_size: Long,
)

/** Android's android.system.Os, backed by POSIX stat on iOS. */
object Os {
    @OptIn(ExperimentalForeignApi::class)
    fun stat(path: String): StructStat = memScoped {
        val info = alloc<stat>()
        if (stat(path, info.ptr) != 0) throw java.io.IOException("stat failed for $path (errno $errno)")
        StructStat(st_blocks = info.st_blocks, st_size = info.st_size)
    }
}
