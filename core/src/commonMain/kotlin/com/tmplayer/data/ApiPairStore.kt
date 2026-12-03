package com.tmplayer.data

import com.tmplayer.platform.Credentials
import com.tmplayer.platform.Logger
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.util.EnumSet

/** What a new client is given: the credentials, whether they are the viewer's own, and the record to keep. */
data class ApiPairPick(val credentials: Credentials, val own: ApiPair?, val record: ApiPairRecord)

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
     * Writes [record] to [file] whole or not at all. A record of the built in pair alone removes the
     * file. False when the disk refused, or when the file could not be made owner only: then nothing
     * of the secret was written.
     */
    fun write(file: File, record: ApiPairRecord): Boolean {
        if (record.wanted == null && record.bound == null) {
            return runCatching { !file.exists() || file.delete() }.getOrDefault(false)
        }
        val target = file.absoluteFile
        val dir = target.parentFile ?: return false
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val bytes = record.encode().toByteArray(Charsets.UTF_8)
        return try {
            writeNio(dir.toPath(), target.toPath(), bytes)
        } catch (e: LinkageError) {
            // Android 6 and 7 have no java.nio.file: the plain file calls instead.
            writeLegacy(dir, target, bytes)
        } catch (e: Exception) {
            // The exception's class alone, never the record.
            Logger.w(TAG, "the own API pair could not be saved: ${e::class.simpleName}")
            false
        }
    }

    /**
     * A sign out of the open profile: the pair its database used goes with the account; only a new
     * pair asked for while signed in stays ([ApiPairRecord.pending]), since the sign out is how it
     * is taken up, and waits for the new database. Back to the built in one leaves no file at all.
     */
    fun afterSignOut(file: File) {
        val record = read(file)
        val kept = if (record.pending) ApiPairRecord(wanted = record.wanted) else ApiPairRecord()
        if (!write(file, kept)) runCatching { file.delete() }
    }

    /** Removes [databaseDir]'s pair: its database is being deleted ([AccountDirs.wipe]). */
    fun forget(databaseDir: File) {
        runCatching { file(databaseDir).delete() }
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

    /**
     * Linux, macOS and Android 8 and later: a temporary file created rw------- (POSIX), or on Windows
     * one whose access list is set to its owner alone before anything is written (Windows has no
     * POSIX modes; the ACL is the nearest it has), then moved over the old file in one step.
     */
    private fun writeNio(dir: Path, target: Path, bytes: ByteArray): Boolean {
        // Made here, not as a field: a field would load java.nio.file with the object, which an
        // Android 6 or 7 does not have, and take [read] down with it.
        val ownerOnly: Set<PosixFilePermission> = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
        val posix = "posix" in FileSystems.getDefault().supportedFileAttributeViews()
        val temp = if (posix) {
            Files.createTempFile(dir, target.fileName.toString(), ".tmp", PosixFilePermissions.asFileAttribute(ownerOnly))
        } else {
            Files.createTempFile(dir, target.fileName.toString(), ".tmp")
        }
        try {
            val locked = if (posix) Files.getPosixFilePermissions(temp).all { it in ownerOnly } else ownerOnlyAcl(temp)
            if (!locked) {
                Logger.w(TAG, "the own API pair was not saved: its file could not be made private")
                return false
            }
            Files.write(temp, bytes, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            }
            return true
        } finally {
            runCatching { Files.deleteIfExists(temp) }
        }
    }

    /** The owner alone in [path]'s access list (Windows). False where the file system has none. */
    private fun ownerOnlyAcl(path: Path): Boolean {
        val view = Files.getFileAttributeView(path, AclFileAttributeView::class.java) ?: return false
        val entry = AclEntry.newBuilder()
            .setType(AclEntryType.ALLOW)
            .setPrincipal(view.owner)
            .setPermissions(EnumSet.allOf(AclEntryPermission::class.java))
            .build()
        view.acl = listOf(entry)
        return view.acl.all { it.principal() == view.owner }
    }

    /**
     * Android 6 and 7: an empty file made owner only (every permission call checked) before the
     * secret goes in, then renamed over the old one, which on Linux replaces it in one step. The
     * app's own folder is private to it already; this is the second lock.
     */
    internal fun writeLegacy(dir: File, target: File, bytes: ByteArray): Boolean {
        val temp = File(dir, target.name + ".tmp")
        try {
            if (temp.exists() && !temp.delete()) return false
            if (!temp.createNewFile()) return false
            val locked = temp.setReadable(false, false) && temp.setReadable(true, true) &&
                temp.setWritable(false, false) && temp.setWritable(true, true) &&
                temp.setExecutable(false, false)
            if (!locked) {
                Logger.w(TAG, "the own API pair was not saved: its file could not be made private")
                return false
            }
            temp.writeBytes(bytes)
            return temp.renameTo(target)
        } catch (e: Exception) {
            Logger.w(TAG, "the own API pair could not be saved: ${e::class.simpleName}")
            return false
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private const val MAX_BYTES = 4_096L
    private const val TAG = "ApiPair"
}
