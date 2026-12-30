package com.tmplayer.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.fragment.app.FragmentActivity
import com.tmplayer.data.guardedLifecycleScope as lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.tmplayer.data.ChatSubtitleLoad
import com.tmplayer.data.ChatSubtitleLoaded
import com.tmplayer.i18n.L
import com.tmplayer.online.SubtitleSwap
import com.tmplayer.online.SubtitleText
import com.tmplayer.player.browse.SubtitleBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * Subtitle files loaded from the phone over the video playing now: the phone's version of the
 * desktop's drop a subtitle on the picture.
 *
 * The file comes through the system document picker (`ACTION_OPEN_DOCUMENT`), so no storage
 * permission is asked for, and is copied into the app's cache before Media3 sees it: a content
 * URI's grant ends with this activity, and a copy is also the moment to turn a MicroDVD `.sub`
 * into SubRip ([ExternalSubtitle]). Media3 takes it as a [Media3Item.SubtitleConfiguration] on the
 * video's media item, so loading one rebuilds the item at the current position, and the new track
 * is selected as soon as the player reports it.
 *
 * Built as a field of the activity, because the document picker's result has to be registered
 * before the activity starts.
 */
@OptIn(UnstableApi::class)
class SubtitleFiles(
    private val activity: FragmentActivity,
    private val player: () -> ExoPlayer?,
    private val say: (String) -> Unit,
) {
    private val loaded = mutableListOf<Media3Item.SubtitleConfiguration>()

    /** Every file loaded so far: what a cast sends to the TV as side tracks (CP73). */
    val files: List<Media3Item.SubtitleConfiguration> get() = loaded.toList()

    /**
     * Set while the video is on a TV: a file loaded then goes to the cast (true when it took it)
     * instead of into the stopped local player, which must not start playing under the cast.
     */
    var onCastFile: ((file: File, mimeType: String, label: String) -> Boolean)? = null

    /** Told when the viewer chose a file of their own or one from the chat, not an online one: any remembered online pick ends (HX25). */
    var onViewerChose: (() -> Unit)? = null

    /** Told of each file put over the video (loaded from the phone or fetched online), for its handover to another player. */
    var onAttached: ((File) -> Unit)? = null

    /** True while the viewer drags the scrub bar or swipes to scrub: a growing subtitle's swap waits ([SubtitleSwap]). */
    var isScrubbing: () -> Boolean = { false }

    private var lastSwapAt = 0L
    private var swapWaiting: Job? = null

    /** The id of the file just loaded, until its track shows up and is selected. */
    private var pending: Pair<String, String>? = null

    /** Told of each file the viewer loaded from the device (the phone's picker or the browser): the copy as UTF-8 and the name shown, for remembering it for the video. */
    var onFilePicked: ((File, String) -> Unit)? = null

    /**
     * Told of each file the viewer picked from the chat: the copy the player reads, or null where the
     * chat restricts saving, the name it was posted under, and its chat and message, for remembering it.
     */
    var onChatPicked: ((copy: File?, name: String, chatId: Long, messageId: Long) -> Unit)? = null

    /** The names of the files laid over this video that came from the device, for the picker's marker. */
    private val fromDevice = mutableSetOf<String>()

    /** Whether the track called [label] is a file loaded from the device (or one remembered from before). */
    fun isFromDevice(label: String?): Boolean = label != null && label in fromDevice

    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load(uri)
    }

    private var permissionDone: ((Boolean) -> Unit)? = null

    private val storagePermission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDone?.invoke(granted)
        permissionDone = null
    }

    /**
     * Asks for the read permission the file browser needs on Android 12 and earlier; [done] runs
     * with whether it is held. Never asked on Android 13 and later, where it does nothing, and never
     * for all files access (`MANAGE_EXTERNAL_STORAGE`, which Google Play keeps for file managers).
     */
    fun requestStorageAccess(done: (Boolean) -> Unit) {
        val access = com.tmplayer.player.browse.StorageRoots.access(activity)
        if (access.granted || !access.askable) {
            done(access.granted)
            return
        }
        permissionDone = done
        runCatching { storagePermission.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE) }
            .onFailure {
                permissionDone = null
                done(false)
            }
    }

    /** Loads a file the browser listed, checked again just now ([SubtitleBrowser.resolveFile]). */
    fun loadPath(file: SubtitleBrowser.Resolved) {
        loadFrom({ file.name }, { SubtitleBrowser.openChecked(file.path) })
    }

    /** Opens the document picker. Every file is offered; the extension is checked on the way back. */
    fun pick() {
        runCatching { picker.launch(arrayOf("*/*")) }
            .onFailure { say(L.tracksNoFilePicker) }
    }

    /**
     * What the media session shows of the video (the notification, the lock screen), carried into
     * every rebuild of the item so loading a subtitle file does not blank it.
     */
    var metadata: MediaMetadata = MediaMetadata.EMPTY

    /** The video's media item with every subtitle file loaded so far, for building or rebuilding. */
    fun item(video: Uri): Media3Item = Media3Item.Builder()
        .setUri(video)
        .setSubtitleConfigurations(loaded.toList())
        // profile-notifications: the player's sessionMetadata(), private while the profile is hidden
        .setMediaMetadata(metadata)
        .build()

    /** Selects a just loaded file's track once the player lists it. Call from onTracksChanged. */
    fun onTracksChanged(tracks: Tracks) {
        val (id, label) = pending ?: return
        val exo = player() ?: return
        // By the id first: a label can be the same as an embedded track's name ("English.srt"
        // over a track called that), and the file loaded tenth is "external-10", which also
        // contains "external-1". The label only where Media3 kept no id.
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            .flatMap { group -> (0 until group.length).map { group to it } }
        val found = text.firstOrNull { (group, index) -> ExternalSubtitle.isTrackId(group.getTrackFormat(index).id, id) }
            ?: text.firstOrNull { (group, index) -> group.getTrackFormat(index).let { it.id == null && it.label == label } }
            ?: return
        pending = null
        val (group, index) = found
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            .build()
    }

    /** A subtitle already on the disk as UTF-8, such as one downloaded from online, loaded as is. */
    fun attachFile(file: File, label: String, fromDevice: Boolean = false) {
        // A MicroDVD copy, which a download keeps by its own name, is rewritten as SubRip first.
        val playable = if (ExternalSubtitle.extensionOf(file.name) == "sub") asSubRip(file) else file
        val mime = playable?.let { ExternalSubtitle.mimeTypeOf(ExternalSubtitle.extensionOf(it.name)) }
        if (playable == null || mime == null) {
            say(L.onlineNoticeUnreadable)
            return
        }
        if (fromDevice) this.fromDevice += label
        attach(Copy.Done(playable, mime), label)
    }

    /** [file], MicroDVD text, as SubRip under the cache, timed by the video's frame rate; null when it is neither. */
    private fun asSubRip(file: File): File? = runCatching {
        val text = file.readText()
        if (!ExternalSubtitle.isMicroDvd(text)) return@runCatching null
        val folder = File(activity.cacheDir, "subtitles").apply { mkdirs() }
        File(folder, "${file.nameWithoutExtension}.srt").apply { writeText(ExternalSubtitle.microDvdToSrt(text, videoFps())) }
    }.getOrNull()

    private fun videoFps(): Double =
        player()?.videoFormat?.frameRate?.let { FrameRates.plausible(it).toDouble() }?.takeIf { it > 0 } ?: ExternalSubtitle.DEFAULT_FPS

    /**
     * A subtitle that grows (SubMaker's translation): the file loaded under [label] before is
     * swapped for [file] in place, so the track list keeps one entry, and the item is rebuilt at
     * the current position as for any loaded file. Loaded like [attachFile] when there is none yet.
     */
    fun replaceFile(file: File, label: String) {
        val mime = ExternalSubtitle.mimeTypeOf(ExternalSubtitle.extensionOf(file.name))
        if (mime == null) {
            say(L.onlineNoticeUnreadable)
            return
        }
        val at = loaded.indexOfFirst { it.label == label }
        if (at < 0) {
            attach(Copy.Done(file, mime), label)
            return
        }
        val exo = player() ?: return
        val video = exo.currentMediaItem?.localConfiguration?.uri ?: return
        val id = loaded[at].id ?: "external-${at + 1}"
        loaded[at] = Media3Item.SubtitleConfiguration.Builder(Uri.fromFile(file))
            .setMimeType(mime)
            .setLabel(label)
            .setId(id)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        if (onCastFile?.invoke(file, mime, label) == true) return
        pending = id to label
        // The swap rebuilds the item, which rebuffers a streamed video: it waits for a quiet moment
        // (not buffering, not scrubbing, or paused), and is made at most once a minute. A newer file
        // that arrives meanwhile is already in [loaded], so the one swap carries the latest.
        if (swapWaiting?.isActive == true) return
        if (quietNow()) {
            swapIn()
        } else {
            swapWaiting = activity.lifecycleScope.launch {
                while (isActive) {
                    delay(SubtitleSwap.RECHECK_MS)
                    if (player() == null) return@launch
                    if (quietNow()) {
                        swapIn()
                        return@launch
                    }
                }
            }
        }
    }

    /** Whether the player may be rebuilt now, by [SubtitleSwap]. */
    private fun quietNow(): Boolean {
        val exo = player() ?: return false
        return SubtitleSwap.swapNow(
            nowMs = android.os.SystemClock.elapsedRealtime(),
            lastSwapMs = lastSwapAt,
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            scrubbing = isScrubbing(),
            paused = !exo.playWhenReady && exo.playbackState == Player.STATE_READY,
        )
    }

    private fun swapIn() {
        val exo = player() ?: return
        val video = exo.currentMediaItem?.localConfiguration?.uri ?: return
        lastSwapAt = android.os.SystemClock.elapsedRealtime()
        exo.setMediaItem(item(video), exo.currentPosition)
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
    }

    /**
     * A subtitle file posted in the video's chat, already downloaded and read ([ChatSubtitleLoad]):
     * written under the cache as UTF-8 (a MicroDVD `.sub` as SubRip) and laid over the video like a
     * picked one. [handover] is false for a chat or message that withholds saving: the file plays
     * here and is never remembered for another app. [chosen] is false when a remembered file comes
     * back by itself. Returns false when it could not be written.
     */
    fun attachChat(loaded: ChatSubtitleLoaded.Ready, chatId: Long, hit: ChatSubtitles.Hit, handover: Boolean, chosen: Boolean = true): Boolean {
        var extension = loaded.extension
        var text = loaded.text
        if (extension == "sub") {
            text = ExternalSubtitle.microDvdToSrt(text, videoFps())
            extension = "srt"
        }
        val mime = ExternalSubtitle.mimeTypeOf(extension) ?: return false
        val file = ChatSubtitleLoad.write(File(activity.cacheDir, "subtitles"), chatId, hit, loaded, text, extension) ?: return false
        if (chosen) { val _ = runCatching { onViewerChose?.invoke() } }
        attach(Copy.Done(file, mime), loaded.label, handover)
        if (chosen) { val _ = runCatching { onChatPicked?.invoke(file.takeIf { handover }, hit.doc.fileName, chatId, hit.doc.messageId) } }
        return true
    }

    private fun load(uri: Uri) {
        loadFrom({ displayName(uri) }, { activity.contentResolver.openInputStream(uri) })
    }

    private fun loadFrom(nameOf: () -> String?, open: () -> InputStream?) {
        activity.lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) { nameOf() } ?: L.tracksFileFallbackName
            val extension = ExternalSubtitle.extensionOf(name)
            if (!ExternalSubtitle.accepts(name)) {
                say(L.tracksChooseFile)
                return@launch
            }
            // Read on the main thread before the copy: the player belongs to it.
            val fps = videoFps()
            val copied = withContext(Dispatchers.IO) { runCatching { copy(open, name, extension, fps) }.getOrNull() }
            when (copied) {
                null -> say(L.tracksFileUnreadable(name))
                is Copy.Refused -> say(copied.reason)
                is Copy.Done -> {
                    val _ = runCatching { onViewerChose?.invoke() }
                    fromDevice += name
                    attach(copied, name)
                    val _ = runCatching { onFilePicked?.invoke(copied.file, name) }
                }
            }
        }
    }

    private fun attach(copy: Copy.Done, name: String, handover: Boolean = true) {
        val exo = player() ?: return
        val video = exo.currentMediaItem?.localConfiguration?.uri ?: return
        val id = "external-${loaded.size + 1}"
        loaded += Media3Item.SubtitleConfiguration.Builder(Uri.fromFile(copy.file))
            .setMimeType(copy.mimeType)
            .setLabel(name)
            .setId(id)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        if (onCastFile?.invoke(copy.file, copy.mimeType, name) == true) {
            // Kept in [loaded] for when the video comes back here; the cast shows it now.
            if (handover) { val _ = runCatching { onAttached?.invoke(copy.file) } }
            say(L.tracksFileLoaded(name))
            return
        }
        if (handover) { val _ = runCatching { onAttached?.invoke(copy.file) } }
        pending = id to name
        exo.setMediaItem(item(video), exo.currentPosition)
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        say(L.tracksFileLoaded(name))
    }

    private sealed interface Copy {
        data class Done(val file: File, val mimeType: String) : Copy
        data class Refused(val reason: String) : Copy
    }

    private fun copy(open: () -> InputStream?, name: String, extension: String, fps: Double): Copy {
        val bytes = open()?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                out.write(chunk, 0, read)
                if (out.size() > ExternalSubtitle.MAX_BYTES) {
                    return Copy.Refused(L.tracksFileTooBig)
                }
            }
            out.toByteArray()
        } ?: return Copy.Refused(L.tracksFileUnopenable)
        val folder = File(activity.cacheDir, "subtitles").apply { mkdirs() }
        // A name of its own, because the file is remembered for the video's handover to another player:
        // the next video's "1.srt" must not become this one's. The folder keeps the newest few.
        val stamp = System.currentTimeMillis()
        trimFolder(folder)
        // Written back as UTF-8 whatever it arrived in: Media3 reads these formats as UTF-8, and
        // an older .srt saved in a Windows code page would otherwise lose every accented letter.
        // A file that is not Unicode is read in the code page of the language its name gives
        // ("film.ar.srt"), else the viewer's own: see SubtitleText.decode. A name part that is
        // not a language ("film.mkv.srt") reads as the Western page and gives way to the viewer's.
        val western = SubtitleText.codePageFor(null)
        val named = ExternalSubtitle.languageOf(name)?.takeIf { SubtitleText.codePageFor(it) != western }
        val text = SubtitleText.decode(bytes, named ?: Locale.getDefault().language)
        val mime = ExternalSubtitle.mimeTypeOf(extension)
        if (mime != null) {
            val file = File(folder, "${stamp}-${loaded.size + 1}.$extension")
            file.writeText(text)
            return Copy.Done(file, mime)
        }
        if (!ExternalSubtitle.isMicroDvd(text)) {
            return Copy.Refused(L.tracksFileVobsub)
        }
        val file = File(folder, "${stamp}-${loaded.size + 1}.srt")
        file.writeText(ExternalSubtitle.microDvdToSrt(text, fps))
        return Copy.Done(file, ExternalSubtitle.MIME_SUBRIP)
    }

    /** Keeps the copies of loaded files bounded: the oldest go once there are more than [KEEP_COPIES]. */
    private fun trimFolder(folder: File) {
        val _ = runCatching {
            val files = folder.listFiles { f -> f.isFile }?.sortedBy { it.lastModified() } ?: return
            files.take((files.size - KEEP_COPIES + 1).coerceAtLeast(0)).forEach { it.delete() }
        }
    }

    private companion object {
        const val KEEP_COPIES = 40
    }

    private fun displayName(uri: Uri): String? = runCatching {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}

