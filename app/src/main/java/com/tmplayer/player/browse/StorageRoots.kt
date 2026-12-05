package com.tmplayer.player.browse

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.tmplayer.data.AndroidStorage
import com.tmplayer.i18n.L

/**
 * Where the subtitle file browser starts and what Android lets it see.
 *
 * Roots: the internal storage, every other mounted volume (an SD card, a USB drive) and TMPlayer's
 * own folder. The volumes come from [Context.getExternalFilesDirs] (the same list the downloads
 * folder choice uses, [AndroidStorage]), cut back to the volume's top folder, so no hidden API and no
 * permission is needed to find them.
 *
 * Access: TMPlayer never asks for all files access (`MANAGE_EXTERNAL_STORAGE`: Google Play keeps it
 * for file managers and backup tools). What it can ask for is `READ_EXTERNAL_STORAGE`, which
 * Android 6 to 10 needs to list any shared folder; from Android 11 that permission lets an app see
 * media only, and from Android 13 it does nothing at all, so there the browser says plainly that it
 * may not see a file other apps made and points at the system picker where one exists.
 */
object StorageRoots {

    /** A volume as found: its [label], its top folder, and whether it can be pulled out. */
    data class Candidate(val label: String, val path: String, val removable: Boolean)

    /** The roots: internal first, then removable volumes as found, then TMPlayer's own folder. Duplicates by path are dropped. */
    fun build(internal: Candidate?, removable: List<Candidate>, appFolder: String?): List<BrowseRoot> {
        val seen = HashSet<String>()
        val roots = ArrayList<BrowseRoot>()
        fun add(label: String, path: String, kind: BrowseRoot.Kind) {
            val clean = path.trimEnd('/').ifEmpty { "/" }
            if (seen.add(clean)) roots += BrowseRoot(label, clean, kind)
        }
        internal?.let { add(it.label, it.path, BrowseRoot.Kind.Internal) }
        removable.forEach { add(it.label, it.path, BrowseRoot.Kind.Removable) }
        appFolder?.let { add(L.tracksBrowseRootApp, it, BrowseRoot.Kind.App) }
        return roots
    }

    /**
     * The top folder of the volume an app-specific folder sits on: `/storage/ABCD-1234/Android/data/pkg/files`
     * gives `/storage/ABCD-1234`. Null for a path with no `/Android/` in it, which is not one of those folders.
     */
    fun volumeTop(appSpecificDir: String): String? {
        val at = appSpecificDir.indexOf("/Android/")
        return if (at > 0) appSpecificDir.substring(0, at) else null
    }

    fun forContext(context: Context): List<BrowseRoot> {
        val app = context.applicationContext
        val internal = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
            ?.takeIf { it.path.isNotEmpty() }
            ?.let { Candidate(L.storageAndroidInternal, it.path, removable = false) }
        val removable = runCatching { AndroidStorage.volumes(app) }.getOrDefault(emptyList())
            .mapNotNull { v ->
                val top = v.root?.path?.let(::volumeTop) ?: return@mapNotNull null
                Candidate(v.label, top, removable = true)
            }
        val own = runCatching { app.getExternalFilesDir(null)?.path }.getOrNull()
        return build(internal, removable, own)
    }

    /** What the browser can ask Android for, and what it will not be able to see whatever is granted. */
    data class Access(
        /** Android lets this app read shared storage as far as it goes (the permission is held, or none is needed). */
        val granted: Boolean,
        /** The permission can still be asked for here. */
        val askable: Boolean,
        /** From Android 11 files other apps made may stay out of sight whatever is granted. */
        val limited: Boolean,
    )

    /** [Access] for [sdk] with the read permission [held] or not: Android 6 to 10 ask, 11 and 12 ask for media, 13 and later cannot. */
    fun accessFor(sdk: Int, held: Boolean): Access = when {
        sdk >= Build.VERSION_CODES.TIRAMISU -> Access(granted = true, askable = false, limited = true)
        sdk >= Build.VERSION_CODES.R -> Access(granted = held, askable = !held, limited = true)
        else -> Access(granted = held, askable = !held, limited = false)
    }

    fun access(context: Context): Access {
        val held = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return accessFor(Build.VERSION.SDK_INT, held)
    }
}
