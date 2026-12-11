package com.tmplayer.dev

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Debug and preview builds only: hands the chats dump ([ChatDumpReceiver]) to adb, read only,
 * since it lives in the app's internal folder and some ROMs refuse `run-as` (the POCO M2 Pro on
 * Android 16 does). Guarded by the DUMP permission, which the adb shell holds and no ordinary app
 * does. `adb shell content query --uri content://<pkg>.chatdump` lists the files;
 * `adb exec-out content read --uri content://<pkg>.chatdump/<name>` streams one.
 */
class ChatDumpProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val cursor = MatrixCursor(arrayOf("name", "size"))
        dir()?.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { cursor.addRow(arrayOf<Any>(it.name, it.length())) }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("read only")
        val file = fileOf(dir(), uri.lastPathSegment) ?: throw FileNotFoundException("no such file")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun dir(): File? = context?.let { File(File(it.filesDir, "dump"), "chats") }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("read only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("read only")

    companion object {
        /** [name] in [dir] when it is a plain file name of a file there, never a path out of it. */
        internal fun fileOf(dir: File?, name: String?): File? {
            if (dir == null || name.isNullOrEmpty() || name == "." || name == ".." || '/' in name || '\\' in name || '\u0000' in name) return null
            val file = File(dir, name)
            return file.takeIf { it.isFile && it.canonicalFile.parentFile == dir.canonicalFile }
        }
    }
}