/**
 * Whether an app answers the system document picker ([Intent.ACTION_OPEN_DOCUMENT], any openable
 * file), so a line that loads a subtitle file is shown only where it can open something (WP-81):
 * the television's DocumentsUI is there on some boxes and missing on most sticks. The manifest
 * lists the intent under `queries`, so Android 11 and later answers truthfully.
 *
 * Android TV builds ship `com.android.tv.frameworkpackagestubs`, which answers the intent with a
 * screen that only says no app can do it (Chromecast with Google TV, the Mi TV Stick): an answer
 * from that package counts as none (PB2-08).
 */
fun documentPickerAvailable(context: Context): Boolean =
    documentRoute(context, openDocumentIntent()) != DocumentRoute.None

/** The picker intent [documentPickerAvailable] and Restore ask about: any openable file. */
fun openDocumentIntent(): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")

/** The save-as intent Back up and Save logs ask about, for a file of [mime]. */
fun createDocumentIntent(mime: String): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)

/** How a document intent is sent so the TV stubs cannot answer it. See [documentRoute]. */
sealed interface DocumentRoute {
    /** Nothing real answers: use the Download folder. */
    data object None : DocumentRoute

    /** Send the intent to [packageName] only. */
    data class Pinned(val packageName: String) : DocumentRoute

