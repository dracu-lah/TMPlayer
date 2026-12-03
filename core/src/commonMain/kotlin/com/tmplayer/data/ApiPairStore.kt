package com.tmplayer.data

import com.tmplayer.platform.Credentials
import com.tmplayer.platform.Logger
import java.io.File

/** What a new client is given: the credentials, whether they are the viewer's own, and the record to keep. */
data class ApiPairPick(val credentials: Credentials, val own: ApiPair?, val record: ApiPairRecord)

/** What [ApiPairStore.forClient] makes of a profile's pair file for a new client. */
sealed interface ApiPairStart {
    /** Start with [pick]; its record is on the disk. */
    data class Start(val pick: ApiPairPick) : ApiPairStart

    /** The file could not be read: which pair the database was made with is not known, so nothing starts. */
    data object Damaged : ApiPairStart

    /** A new database's pair could not be saved: starting would make a database nothing records the pair of. */
    data object Unsaved : ApiPairStart
}

/**
 * Where a profile's own API pair is kept (HX112): `<database folder>-api-pair.txt` beside TDLib's
 * database folder (`tdlib-api-pair.txt`, `tdlib-p4k2q9-api-pair.txt` for another profile), so it is
 * per profile on this device and follows the database it describes, never the profile that happens
 * to be open while a switch is under way. [AccountDirs.wipe] deletes it with the database's folders,
 * and a sign out forgets it ([afterSignOut]).
 *
 * Kept out of everything that leaves the device on purpose: it is not a [SettingsStore] key, so
 * neither the settings backup nor the sync file can carry it, and Android's own backup is off for
 * the whole app (`android:allowBackup="false"`). The file is readable by its owner only, from the
 * moment it exists, before the secret is written into it ([write]). Nothing here logs the hash.
 *
 * Every read, change and delete runs under one lock, so a sign in reading the file and the API ID
 * screen saving it never interleave and lose each other's `bound` ([change]). The first use of a
 * folder sweeps the temporary copies a killed process left in it ([sweep]).
 */
object ApiPairStore {
    const val SUFFIX = "-api-pair.txt"

    private const val TEMP = ".tmp"

    /**
     * Android's API level, set by the app at start; null elsewhere. Below Android 8 java.nio.file is
     * the desugared copy :app bundles, which has no POSIX attributes, so the owner only write takes
     * the plain file calls there ([writerFor]).
     */
    @Volatile
    var androidSdk: Int? = null

    private val lock = Any()
    private val swept = HashSet<String>()

    /** How the file is written: java.nio.file's owner only temporary and atomic move, or the plain file calls. */
    internal enum class Writer { Nio, Legacy }

    /** [Writer.Legacy] below Android 8 (API 26), where the platform has no java.nio.file of its own. */
    internal fun writerFor(androidSdk: Int?): Writer = if (androidSdk != null && androidSdk < 26) Writer.Legacy else Writer.Nio

    /** The file that goes with TDLib's database in [databaseDir]. */
    fun file(databaseDir: File): File {
        val database = databaseDir.absoluteFile
        return File(database.parentFile ?: database, database.name + SUFFIX)
    }

    /**
     * The record in [file]: the built in pair when there is no file, null when it is damaged (empty,
     * too big, unreadable or not what [ApiPairRecord.encode] writes). A damaged file is never taken
     * for the built in pair.
     */
    fun read(file: File): ApiPairRecord? = locked(file) { readLocked(file) }

    /**
     * Writes [record] to [file] whole or not at all. A record of the built in pair alone removes the
     * file. False when the disk refused, or when the file could not be made owner only: then nothing
     * of the secret was written.
     */
    fun write(file: File, record: ApiPairRecord): Boolean = locked(file) { writeLocked(file, record) }

    /**
     * Reads, changes and writes [file] in one step under the lock: [transform] is given the record,
     * or null when the file is damaged, and returns the one to keep. The record kept, or null when
     * it could not be saved.
     */
    fun change(file: File, transform: (ApiPairRecord?) -> ApiPairRecord): ApiPairRecord? = locked(file) {
        val before = readLocked(file)
        val after = transform(before)
        if (after == before || writeLocked(file, after)) after else null
    }

    /**
     * The credentials for a new client over [file]'s database ([databaseOnDisk] or a new one), read
     * and recorded under the lock. A damaged file starts nothing; a new database whose pair could
     * not be recorded starts nothing either, since a database made with an own pair that nothing
     * records would be opened with the built in one next time.
     */
    fun forClient(file: File, builtIn: Credentials, databaseOnDisk: Boolean): ApiPairStart = locked(file) {
        val record = readLocked(file) ?: return@locked ApiPairStart.Damaged
        val pick = pick(builtIn, record, databaseOnDisk)
        if (pick.record != record && !writeLocked(file, pick.record)) ApiPairStart.Unsaved else ApiPairStart.Start(pick)
    }

