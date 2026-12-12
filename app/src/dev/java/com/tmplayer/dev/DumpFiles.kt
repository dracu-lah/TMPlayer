package com.tmplayer.dev

import android.content.Context
import java.io.File
import java.io.IOException

/** Where the dev dumps ([NameDumpReceiver], [ChatDumpReceiver]) write, and how, so a reader never sees half a file. */
internal object DumpFiles {

    /** `<external files>/dump[/<sub>]`, made if missing; the internal files folder where there is no external one. */
    fun dir(context: Context, sub: String? = null): File {
        val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "dump")
        return (if (sub == null) root else File(root, sub)).apply { mkdirs() }
    }

    /**
     * `<internal files>/dump/<sub>`, made if missing: for what holds other people's messages, which
     * no other app may read. Pulled with `adb exec-out run-as <pkg> tar c -C files dump/<sub>`.
     */
    fun privateDir(context: Context, sub: String): File = File(File(context.filesDir, "dump"), sub).apply { mkdirs() }

    /** [text] into [target] through a temporary file beside it. */
    fun writeAtomically(target: File, text: String) {
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeText(text)
        moveInto(temp, target)
    }

    fun moveInto(temp: File, target: File) {
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) throw IOException("could not move ${temp.name} into place")
        }
    }

    /** Leftovers of a run that was cut off: the `.tmp` files and the previous `done`. */
    fun clearUnfinished(dir: File) {
        File(dir, "done").delete()
        dir.listFiles()?.filter { it.name.endsWith(".tmp") }?.forEach { it.delete() }
    }
}
