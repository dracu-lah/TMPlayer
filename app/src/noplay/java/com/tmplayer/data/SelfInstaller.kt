package com.tmplayer.data

import android.Manifest
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Explicit static receiver for `PackageInstaller` session status callbacks.
 *
 * Android 14+ (`targetSdk >= 34`) rejects implicit `Intent`s with `PendingIntent.FLAG_MUTABLE`,
 * so callbacks target this explicit `ComponentName` and are dispatched by `EXTRA_SESSION_ID`.
 */
class SelfInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SelfInstaller.onStatusBroadcast(intent)
    }
}

/**
 * Installs a downloaded TMPlayer APK on Android 6 through 16+.
 *
 * On Android 12 and later (API 31+), installation uses Android's `PackageInstaller` session API
 * with optional baseline-profile dex metadata (`base.dm`), explicit `ComponentName` status
 * callbacks, and clean fallback from silent mode or dead sessions. Android 9 uses a session too
 * when the APK carries a profile for it, always with Android's question, and hands the APK to the
 * system installer as soon as the session fails or says nothing. Everything else on Android 6 to
 * 11 (API 23 to 30) goes to the system installer through `FileProvider`
 * ([SilentUpdateRule.usesSession]).
 */
object SelfInstaller {

    private const val TAG = "SelfInstaller"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val BASE_APK_SESSION_NAME = "base.apk"
    private const val BEFORE_INSTALL_TIMEOUT_MS = 10_000L
    private const val SESSION_TIMEOUT_MS = 20L * 60_000L
    /** Below Android 12: how long a committed session may say nothing before it is given up. */
    private const val NO_ANSWER_TIMEOUT_MS = 60_000L
    private const val MAX_SESSION_ATTEMPTS = 4
    private const val STREAM_BUFFER_BYTES = 64 * 1024

    sealed interface Result {
        data object Installed : Result
        data object HandedOver : Result
        data object Cancelled : Result
        data object NeedsViewer : Result
        data class Failed(val message: String) : Result
    }

    private val beforeInstallHooks = CopyOnWriteArrayList<suspend () -> Unit>()
    private val activeSessions = ConcurrentHashMap<Int, (Intent) -> Unit>()

    fun addBeforeInstall(hook: suspend () -> Unit) {
        beforeInstallHooks.addIfAbsent(hook)
    }

    fun removeBeforeInstall(hook: suspend () -> Unit) {
        beforeInstallHooks.remove(hook)
    }