    /** Several apps could answer: show the system chooser, with the stubs left out. */
    data class Choose(val excluded: List<ComponentName>) : DocumentRoute
}

/**
 * How to launch [intent] (a document picker or save-as) without landing on a TV stub, which
 * launches without throwing and shows "no app can perform this action". Decided from the
 * apps' own flags, never from a package name an app can pick:
 * - a system app (or an updated one) that answers is pinned;
 * - else exactly one other app is pinned;
 * - else several other apps get the chooser, minus the stubs;
 * - else [DocumentRoute.None].
 */
fun documentRoute(context: Context, intent: Intent): DocumentRoute = runCatching {
    val found = context.packageManager.queryIntentActivities(intent, 0).mapNotNull { it.activityInfo }
    val (stubs, real) = found.partition { isPickerStub(it.packageName) }
    val system = real.firstOrNull {
        val flags = it.applicationInfo?.flags ?: 0
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }
    when {
        system != null -> DocumentRoute.Pinned(system.packageName)
        real.isEmpty() -> DocumentRoute.None
        real.map { it.packageName }.distinct().size == 1 -> DocumentRoute.Pinned(real.first().packageName)
        else -> DocumentRoute.Choose(stubs.map { ComponentName(it.packageName, it.name) })
    }
}.getOrDefault(DocumentRoute.None)

