package com.tmplayer.data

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

/**
 * A file only its owner can read, written whole (HX112's API pair). The JVM half: Linux, macOS,
 * Windows and Android 8 and later. Android 6 and 7 never come here ([ApiPairStore.writerFor]): :app
 * desugars java.nio.file there, and the desugared copy has no POSIX attributes. iOS has its own copy
 * (`PrivateFiles.ios.kt`), which leaves the work to [ApiPairStore.writeLegacy] over POSIX.
 */
internal object PrivateFiles {

    /**
     * `<target>.tmp`, created rw------- (POSIX), or on Windows one whose access list is set to its
     * owner alone before anything is written (Windows has no POSIX modes; the ACL is the nearest it
     * has), then moved over [target] in one step. The name is fixed, so a copy a killed process left
     * is replaced by the next write and found by [ApiPairStore]'s sweep. False when the file could
     * not be made private, in which case nothing was written; null where java.nio.file is missing.
     */
    @Suppress("UNUSED_PARAMETER")
    fun write(dir: File, target: File, bytes: ByteArray): Boolean? = try {
        writeNio(target.toPath(), bytes)
    } catch (e: LinkageError) {
        null
    }

    private fun writeNio(target: Path, bytes: ByteArray): Boolean {
        val ownerOnly: Set<PosixFilePermission> = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
        val posix = "posix" in FileSystems.getDefault().supportedFileAttributeViews()
        val temp = target.resolveSibling(target.fileName.toString() + ".tmp")
        Files.deleteIfExists(temp)
        if (posix) {
            Files.createFile(temp, PosixFilePermissions.asFileAttribute(ownerOnly))
        } else {
            Files.createFile(temp)
        }
        try {
            val locked = if (posix) Files.getPosixFilePermissions(temp).all { it in ownerOnly } else ownerOnlyAcl(temp)
            if (!locked) return false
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
}
