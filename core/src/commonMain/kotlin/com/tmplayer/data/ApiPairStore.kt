package com.tmplayer.data

import com.tmplayer.platform.Credentials
import com.tmplayer.platform.Logger
import com.tmplayer.platform.Paths
import java.io.File

/** What a new client is given: the credentials, whether they are the viewer's own, and the record to keep. */
data class ApiPairPick(val credentials: Credentials, val own: ApiPair?, val record: ApiPairRecord)

/**
 * Where a profile's own API pair is kept (HX112): `<database folder>-api-pair.txt` beside TDLib's
 * database folder (`tdlib-api-pair.txt`, `tdlib-p4k2q9-api-pair.txt` for another profile), so it is
 * per profile on this device and follows the database it describes, never the profile that happens
 * to be open while a switch is under way.
 *
 * Kept out of everything that leaves the device on purpose: it is not a [SettingsStore] key, so
 * neither the settings backup nor the sync file can carry it, and Android's own backup is off for
 * the whole app (`android:allowBackup="false"`). On a desktop the file is readable by its owner only.
 * Nothing here logs the hash.
 */
object ApiPairStore {
    const val SUFFIX = "-api-pair.txt"

    /** The file that goes with TDLib's database in [databaseDir]. */
    fun file(databaseDir: File): File {
        val database = databaseDir.absoluteFile
        return File(database.parentFile ?: database, database.name + SUFFIX)
    }

    /** The record in [file], or the built in pair for anything missing or unreadable. */
    fun read(file: File): ApiPairRecord {
        val text = runCatching { if (file.isFile && file.length() <= MAX_BYTES) file.readText() else null }.getOrNull()
        return ApiPairRecord.decode(text)
    }

    /**
     * Writes [record] to [file] whole or not at all (a temporary file moved over it). A record of
     * the built in pair alone removes the file. False when the disk refused.
     */
    fun write(file: File, record: ApiPairRecord): Boolean = runCatching {
        if (record.wanted == null && record.bound == null) {
            return@runCatching !file.exists() || file.delete()
        }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(record.encode())
        ownerOnly(temp)
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) {
                temp.delete()
                return@runCatching false
            }
        }
        true
    }.getOrElse {
        // The exception's own words, never the record: its text is the file's path at most.
        Logger.w(TAG, "the own API pair could not be saved: ${it::class.simpleName}")
        false
    }

    /** Removes the file of the profile on [folder] over the platform's [base] folders: the profile is gone ([Accounts.onPurge]). */
    fun forget(base: Paths, folder: String) {
        runCatching { file(AccountDirs.pathsFor(base, Profile(id = "purge", folder = folder)).databaseDir).delete() }
    }

    /**
     * The credentials for a new client: the profile's own pair when [ApiPairChoice] picks one (only
     * a whole, valid pair is ever read back), otherwise [builtIn].
     */
    fun pick(builtIn: Credentials, record: ApiPairRecord, databaseOnDisk: Boolean): ApiPairPick {
        val (own, next) = ApiPairChoice.forClient(record, databaseOnDisk)
        val credentials = own?.let { Credentials(it.id, it.hash) } ?: builtIn
        return ApiPairPick(credentials, own, next)
    }

    private fun ownerOnly(file: File) {
        runCatching {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
            file.setWritable(true, true)
        }
    }

    private const val MAX_BYTES = 4_096L
    private const val TAG = "ApiPair"
}