    /**
     * A sign out of the open profile: the pair its database used goes with the account; only a new
     * pair asked for while signed in stays ([ApiPairRecord.pending]), since the sign out is how it
     * is taken up, and waits for the new database. Back to the built in one, or a damaged file,
     * leaves no file at all.
     */
    fun afterSignOut(file: File) {
        locked(file) {
            val record = readLocked(file)
            val kept = if (record != null && record.pending) ApiPairRecord(wanted = record.wanted) else ApiPairRecord()
            if (!writeLocked(file, kept)) runCatching { file.delete() }
        }
    }

    /** Removes [databaseDir]'s pair and any temporary copy of it: its database is being deleted ([AccountDirs.wipe]). */
    fun forget(databaseDir: File) {
        val file = file(databaseDir)
        locked(file) {
            runCatching { file.delete() }
            deleteTemps(file.parentFile) { it.startsWith(file.name) }
        }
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

    /** Runs [block] under the store's lock, after sweeping [file]'s folder once a process. */
    private fun <T> locked(file: File, block: () -> T): T = synchronized(lock) {
        val dir = file.absoluteFile.parentFile
        if (dir != null && swept.add(dir.path)) sweep(dir)
        block()
    }

    /**
     * Deletes the temporary copies of every pair file in [dir] (`tdlib-api-pair.txt.tmp`, and the
     * numbered ones an earlier version made): one is left only when the process was killed between
     * the write and the move, and it holds a hash. Called with the lock held, so no write is under way.
     */
    internal fun sweep(dir: File) {
        deleteTemps(dir) { SUFFIX in it }
    }

    private fun deleteTemps(dir: File?, match: (String) -> Boolean) {
        val names = dir?.let { runCatching { it.list() }.getOrNull() } ?: return
        for (name in names) {
            if (name.endsWith(TEMP) && match(name)) runCatching { File(dir, name).delete() }
        }
    }

    private fun readLocked(file: File): ApiPairRecord? {
        val exists = runCatching { file.exists() }.getOrDefault(false)
        if (!exists) return ApiPairRecord()
        val text = runCatching {
            if (file.isFile && file.length() <= ApiPairRecord.MAX_TEXT) file.readText() else null
        }.getOrNull() ?: return null
        return ApiPairRecord.parse(text)
    }

    private fun writeLocked(file: File, record: ApiPairRecord): Boolean {
        if (record.wanted == null && record.bound == null) {
            return runCatching { !file.exists() || file.delete() }.getOrDefault(false)
        }
        val target = file.absoluteFile
        val dir = target.parentFile ?: return false
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val bytes = record.encode().encodeToByteArray()
        return try {
            // Below Android 8, and on iOS, the plain file calls: no java.nio.file of the platform's own.
            val written = when (writerFor(androidSdk)) {
                Writer.Legacy -> writeLegacy(dir, target, bytes)
                Writer.Nio -> PrivateFiles.write(dir, target, bytes) ?: writeLegacy(dir, target, bytes)
            }
            if (!written) Logger.w(TAG, "the own API pair was not saved: its file could not be made private")
            written
        } catch (e: Exception) {
            // The exception's class alone, never the record.
            Logger.w(TAG, "the own API pair could not be saved: ${e::class.simpleName}")
            false
        }
    }

    /**
     * Where java.nio.file is missing or only desugared (Android 6 and 7, iOS): an empty file made
     * owner only, every permission call checked, before the secret goes in, then renamed over the
     * old one, which on POSIX replaces it in one step. The app's own folder is private to it
     * already; this is the second lock. False, with nothing written, when a permission could not be set.
     */
    internal fun writeLegacy(dir: File, target: File, bytes: ByteArray): Boolean {
        val temp = File(dir, target.name + TEMP)
        try {
            if (temp.exists() && !temp.delete()) return false
            if (!temp.createNewFile()) return false
            val locked = temp.setReadable(false, false) && temp.setReadable(true, true) &&
                temp.setWritable(false, false) && temp.setWritable(true, true) &&
                temp.setExecutable(false, false)
            if (!locked) return false
            temp.writeBytes(bytes)
            return temp.renameTo(target)
        } catch (e: Exception) {
            Logger.w(TAG, "the own API pair could not be saved: ${e::class.simpleName}")
            return false
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private const val TAG = "ApiPair"
}