/** [target] sent the way [route] says: pinned, or wrapped in a chooser (Android 7 and later; older launch it as is). */
fun routed(target: Intent, route: DocumentRoute): Intent = when (route) {
    is DocumentRoute.Pinned -> target.setPackage(route.packageName)
    is DocumentRoute.Choose ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && route.excluded.isNotEmpty()) {
            Intent.createChooser(target, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, route.excluded.toTypedArray())
        } else {
            target
        }
    DocumentRoute.None -> target
}

/**
 * [ActivityResultContracts.CreateDocument] sent by [route], which the caller sets just before
 * each launch. A chooser hands the picked app's result back, so the uri is read as usual.
 */
class DocumentCreate(mime: String) : ActivityResultContracts.CreateDocument(mime) {
    var route: DocumentRoute = DocumentRoute.None
    override fun createIntent(context: Context, input: String): Intent = routed(super.createIntent(context, input), route)
}

/** [ActivityResultContracts.OpenDocument] sent by [route]; see [DocumentCreate]. */
class DocumentOpen : ActivityResultContracts.OpenDocument() {
    var route: DocumentRoute = DocumentRoute.None
    override fun createIntent(context: Context, input: Array<String>): Intent = routed(super.createIntent(context, input), route)
}

/** A package that answers system intents with a "no app can do this" screen only. See [documentPickerAvailable]. */
fun isPickerStub(packageName: String): Boolean = packageName.endsWith(".frameworkpackagestubs")