    internal fun onStatusBroadcast(intent: Intent) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (sessionId < 0) return
        activeSessions[sessionId]?.invoke(intent)
    }

    internal fun statusCallbackIntent(context: Context, sessionId: Int): Intent =
        Intent(context, SelfInstallReceiver::class.java).apply {
            action = "${context.packageName}.SELF_INSTALL_STATUS.$sessionId"
            putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
        }

    internal fun dmWriteFailureMessage(cause: Throwable?): String =
        "${UpdateDexMetadata.SESSION_NAME}: ${cause?.message ?: "write failed"}"

    suspend fun canUpdateSilently(context: Context): Boolean {
        if (!Updates.enabled) return false
        val sdk = Build.VERSION.SDK_INT
        if (sdk < SilentUpdateRule.ANDROID_12) return false
        val app = context.applicationContext
        if (!hasSilentUpdatePermission(app)) return false
        val installed = withContext(Dispatchers.IO) { readInstalledFacts(app) } ?: return false
        val refusedOn = runCatchingCancellable { SettingsStore(app).updateSilentRefusedNow() }.getOrDefault(0L)
        return SilentUpdateRule.allows(
            sdk = sdk,
            selfPackage = app.packageName,
            apkPackage = installed.packageName,
            targetSdk = installed.targetSdk,
            updateOwner = readUpdateOwner(app),
            mayInstall = Updates.canInstall(app),
            refusedOn = refusedOn,
        )
    }

    fun spaceWords(context: Context, apkBytes: Long): String {
        val needed = AutoInstall.spaceNeeded(apkBytes)
        val free = DiskSpace.read(context, context.cacheDir).freeBytes.coerceAtLeast(0L)
        val fmt = Translator.messages.formatter
        return L.updateNeedsSpace(needed = fmt.bytes(needed), free = fmt.bytes(free))
    }

    suspend fun install(
        context: Context,
        file: File,
        release: Release,
        foreground: Boolean,
    ): Result {
        if (!Updates.enabled) {
            deleteQuietly(file)
            return Result.NeedsViewer
        }
        val app = context.applicationContext
        val (installed, candidate) = withContext(Dispatchers.IO) {
            readInstalledFacts(app) to readArchiveFacts(app, file)
        }
        if (installed == null) {
            deleteQuietly(file)
            return Result.Failed(L.updateDidNotFinish)
        }
        val verdict = ApkCheck.verify(candidate, installed)
        if (verdict != ApkCheck.Verdict.Ok) {
            deleteQuietly(file)
            return Result.Failed(verdictMessage(verdict))
        }
        val verifiedCandidate = candidate!!

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !foreground) {
            deleteQuietly(file)
            return Result.NeedsViewer
        }
        val profile = withContext(Dispatchers.IO) { UpdateDexMetadata.of(file) }
        // Below Android 12, with installs from TMPlayer not allowed, a session's question can be
        // left without any answer ever arriving: the system's screen asks for the permission itself.
        val answerable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || Updates.canInstall(app)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && answerable &&
            SilentUpdateRule.usesSession(Build.VERSION.SDK_INT, profile != null)
        ) {
            installWithSession(app, file, release, verifiedCandidate, profile, foreground)
        } else {
            handoffToSystemInstaller(app, file, release, foreground)
        }
    }

    private suspend fun runBeforeInstallHooks() {
        val hooks = beforeInstallHooks.toList()
        if (hooks.isEmpty()) return
        withTimeoutOrNull(BEFORE_INSTALL_TIMEOUT_MS) {
            for (hook in hooks) {
                try {
                    hook()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Logger.w(TAG, "Before-install hook failed", e)
                }
            }
        }
    }

    private suspend fun handoffToSystemInstaller(
        app: Context,
        file: File,
        release: Release,
        foreground: Boolean,
    ): Result {
        val settings = SettingsStore(app)
        runBeforeInstallHooks()
        ignoreSuspendErrors {
            settings.setUpdateInstalling(
                UpdateRestart.Pending(
                    version = release.version,
                    at = System.currentTimeMillis(),
                    session = false,
                    foreground = foreground,
                ).encode(),
            )
        }
        return try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            app.startActivity(intent)
            Result.HandedOver
        } catch (e: ActivityNotFoundException) {
            Logger.w(TAG, "No activity available to install APK", e)
            forgetInstall(settings)
            Result.Failed(L.updateNoInstaller)
        } catch (e: Throwable) {
            Logger.w(TAG, "Failed to hand off APK to system installer", e)
            forgetInstall(settings)
            Result.Failed(L.updateNoInstaller)
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private suspend fun installWithSession(
        app: Context,
        file: File,
        release: Release,
        candidate: ApkFacts,
        dexMetadata: ByteArray?,
        foreground: Boolean,
    ): Result {
        val settings = SettingsStore(app)
        val sdk = Build.VERSION.SDK_INT
        val refusedOn = runCatchingCancellable { settings.updateSilentRefusedNow() }.getOrDefault(0L)
        var silent = hasSilentUpdatePermission(app) && SilentUpdateRule.allows(
            sdk = sdk,
            selfPackage = app.packageName,
            apkPackage = candidate.packageName,
            targetSdk = candidate.targetSdk,
            updateOwner = readUpdateOwner(app),
            mayInstall = Updates.canInstall(app),
            refusedOn = refusedOn,
        )
        if (!foreground && !silent) {
            deleteQuietly(file)
            return Result.NeedsViewer
        }

        val apkSize = file.length()
        var profile = dexMetadata
        runBeforeInstallHooks()
        ignoreSuspendErrors {
            settings.setUpdateInstalling(
                UpdateRestart.Pending(
                    version = release.version,
                    at = System.currentTimeMillis(),
                    session = true,
                    foreground = foreground,
                ).encode(),
            )
        }

        var attempt = 0
        while (attempt < MAX_SESSION_ATTEMPTS) {
            attempt++
            val outcome = runSingleSession(app, file, profile, silent, foreground)
            if (SessionSteps.remembersRefusal(outcome.step)) {
                ignoreSuspendErrors { settings.setUpdateSilentRefused(sdk.toLong()) }
            }

            val nextProfile = UpdateDexMetadata.next(profile, outcome.step, outcome.message)
            // Below Android 12 a refused profile goes straight to the system's screen instead.
            if (sdk >= Build.VERSION_CODES.S && profile != null && nextProfile == null) {
                Logger.i(TAG, "Retrying install session without dex metadata profile")
                profile = null
                continue
            }

            // A question left on the screen for the whole wait is not answered by a second one.
            val next = if (outcome.ignored) SessionSteps.Next.Finish else SessionSteps.next(outcome.step, foreground, sdk)
            when (next) {
                SessionSteps.Next.AskInstead -> {
                    silent = false
                    continue
                }
                SessionSteps.Next.SystemInstaller -> {
                    return handoffToSystemInstaller(app, file, release, foreground)
                }
                SessionSteps.Next.Finish -> {
                    return finishSession(app, file, apkSize, settings, outcome)
                }
            }
        }

        forgetInstall(settings)
        return Result.Failed(L.updateDidNotFinish)
    }

    private class DexMetadataWriteException(cause: Throwable) : Exception(cause)

    private data class SessionOutcome(
        val step: SessionSteps.Step,
        val message: String? = null,
        val timedOut: Boolean = false,
        /** Timed out with Android's question shown. */
        val ignored: Boolean = false,
    )

    @RequiresApi(Build.VERSION_CODES.P)
    private suspend fun runSingleSession(
        app: Context,
        file: File,
        profile: ByteArray?,
        silent: Boolean,
        foreground: Boolean,
    ): SessionOutcome {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(file.length() + (profile?.size?.toLong() ?: 0L))
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(
                    if (silent) {
                        PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED
                    } else {
                        PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                    },
                )
            }
        }

        val sessionId = try {
            withContext(Dispatchers.IO) { installer.createSession(params) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.w(TAG, "Unable to create PackageInstaller session", e)
            return SessionOutcome(SessionSteps.Step.Failed, e.message ?: "Unable to create session")
        }

        val outcome = CompletableDeferred<SessionOutcome>()
        val promptShown = AtomicBoolean(false)

        var committed = false
        return try {
            activeSessions[sessionId] = { intent ->
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Logger.i(TAG, "Install session status $status: $message")
                }
                val step = SessionSteps.step(
                    status = status,
                    silent = silent,
                    shown = promptShown.get(),
                    message = message,
                )
                if (step == SessionSteps.Step.Confirm) {
                    if (!foreground) {
                        abandonQuietly(installer, sessionId)
                        outcome.complete(SessionOutcome(SessionSteps.Step.Confirm, message))
                    } else {
                        val confirmIntent = extractConfirmIntent(intent)
                        if (confirmIntent == null) {
                            abandonQuietly(installer, sessionId)
                            outcome.complete(
                                SessionOutcome(
                                    SessionSteps.Step.Failed,
                                    "Install pending without a confirmation intent",
                                ),
                            )
                        } else {
                            promptShown.set(true)
                            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            try {
                                app.startActivity(confirmIntent)
                            } catch (e: Throwable) {
                                Logger.w(TAG, "Unable to start PackageInstaller confirmation UI", e)
                                abandonQuietly(installer, sessionId)
                                outcome.complete(SessionOutcome(SessionSteps.Step.Failed, e.message))
                            }
                        }
                    }
                } else {
                    outcome.complete(SessionOutcome(step, message))
                }
            }

            val callbackIntent = statusCallbackIntent(app, sessionId)
            // The installer adds the status to the intent. Before Android 12 a PendingIntent is
            // mutable without saying so, and the flag does not exist.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(
                app,
                sessionId,
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )

            withContext(Dispatchers.IO) {
                installer.openSession(sessionId).use { session ->
                    streamFileToSession(session, BASE_APK_SESSION_NAME, file)
                    if (profile != null) {
                        try {
                            streamBytesToSession(session, UpdateDexMetadata.SESSION_NAME, profile)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            throw DexMetadataWriteException(e)
                        }
                    }
                    session.commit(pendingIntent.intentSender)
                    committed = true
                }
            }

            awaitAnswer(outcome, promptShown) ?: run {
                activeSessions.remove(sessionId)
                abandonQuietly(installer, sessionId)
                SessionOutcome(SessionSteps.Step.Failed, L.updateTooLong, timedOut = true, ignored = promptShown.get())
            }
        } catch (e: CancellationException) {
            abandonQuietly(installer, sessionId)
            throw e
        } catch (e: DexMetadataWriteException) {
            Logger.w(TAG, "Failed to write dex metadata to install session", e.cause)
            abandonQuietly(installer, sessionId)
            SessionOutcome(SessionSteps.Step.Failed, dmWriteFailureMessage(e.cause))
        } catch (e: Throwable) {
            Logger.w(TAG, "PackageInstaller session failed", e)
            abandonQuietly(installer, sessionId)
            SessionOutcome(SessionSteps.Step.Failed, e.message)
        } finally {
            activeSessions.remove(sessionId)
            if (!committed) {
                abandonQuietly(installer, sessionId)
            }
        }
    }

    /**
     * The session's outcome, or null when it took too long: 20 minutes, the viewer's time to
     * answer included. Below Android 12 a session that has neither asked nor answered within a
     * minute is not going to, and the system's screen is still there to fall back on.
     */
    private suspend fun awaitAnswer(
        outcome: CompletableDeferred<SessionOutcome>,
        promptShown: AtomicBoolean,
    ): SessionOutcome? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return withTimeoutOrNull(SESSION_TIMEOUT_MS) { outcome.await() }
        }
        withTimeoutOrNull(NO_ANSWER_TIMEOUT_MS) { outcome.await() }?.let { return it }
        if (!promptShown.get()) return null
        return withTimeoutOrNull(SESSION_TIMEOUT_MS - NO_ANSWER_TIMEOUT_MS) { outcome.await() }
    }

    private suspend fun finishSession(
        app: Context,
        file: File,
        apkSize: Long,
        settings: SettingsStore,
        outcome: SessionOutcome,
    ): Result = when (SessionSteps.result(outcome.step)) {
        SessionSteps.Ending.Installed -> {
            deleteQuietly(file)
            Result.Installed
        }
        SessionSteps.Ending.Cancelled -> {
            forgetInstall(settings)
            Result.Cancelled
        }
        SessionSteps.Ending.NeedsViewer -> {
            forgetInstall(settings)
            Result.NeedsViewer
        }
        SessionSteps.Ending.Blocked -> {
            forgetInstall(settings)
            Result.Failed(blockedMessage())
        }
        SessionSteps.Ending.Conflict -> {
            // Trying this file again cannot help.
            deleteQuietly(file)
            forgetInstall(settings)
            Result.Failed(L.updateConflict(page = L.updateTheReleasePage))
        }
        SessionSteps.Ending.Storage -> {
            forgetInstall(settings)
            Result.Failed(spaceWords(app, apkSize))
        }
        SessionSteps.Ending.Incompatible -> {
            forgetInstall(settings)
            Result.Failed(L.updateIncompatible)
        }
        SessionSteps.Ending.Failed -> {
            forgetInstall(settings)
            val message = when {
                outcome.timedOut -> L.updateTooLong
                !outcome.message.isNullOrBlank() -> L.updateInstallFailed(reason = outcome.message)
                else -> L.updateDidNotFinish
            }
            Result.Failed(message)
        }
    }

    /** Auto Blocker is Samsung's own, so only a Samsung device is told about it. */
    private fun blockedMessage(): String =
        if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            L.updateBlockedDeviceSamsung
        } else {
            L.updateBlockedDevice
        }

    /** The install is over. The checked APK stays, so trying again does not download it twice. */
    private suspend fun forgetInstall(settings: SettingsStore) {
        ignoreSuspendErrors { settings.setUpdateInstalling("") }
    }

    private fun deleteQuietly(file: File) {
        ignoreErrors { file.delete() }
    }

    private fun abandonQuietly(installer: PackageInstaller, sessionId: Int) {
        ignoreErrors { installer.abandonSession(sessionId) }
    }

    private inline fun ignoreErrors(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }

    private suspend inline fun ignoreSuspendErrors(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    private fun streamFileToSession(
        session: PackageInstaller.Session,
        entryName: String,
        source: File,
    ) {
        session.openWrite(entryName, 0L, source.length()).use { out ->
            source.inputStream().use { input ->
                val buffer = ByteArray(STREAM_BUFFER_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
            session.fsync(out)
        }
    }

    private fun streamBytesToSession(
        session: PackageInstaller.Session,
        entryName: String,
        data: ByteArray,
    ) {
        session.openWrite(entryName, 0L, data.size.toLong()).use { out ->
            out.write(data)
            session.fsync(out)
        }
    }

    private fun extractConfirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    private fun hasSilentUpdatePermission(app: Context): Boolean {
        val info = runCatching {
            val pm = app.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    app.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            }
        }.getOrNull() ?: return false
        return info.requestedPermissions.orEmpty()
            .any { it == Manifest.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION }
    }

    private fun readUpdateOwner(app: Context): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                app.packageManager.getInstallSourceInfo(app.packageName).updateOwnerPackageName
            }.getOrNull()
        } else {
            null
        }

    private fun readInstalledFacts(app: Context): ApkFacts? {
        val flags = signingFlags()
        val info = runCatching {
            val pm = app.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(app.packageName, flags)
            }
        }.getOrNull() ?: return null
        return info.toApkFacts()
    }

    private fun readArchiveFacts(app: Context, file: File): ApkFacts? {
        if (!file.isFile) return null
        val flags = archiveSigningFlags(Build.VERSION.SDK_INT)
        val info = runCatching {
            val pm = app.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(file.path, flags)
            }
        }.getOrNull() ?: return null
        return info.toApkFacts()
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun PackageInfo.toApkFacts(): ApkFacts? {
        val pkg = packageName.takeIf { it.isNotEmpty() } ?: return null
        val version = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            longVersionCode
        } else {
            @Suppress("DEPRECATION")
            versionCode.toLong()
        }
        val (signers, pastSigners) = extractSigners(this)
        return ApkFacts(
            packageName = pkg,
            versionCode = version,
            signers = signers,
            pastSigners = pastSigners,
            targetSdk = applicationInfo?.targetSdkVersion,
        )
    }

    private fun extractSigners(info: PackageInfo): Pair<Set<String>, Set<String>> {
        var current = emptySet<String>()
        var past = emptySet<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo != null) {
                current = signingInfo.apkContentsSigners.orEmpty().map(::sha256Hex).toSet()
                if (!signingInfo.hasMultipleSigners()) {
                    past = signingInfo.signingCertificateHistory.orEmpty().map(::sha256Hex).toSet()
                }
            }
        }
        if (current.isEmpty()) {
            @Suppress("DEPRECATION")
            current = info.signatures.orEmpty().map(::sha256Hex).toSet()
        }
        return current to past
    }

    private fun sha256Hex(signature: Signature): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
    }

    private fun verdictMessage(verdict: ApkCheck.Verdict): String = when (verdict) {
        ApkCheck.Verdict.Unreadable -> L.updateDamaged
        ApkCheck.Verdict.WrongPackage -> L.updateNotThisApp
        ApkCheck.Verdict.WrongSigner -> L.updateConflict(page = L.updateTheReleasePage)
        ApkCheck.Verdict.NotNewer -> L.updateNotNewer
        ApkCheck.Verdict.Ok -> L.updateDidNotFinish
    }

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )
}
